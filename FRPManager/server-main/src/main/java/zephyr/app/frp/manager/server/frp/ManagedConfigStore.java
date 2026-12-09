package zephyr.app.frp.manager.server.frp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.common.enums.AppResponseCode;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.WorkspacePaths;

/**
 * 托管配置存储：表单生成的内容以 JSON 存库，并**原样（美化后）写成 `.json` 配置文件**落到数据根目录下的 `configs`。
 * 为什么不再转 TOML：frp 从 v0.52 起支持 TOML/YAML/JSON（按扩展名识别），直接落 JSON 可以
 * 让「库里的源」「磁盘文件」「界面预览」三处内容完全一致，也避免 JSON→TOML 转换丢字段。
 * 1) JSON 是唯一数据源（Java 可读可写，前端也能直接编辑）；
 * 2) 磁盘文件就是这份 JSON 的美化输出（`role-档案id.json`），供 frpc/frps 直接读取；
 * 3) 只写自己的托管目录，不动用户指定的外部配置文件；
 * 4) 历史版本生成的同名 `.toml` 在下次保存时清掉，避免两份看着都像生效；
 * 5) 写盘前过 {@link ConfigSanitizer}（代理 remark 是管理台字段，frp 会报未知字段），
 *    启动时自检修复早期生成文件（见 {@link #repairLegacyManagedFiles()}）。
 *
 * @author BREEZE
 */
@Component
public class ManagedConfigStore {

    private static final Logger log = LoggerFactory.getLogger(ManagedConfigStore.class);

    /** 托管文件名格式（role-id.json），启动自检只处理这些文件，不碰用户自己的配置文件 */
    private static final Pattern MANAGED_FILE_NAME = Pattern.compile("^(frps|frpc)-\\d+\\.json$");

    private final Path managedDir;
    private final ObjectMapper objectMapper;

    public ManagedConfigStore(WorkspacePaths workspacePaths, ObjectMapper objectMapper) {
        this.managedDir = workspacePaths.configDir();
        this.objectMapper = objectMapper;
        log.info("托管配置目录: {}", managedDir);
    }

    /** 托管配置文件路径：按角色与档案 id 固定（`.json`），便于重复覆盖 */
    public Path targetPath(long profileId, String role) {
        return managedDir.resolve(role + "-" + profileId + ".json");
    }

    /** 老版本生成过的 TOML 路径（仅用于保存成功后清理） */
    private Path legacyTomlPath(long profileId, String role) {
        return managedDir.resolve(role + "-" + profileId + ".toml");
    }

    /**
     * 把配置写成 frp 可直接读取的 JSON 文件，返回绝对路径。
     * 内容 = 库里的 JSON 美化输出，不再做任何格式转换（转换会丢字段）；
     * 写盘前统一过一道 {@link ConfigSanitizer}：代理里的 remark 只留给管理台，frp 严格解析会报未知字段。
     */
    public Path writeConfig(long profileId, String role, Map<String, Object> config) {
        final Path target = targetPath(profileId, role);
        try {
            Files.createDirectories(managedDir);
            final String json = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(ConfigSanitizer.forFrp(config));
            Files.write(target, json.getBytes(StandardCharsets.UTF_8));
            removeLegacyToml(profileId, role);
            log.info("托管配置已生成: {}", target);
            return target;
        } catch (IOException ex) {
            throw new BizException(AppResponseCode.FAIL, "写入托管配置文件失败：" + ex.getMessage());
        }
    }

    /** 删掉同 id 的历史 `.toml`（失败只记日志：删不掉不影响运行） */
    private void removeLegacyToml(long profileId, String role) {
        final Path legacy = legacyTomlPath(profileId, role);
        try {
            if (Files.deleteIfExists(legacy)) {
                log.info("已清理历史 TOML 生成文件: {}", legacy);
            }
        } catch (IOException ex) {
            log.warn("清理历史 TOML 失败（可手动删除）: {}", legacy, ex);
        }
    }

    /** JSON 字符串 → Map；空/非法返回空 Map（不抛异常，避免老数据打不开页面） */
    public Map<String, Object> readJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (IOException ex) {
            log.warn("档案中的 config_json 无法解析，按空配置处理", ex);
            return new LinkedHashMap<>();
        }
    }

    /** Map → 美化后的 JSON 字符串（入库、预览、写盘共用同一份文本，保证三处一致） */
    public String writeJson(Map<String, Object> config) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(config == null ? new LinkedHashMap<>() : config);
        } catch (IOException ex) {
            throw new BizException(AppResponseCode.BAD_REQUEST, "配置内容无法序列化为 JSON");
        }
    }

    // ==================== 启动自检 ====================

    /**
     * 启动自检：清理早期生成的托管文件里残留的代理 `remark`。
     *
     * 背景：表单生成器会把代理备注写进配置 JSON（库里 config_json 保留是必要的，表单回填要用），
     * 而 frp v0.52+ 严格解析配置——代理条目里多一个 `remark` 就会报
     * `unmarshal ProxyConfig error: json: unknown field "remark"` 并拒绝启动。
     * 现在写盘前会被 {@link ConfigSanitizer} 过滤，但**老文件已经在磁盘上**了，
     * 用户不重新保存就仍然起不来，所以启动时扫一遍自己的托管目录做一次性修复。
     *
     * 只处理托管目录里 `role-id.json` 这种文件（都是本管理台生成的），
     * 不碰用户自己指定的配置文件；内容没有待清洗字段时不做任何写入。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void repairLegacyManagedFiles() {
        if (!Files.isDirectory(managedDir)) {
            return;
        }
        int repaired = 0;
        try (Stream<Path> files = Files.list(managedDir)) {
            for (Path file : files.filter(Files::isRegularFile)
                    .filter(path -> MANAGED_FILE_NAME.matcher(path.getFileName().toString()).matches())
                    .collect(Collectors.toList())) {
                if (repairOne(file)) {
                    repaired++;
                }
            }
        } catch (IOException ex) {
            log.warn("启动自检：扫描托管配置目录失败（不影响运行）：{}", ex.getMessage());
            return;
        }
        if (repaired > 0) {
            log.info("启动自检：已清理 {} 份托管配置里的 remark 字段（frp 不认识的字段会导致启动失败）",
                    repaired);
        }
    }

    /** 修复单个托管文件：有 remark 才重写，返回是否改动过 */
    private boolean repairOne(Path file) {
        try {
            final Map<String, Object> parsed = objectMapper.readValue(
                    Files.readString(file, StandardCharsets.UTF_8),
                    new TypeReference<LinkedHashMap<String, Object>>() {});
            final Map<String, Object> cleaned = ConfigSanitizer.forFrp(parsed);
            if (cleaned.equals(parsed)) {
                return false;
            }
            Files.write(file, objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(cleaned).getBytes(StandardCharsets.UTF_8));
            log.info("启动自检：已清理托管配置里的 remark 字段: {}", file);
            return true;
        } catch (IOException | RuntimeException ex) {
            log.warn("启动自检：修复托管配置失败（可在表单里重新保存一次）: {} — {}", file, ex.getMessage());
            return false;
        }
    }

    /** 托管目录路径（前端展示用） */
    public String managedDirText() {
        return managedDir.toString();
    }
}
