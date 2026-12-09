package zephyr.app.frp.manager.server.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zephyr.app.frp.manager.common.enums.AppResponseCode;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.TimeUtils;
import zephyr.app.frp.manager.server.dto.profile.ProfileDTO;
import zephyr.app.frp.manager.server.dto.profile.ProfileSaveRequest;
import zephyr.app.frp.manager.server.dto.profile.ProfileValidateResult;
import zephyr.app.frp.manager.server.entity.FrpProcessRecord;
import zephyr.app.frp.manager.server.entity.FrpProfile;
import zephyr.app.frp.manager.server.frp.ConfigSanitizer;
import zephyr.app.frp.manager.server.frp.ExternalConfigWriter;
import zephyr.app.frp.manager.server.frp.ManagedConfigStore;
import zephyr.app.frp.manager.server.frp.ManagedConfigValidator;
import zephyr.app.frp.manager.server.frp.ProfileInspector;
import zephyr.app.frp.manager.server.frp.TomlLite;
import zephyr.app.frp.manager.server.repository.FrpProcessRepository;
import zephyr.app.frp.manager.server.repository.FrpProfileRepository;
import zephyr.app.frp.manager.server.runtime.ManualStopRegistry;

/**
 * FRP 配置档案业务：多份配置文件的保存、编辑、启用切换、删除。
 *
 * 职责边界：
 * - 档案只管「配置文件」；可执行程序路径是系统设置里的全局值，这里不涉及；
 * - 配置两种来源：EXTERNAL（用户指定的本地文件，只读不改）
 *                MANAGED（表单生成：JSON 存库；writeBack=false 时造后端渲染写到托管目录，
 *                         writeBack=true 时按原格式**写回用户那份文件**，因为用户可能用 docker 自己跑 frp）；
 * - 同角色可存多套，但同时只有一套 active（切换时先清同角色旧标记）；
 * - 删除当前启用档案时自动启用同角色剩下的一份，避免环境忽然「失联」。
 *
 * @author BREEZE
 */
@Service
public class ProfileService {

    private static final Logger log = LoggerFactory.getLogger(ProfileService.class);

    private static final int NAME_MAX_LENGTH = 32;
    private static final int REMARK_MAX_LENGTH = 200;
    private static final int PREVIEW_MAX_BYTES = 200 * 1024;

    private final FrpProfileRepository profileRepository;
    private final ProfileInspector profileInspector;
    private final ManagedConfigStore managedConfigStore;
    private final ManagedConfigValidator managedConfigValidator;
    private final ExternalConfigWriter externalConfigWriter;
    private final FrpProcessRepository processRepository;
    private final ManualStopRegistry manualStopRegistry;
    private final ObjectMapper objectMapper;

    public ProfileService(
            FrpProfileRepository profileRepository,
            ProfileInspector profileInspector,
            ManagedConfigStore managedConfigStore,
            ManagedConfigValidator managedConfigValidator,
            ExternalConfigWriter externalConfigWriter,
            FrpProcessRepository processRepository,
            ManualStopRegistry manualStopRegistry,
            ObjectMapper objectMapper) {
        this.profileRepository = profileRepository;
        this.profileInspector = profileInspector;
        this.managedConfigStore = managedConfigStore;
        this.managedConfigValidator = managedConfigValidator;
        this.externalConfigWriter = externalConfigWriter;
        this.processRepository = processRepository;
        this.manualStopRegistry = manualStopRegistry;
        this.objectMapper = objectMapper;
    }

    /** 列出档案（可按角色过滤），附带配置存在性与进程状态 */
    public List<ProfileDTO> list(String role) {
        final String normalized = (role == null || role.trim().isEmpty())
                ? null
                : profileInspector.normalizeRole(role);
        final List<ProfileDTO> result = new ArrayList<>();
        for (FrpProfile profile : profileRepository.findByRole(normalized)) {
            result.add(toDTO(profile));
        }
        return result;
    }

    /** 校验一份本地配置文件（只读）：返回存在性、摘要与提示 */
    public ProfileValidateResult inspectConfig(String role, String configPath) {
        return profileInspector.inspectConfig(role, configPath);
    }

    /** 表单生成配置的初始 JSON 模板 */
    public Map<String, Object> configTemplate(String role) {
        return managedConfigValidator.template(profileInspector.normalizeRole(role));
    }

    /** 校验表单配置：返回错误列表 + 将要写盘的 JSON 文本（供前端预览） */
    public Map<String, Object> validateManagedConfig(String role, Map<String, Object> config) {
        final String normalized = profileInspector.normalizeRole(role);
        final List<String> errors = managedConfigValidator.validate(normalized, config);
        final Map<String, Object> result = new LinkedHashMap<>();
        result.put("errors", errors);
        result.put("valid", errors.isEmpty());
        result.put("content", errors.isEmpty() ? managedConfigStore.writeJson(config) : "");
        return result;
    }

    /**
     * 预览档案当前生效的配置内容：
     * 1) EXTERNAL → 读用户文件原文；
     * 2) MANAGED + writeBack → 读用户那份文件（磁盘上真实生效的内容，用户可能还在外面改过）；
     * 3) MANAGED → 库里 JSON 的美化输出（托管文件就是它，两处一致）。
     */
    public Map<String, Object> preview(long id) {
        final FrpProfile profile = profileRepository.findById(id)
                .orElseThrow(() -> new BizException(AppResponseCode.NOT_FOUND, "档案不存在"));
        final Map<String, Object> result = new LinkedHashMap<>();
        result.put("configMode", profile.getConfigMode());
        result.put("writeBack", profile.isWriteBack());
        result.put("configPath", profile.getConfigPath());
        final boolean managed = FrpProfile.MODE_MANAGED.equals(profile.getConfigMode());
        if (managed && !profile.isWriteBack()) {
            // 与磁盘上的托管文件保持一致：remark 是管理台备注，不会写进配置文件
            result.put("content", managedConfigStore.writeJson(
                    ConfigSanitizer.forFrp(managedConfigStore.readJson(profile.getConfigJson()))));
        } else {
            result.put("content", readTextSafely(profile.getConfigPath()));
        }
        return result;
    }

    /**
     * 把本地配置文件解析成 JSON 结构，供前端「用表单编辑」把外部配置接管到表单。
     * 1) 路径为空/文件不存在 → 直接拒绝（不能拿空配置去盖掉档案）；
     * 2) .json 直接反序列化，.toml 交给 TomlLite 转嵌套 Map（含 [webServer.tls] 与 [[proxies]]）；
     * 3) 其它格式（yaml 等）明确说不支持——总比给一份空表单好。
     *
     * 注意：这里只读不写，原文件不会被动到；接管发生在用户在弹窗里确认之后
     * （确认后可选择「保存时写回该文件」，那就变成写回了）。
     */
    public Map<String, Object> parseExternalConfig(String role, String configPath) {
        // 顺手校验角色：避免前端传了奇怪的值把后面的解析搞到不明白
        profileInspector.normalizeRole(role);
        if (configPath == null || configPath.trim().isEmpty()) {
            throw BizException.badRequest("未填写配置文件路径");
        }
        final Path file = Paths.get(configPath.trim()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw BizException.badRequest("配置文件不存在：" + file);
        }
        final String fileName = file.getFileName().toString().toLowerCase();
        final String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw BizException.badRequest("配置文件读取失败：" + ex.getMessage());
        }

        final Map<String, Object> config;
        try {
            if (fileName.endsWith(".json")) {
                config = objectMapper.readValue(
                        text, new TypeReference<LinkedHashMap<String, Object>>() {});
            } else if (fileName.endsWith(".toml")) {
                config = TomlLite.parse(text).toMap();
            } else {
                throw BizException.badRequest("该格式暂不支持用表单编辑（仅支持 toml / json）");
            }
        } catch (IOException ex) {
            throw BizException.badRequest("配置内容解析失败，请确认是合法的 "
                    + (fileName.endsWith(".json") ? "JSON" : "TOML") + " 文件");
        }

        final Map<String, Object> result = new LinkedHashMap<>();
        result.put("config", config);
        result.put("configPath", file.toString());
        result.put("format", fileName.substring(fileName.lastIndexOf('.') + 1));
        // 前端据此决定「保存时写回该文件」开关的默认值（yaml 等不能写回）
        result.put("writeBackSupported", externalConfigWriter.supportsWriteBack(file));
        return result;
    }

    /**
     * 新增档案。
     * 1) 校验名称/模式/配置；
     * 2) MANAGED 先插入拿到 id，再落盘（托管目录或写回用户文件）并回写路径。
     */
    @Transactional
    public ProfileDTO create(ProfileSaveRequest request) {
        final FrpProfile prepared = prepareEntity(request, null);
        final long now = TimeUtils.nowMillis();
        final long id = profileRepository.insert(prepared, now);
        prepared.setId(id);
        if (FrpProfile.MODE_MANAGED.equals(prepared.getConfigMode())) {
            writeManagedConfig(prepared);
            profileRepository.update(prepared, now);
        }
        log.info("新增 FRP 档案: role={}, name={}, mode={}, writeBack={}", prepared.getRole(),
                prepared.getName(), prepared.getConfigMode(), prepared.isWriteBack());
        return toDTO(findOrFail(id, "档案写入后读取失败"));
    }

    /**
     * 编辑档案：role 不允许修改；名称查重排除自身。
     * MANAGED 模式重新落盘：写回模式覆盖用户的文件（带备份），否则重写托管目录里的 JSON。
     */
    @Transactional
    public ProfileDTO update(long id, ProfileSaveRequest request) {
        final FrpProfile existing = profileRepository.findById(id)
                .orElseThrow(() -> new BizException(AppResponseCode.NOT_FOUND, "档案不存在"));

        final ProfileSaveRequest merged = new ProfileSaveRequest();
        merged.setRole(existing.getRole());
        merged.setName(request.getName());
        merged.setConfigPath(request.getConfigPath());
        merged.setConfigMode(request.getConfigMode());
        merged.setConfig(request.getConfig());
        merged.setWriteBack(request.isWriteBack());
        merged.setRemark(request.getRemark());
        // 自启标记：请求没带就沿用原值，避免旧客户端/局部更新把开关误关掉
        merged.setAutoStart(request.getAutoStart() != null
                ? request.getAutoStart()
                : existing.isAutoStart());

        final FrpProfile prepared = prepareEntity(merged, id);
        prepared.setId(id);

        if (FrpProfile.MODE_MANAGED.equals(prepared.getConfigMode())) {
            writeManagedConfig(prepared);
        }
        profileRepository.update(prepared, TimeUtils.nowMillis());
        log.info("更新 FRP 档案: id={}, name={}, mode={}, writeBack={}", id, prepared.getName(),
                prepared.getConfigMode(), prepared.isWriteBack());
        return toDTO(findOrFail(id, "档案更新后读取失败"));
    }

    /**
     * 只切换「自启」开关（档案卡片上用），不动配置内容与写回状态。
     * 关闭后心跳立刻不再守护这套档案；打开后等下一次心跳（或管理台重启）拉起。
     */
    @Transactional
    public ProfileDTO setAutoStart(long id, boolean enabled) {
        findOrFail(id, "档案不存在");
        profileRepository.updateAutoStart(id, enabled, TimeUtils.nowMillis());
        if (enabled) {
            // 开启自启是用户「希望它一直跑」的明确意图：解除之前的手动停止登记，等下一次心跳拉起
            manualStopRegistry.clear(id);
        }
        log.info("{} 自启: id={}", enabled ? "开启" : "关闭", id);
        return toDTO(findOrFail(id, "自启设置后读取失败"));
    }

    /** 删除档案；删的是当前启用档案时，自动启用同角色剩下的一份 */
    @Transactional
    public void delete(long id) {
        final FrpProfile existing = profileRepository.findById(id)
                .orElseThrow(() -> new BizException(AppResponseCode.NOT_FOUND, "档案不存在"));
        // 运行中的档案不允许直接删除：进程还在用这份配置，删了会变成「找不到主人的进程」
        processRepository.findRunningByProfile(id).ifPresent(record -> {
            throw BizException.conflict("这套配置正在运行（PID " + record.getPid()
                    + "），请先在概览页停止运行再删除");
        });
        profileRepository.delete(id);
        log.info("删除 FRP 档案: id={}, name={}", id, existing.getName());
    }

    /**
     * 请求体 → 实体，并完成校验。
     * 1) 角色规范化；2) 名称/备注长度；3) 模式与对应必填项；
     * 4) MANAGED 走 JSON 语义校验；若 writeBack=true 还要校验写回目标（存在/可写/toml或json）；
     * 5) 同角色名称查重（excludeId 用于编辑）。
     */
    private FrpProfile prepareEntity(ProfileSaveRequest request, Long excludeId) {
        if (request == null) {
            throw BizException.badRequest("请求内容不能为空");
        }
        final String role = profileInspector.normalizeRole(request.getRole());
        final String name = nullToTrimmed(request.getName());
        if (name.isEmpty()) {
            throw BizException.badRequest("请填写档案名称");
        }
        if (name.length() > NAME_MAX_LENGTH) {
            throw BizException.badRequest("档案名称不能超过 " + NAME_MAX_LENGTH + " 个字符");
        }
        final String remark = nullToTrimmed(request.getRemark());
        if (remark.length() > REMARK_MAX_LENGTH) {
            throw BizException.badRequest("备注不能超过 " + REMARK_MAX_LENGTH + " 个字符");
        }

        profileRepository.findByRoleAndName(role, name)
                .filter(other -> excludeId == null || !other.getId().equals(excludeId))
                .ifPresent(other -> {
                    throw BizException.conflict("同角色下已存在同名档案：" + name);
                });

        final String mode = normalizeMode(request.getConfigMode());
        final ProfileValidateResult inspected;
        final String configJson;
        // 写回模式：内容仍以 JSON 存库（表单是唯一数据源），但落盘目标是用户选的那份文件
        final boolean writeBack = FrpProfile.MODE_MANAGED.equals(mode) && request.isWriteBack();
        final String writeBackPath = writeBack
                ? externalConfigWriter.resolveWritableTarget(request.getConfigPath()).toString()
                : "";
        if (FrpProfile.MODE_MANAGED.equals(mode)) {
            final List<String> errors = managedConfigValidator.validate(role, request.getConfig());
            if (!errors.isEmpty()) {
                throw BizException.badRequest("配置有误：" + String.join("；", errors));
            }
            configJson = managedConfigStore.writeJson(request.getConfig());
            // 写回模式目标已确定，非写回时路径要等写盘（需要档案 id）后才知道，这里先留空
            inspected = profileInspector.inspectConfig(role, writeBack ? writeBackPath : null);
        } else {
            if (nullToTrimmed(request.getConfigPath()).isEmpty()) {
                throw BizException.badRequest("请填写配置文件路径，或改用表单生成");
            }
            configJson = null;
            inspected = profileInspector.inspectConfig(role, request.getConfigPath());
        }

        final String configPath = writeBack
                ? writeBackPath
                : (inspected.getConfigPath() == null ? "" : inspected.getConfigPath());
        return FrpProfile.builder()
                .role(role)
                .name(name)
                .configPath(configPath)
                .configMode(mode)
                .configJson(configJson)
                .writeBack(writeBack)
                .remark(remark.isEmpty() ? null : remark)
                .autoStart(Boolean.TRUE.equals(request.getAutoStart()))
                .build();
    }

    /**
     * 表单配置落盘（create / update 共用），并把最终路径回写进实体：
     * 1) writeBack=true → 按原文件格式（toml/json）渲染后**覆盖用户指定的文件**，覆盖前自动备份；
     * 2) writeBack=false → 写管理台自己的托管目录（role-id.json），路径随档案 id 固定。
     */
    private void writeManagedConfig(FrpProfile profile) {
        final Map<String, Object> config = managedConfigStore.readJson(profile.getConfigJson());
        final Path target;
        if (profile.isWriteBack()) {
            target = externalConfigWriter.writeBack(
                    externalConfigWriter.resolveWritableTarget(profile.getConfigPath()), config);
        } else {
            target = managedConfigStore.writeConfig(profile.getId(), profile.getRole(), config);
        }
        profile.setConfigPath(target.toString());
    }

    /** 配置来源规范化：缺省按 EXTERNAL 处理，其它值一律拒绝 */
    private String normalizeMode(String configMode) {
        if (configMode == null || configMode.trim().isEmpty()) {
            return FrpProfile.MODE_EXTERNAL;
        }
        final String mode = configMode.trim().toUpperCase();
        if (!FrpProfile.MODE_EXTERNAL.equals(mode) && !FrpProfile.MODE_MANAGED.equals(mode)) {
            throw BizException.badRequest("配置来源只能是 EXTERNAL 或 MANAGED");
        }
        return mode;
    }

    /** 实体 → 对外 DTO（补上配置内容、存在性、进程状态与提示） */
    private ProfileDTO toDTO(FrpProfile profile) {
        final ProfileValidateResult inspected =
                profileInspector.inspectConfig(profile.getRole(), profile.getConfigPath());
        // 多进程场景下，档案是否在运行必须按「档案对应的运行实例」判断：
        // 按程序名/路径探测会把"另一个 frpc 在跑"误算成这套配置在跑
        final Optional<FrpProcessRecord> instance = processRepository.findRunningByProfile(profile.getId());
        final Long pid = instance.map(FrpProcessRecord::getPid).orElse(null);
        final long instanceId = instance.map(FrpProcessRecord::getId).orElse(0L);
        final boolean managed = FrpProfile.MODE_MANAGED.equals(profile.getConfigMode());
        return ProfileDTO.builder()
                .id(profile.getId())
                .role(profile.getRole())
                .name(profile.getName())
                .configPath(inspected.getConfigPath())
                .configMode(managed ? FrpProfile.MODE_MANAGED : FrpProfile.MODE_EXTERNAL)
                .config(managed ? managedConfigStore.readJson(profile.getConfigJson()) : null)
                .writeBack(profile.isWriteBack())
                .remark(profile.getRemark())
                .autoStart(profile.isAutoStart())
                .configExists(inspected.isConfigExists())
                .summary(inspected.getSummary())
                .running(pid != null)
                .instanceId(instanceId)
                .pid(pid)
                .warnings(inspected.getWarnings())
                .createdAt(TimeUtils.format(profile.getCreatedAt()))
                .updatedAt(TimeUtils.format(profile.getUpdatedAt()))
                .build();
    }

    /** 按 id 查档案，查不到抛 500（说明刚刚写入的数据不一致） */
    private FrpProfile findOrFail(long id, String message) {
        return profileRepository.findById(id)
                .orElseThrow(() -> new BizException(AppResponseCode.FAIL, message));
    }

    /** 读文本文件（预览用）：不存在或超限时返回可读提示，不抛异常 */
    private String readTextSafely(String path) {
        if (path == null || path.trim().isEmpty()) {
            return "";
        }
        final Path file = java.nio.file.Paths.get(path);
        if (!Files.isRegularFile(file)) {
            return "配置文件不存在：" + path;
        }
        try {
            if (Files.size(file) > PREVIEW_MAX_BYTES) {
                return "文件超过 200KB，已跳过预览";
            }
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "读取文件失败：" + ex.getMessage();
        }
    }

    /** null 安全 trim */
    private String nullToTrimmed(String value) {
        return value == null ? "" : value.trim();
    }
}
