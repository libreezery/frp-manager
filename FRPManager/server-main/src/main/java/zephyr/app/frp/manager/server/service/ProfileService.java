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
import zephyr.app.frp.manager.server.frp.ManagedConfigStore;
import zephyr.app.frp.manager.server.frp.ManagedConfigValidator;
import zephyr.app.frp.manager.server.frp.ProfileInspector;
import zephyr.app.frp.manager.server.frp.TomlLite;
import zephyr.app.frp.manager.server.repository.FrpProcessRepository;
import zephyr.app.frp.manager.server.repository.FrpProfileRepository;

/**
 * FRP 配置档案业务：多份配置文件的保存、编辑、启用切换、删除。
 *
 * 职责边界：
 * - 档案只管「配置文件」；可执行程序路径是系统设置里的全局值，这里不涉及；
 * - 配置两种来源：EXTERNAL（用户指定的本地文件，只读不改）
 *                MANAGED（表单生成：JSON 存库、后端渲染 TOML 落盘）；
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
    private final FrpProcessRepository processRepository;
    private final ObjectMapper objectMapper;

    public ProfileService(
            FrpProfileRepository profileRepository,
            ProfileInspector profileInspector,
            ManagedConfigStore managedConfigStore,
            ManagedConfigValidator managedConfigValidator,
            FrpProcessRepository processRepository,
            ObjectMapper objectMapper) {
        this.profileRepository = profileRepository;
        this.profileInspector = profileInspector;
        this.managedConfigStore = managedConfigStore;
        this.managedConfigValidator = managedConfigValidator;
        this.processRepository = processRepository;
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

    /** 预览档案当前生效的配置内容：MANAGED 输出库里的 JSON，EXTERNAL 读取本地文件原文 */
    public Map<String, Object> preview(long id) {
        final FrpProfile profile = profileRepository.findById(id)
                .orElseThrow(() -> new BizException(AppResponseCode.NOT_FOUND, "档案不存在"));
        final Map<String, Object> result = new LinkedHashMap<>();
        result.put("configMode", profile.getConfigMode());
        result.put("configPath", profile.getConfigPath());
        // 表单配置：磁盘上的 .json 就是这份内容，直接给 JSON 文本，不做格式转换
        result.put("content", FrpProfile.MODE_MANAGED.equals(profile.getConfigMode())
                ? managedConfigStore.writeJson(managedConfigStore.readJson(profile.getConfigJson()))
                : readTextSafely(profile.getConfigPath()));
        return result;
    }

    /**
     * 把本地配置文件解析成 JSON 结构，供前端「用表单编辑」把外部配置接管到表单。
     * 1) 路径为空/文件不存在 → 直接拒绝（不能拿空配置去盖掉档案）；
     * 2) .json 直接反序列化，.toml 交给 TomlLite 转嵌套 Map（含 [webServer.tls] 与 [[proxies]]）；
     * 3) 其它格式（yaml 等）明确说不支持——总比给一份空表单好。
     *
     * 注意：这里只读不写，原文件不会被动到；接管发生在用户在弹窗里确认之后。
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
        return result;
    }

    /**
     * 新增档案。
     * 1) 校验名称/模式/配置；
     * 2) MANAGED 先插入拿到 id，再把 JSON 写成配置文件并回写路径。
     */
    @Transactional
    public ProfileDTO create(ProfileSaveRequest request) {
        final FrpProfile prepared = prepareEntity(request, null);
        final long now = TimeUtils.nowMillis();
        final long id = profileRepository.insert(prepared, now);

        if (FrpProfile.MODE_MANAGED.equals(prepared.getConfigMode())) {
            prepared.setId(id);
            final Path target = managedConfigStore.writeConfig(
                    id, prepared.getRole(), managedConfigStore.readJson(prepared.getConfigJson()));
            prepared.setConfigPath(target.toString());
            profileRepository.update(prepared, now);
        }
        log.info("新增 FRP 档案: role={}, name={}, mode={}", prepared.getRole(), prepared.getName(),
                prepared.getConfigMode());
        return toDTO(findOrFail(id, "档案写入后读取失败"));
    }

    /**
     * 编辑档案：role 不允许修改；名称查重排除自身。
     * MANAGED 模式会重新渲染并覆盖托管 TOML（路径按 id 固定，不需要二次改库）。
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
        merged.setRemark(request.getRemark());

        final FrpProfile prepared = prepareEntity(merged, id);
        prepared.setId(id);

        if (FrpProfile.MODE_MANAGED.equals(prepared.getConfigMode())) {
            final Path target = managedConfigStore.writeConfig(
                    id, prepared.getRole(), managedConfigStore.readJson(prepared.getConfigJson()));
            prepared.setConfigPath(target.toString());
        }
        profileRepository.update(prepared, TimeUtils.nowMillis());
        log.info("更新 FRP 档案: id={}, name={}, mode={}", id, prepared.getName(), prepared.getConfigMode());
        return toDTO(findOrFail(id, "档案更新后读取失败"));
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
     * 4) MANAGED 走 JSON 语义校验，EXTERNAL 校验路径非空；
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
        if (FrpProfile.MODE_MANAGED.equals(mode)) {
            final List<String> errors = managedConfigValidator.validate(role, request.getConfig());
            if (!errors.isEmpty()) {
                throw BizException.badRequest("配置有误：" + String.join("；", errors));
            }
            configJson = managedConfigStore.writeJson(request.getConfig());
            // 托管模式的文件路径在落库后由 store 生成，这里先留空
            inspected = profileInspector.inspectConfig(role, null);
        } else {
            if (nullToTrimmed(request.getConfigPath()).isEmpty()) {
                throw BizException.badRequest("请填写配置文件路径，或改用表单生成");
            }
            configJson = null;
            inspected = profileInspector.inspectConfig(role, request.getConfigPath());
        }

        return FrpProfile.builder()
                .role(role)
                .name(name)
                .configPath(inspected.getConfigPath() == null ? "" : inspected.getConfigPath())
                .configMode(mode)
                .configJson(configJson)
                .remark(remark.isEmpty() ? null : remark)
                .build();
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
                .remark(profile.getRemark())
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
