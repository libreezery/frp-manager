package zephyr.app.frp.manager.server.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import zephyr.app.frp.manager.common.enums.AppResponseCode;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.TimeUtils;
import zephyr.app.frp.manager.common.util.WorkspacePaths;
import zephyr.app.frp.manager.server.dto.config.ConfigLibraryItem;
import zephyr.app.frp.manager.server.dto.config.ConfigLibrarySaveRequest;
import zephyr.app.frp.manager.server.frp.ManagedConfigValidator;
import zephyr.app.frp.manager.server.frp.ProfileInspector;

/**
 * 配置库：把「表单生成」的 JSON 配置存成一个个文件，便于反复取用与切换。
 *
 * 设计取舍：
 * 1) 一条配置 = 一个 JSON 文件（数据根目录下 `configs/library/<role>-<名称>.json`），
 *    好处是脱离数据库也能看、能备份、能手改；
 * 2) 文件名即名称，读取/删除都以文件名为准，因此对文件名做严格白名单校验，杜绝路径穿越；
 * 3) 保存前用与档案相同的语义校验，避免存进去一堆 frp 跑不起来的配置。
 *
 * @author BREEZE
 */
@Service
public class ConfigLibraryService {

    private static final Logger log = LoggerFactory.getLogger(ConfigLibraryService.class);

    private static final String FILE_SUFFIX = ".json";
    private static final int NAME_MAX_LENGTH = 40;
    private static final String SAFE_NAME_PATTERN = "^[A-Za-z0-9\\u4e00-\\u9fa5 _.-]+$";

    private final Path libraryDir;
    private final ObjectMapper objectMapper;
    private final ManagedConfigValidator managedConfigValidator;
    private final ProfileInspector profileInspector;

    public ConfigLibraryService(
            WorkspacePaths workspacePaths,
            ObjectMapper objectMapper,
            ManagedConfigValidator managedConfigValidator,
            ProfileInspector profileInspector) {
        this.libraryDir = workspacePaths.libraryDir();
        this.objectMapper = objectMapper;
        this.managedConfigValidator = managedConfigValidator;
        this.profileInspector = profileInspector;
        log.info("配置库目录: {}", this.libraryDir);
    }

    /** 列出配置库条目（按修改时间倒序），可按角色过滤 */
    public List<ConfigLibraryItem> list(String role) {
        final String normalized = (role == null || role.trim().isEmpty())
                ? null
                : profileInspector.normalizeRole(role);
        if (!Files.isDirectory(libraryDir)) {
            return new ArrayList<>();
        }
        final List<ConfigLibraryItem> items = new ArrayList<>();
        try (Stream<Path> stream = Files.list(libraryDir)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(FILE_SUFFIX))
                    .forEach(path -> {
                        final ConfigLibraryItem item = toItem(path);
                        if (item != null && (normalized == null || normalized.equals(item.getRole()))) {
                            items.add(item);
                        }
                    });
        } catch (IOException ex) {
            log.warn("读取配置库目录失败: {}", libraryDir, ex);
            throw new BizException(AppResponseCode.FAIL, "读取配置库目录失败：" + ex.getMessage());
        }
        items.sort(Comparator.comparing(ConfigLibraryItem::getUpdatedAt).reversed()
                .thenComparing(ConfigLibraryItem::getFileName));
        return items;
    }

    /** 读取某个条目的原始 JSON 文本 */
    public String read(String fileName) {
        final Path file = resolveSafely(fileName);
        if (!Files.isRegularFile(file)) {
            throw new BizException(AppResponseCode.NOT_FOUND, "配置不存在：" + fileName);
        }
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new BizException(AppResponseCode.FAIL, "读取配置失败：" + ex.getMessage());
        }
    }

    /**
     * 保存条目：校验 → 生成安全文件名（重名自动加序号）→ 写盘。
     * 内容与文件名都会被规范化，确保只写配置库目录内的文件。
     */
    public ConfigLibraryItem save(ConfigLibrarySaveRequest request) {
        if (request == null) {
            throw BizException.badRequest("请求内容不能为空");
        }
        final String role = profileInspector.normalizeRole(request.getRole());
        final List<String> errors = managedConfigValidator.validate(role, request.getConfig());
        if (!errors.isEmpty()) {
            throw BizException.badRequest("配置有误：" + String.join("；", errors));
        }
        final String baseName = sanitizeName(request.getName(), role);
        try {
            Files.createDirectories(libraryDir);
            final Path target = uniquePath(baseName);
            Files.write(target, toPrettyJson(request.getConfig()).getBytes(StandardCharsets.UTF_8));
            log.info("配置已保存到配置库: {}", target);
            return toItem(target);
        } catch (IOException ex) {
            throw new BizException(AppResponseCode.FAIL, "写入配置库失败：" + ex.getMessage());
        }
    }

    /** 删除条目（只允许配置库目录内的 .json 文件） */
    public void delete(String fileName) {
        final Path file = resolveSafely(fileName);
        try {
            if (!Files.deleteIfExists(file)) {
                throw new BizException(AppResponseCode.NOT_FOUND, "配置不存在：" + fileName);
            }
            log.info("配置库条目已删除: {}", file);
        } catch (IOException ex) {
            throw new BizException(AppResponseCode.FAIL, "删除配置失败：" + ex.getMessage());
        }
    }

    /** 文件 → 条目；内容解析失败也不影响列出（角色按文件名前缀兜底） */
    private ConfigLibraryItem toItem(Path path) {
        final String fileName = path.getFileName().toString();
        final String name = fileName.substring(0, fileName.length() - FILE_SUFFIX.length());
        try {
            final Map<String, Object> config = objectMapper.readValue(
                    new String(Files.readAllBytes(path), StandardCharsets.UTF_8),
                    new TypeReference<LinkedHashMap<String, Object>>() {});
            final String role = detectRole(name, config);
            return ConfigLibraryItem.builder()
                    .fileName(fileName)
                    .name(name)
                    .role(role)
                    .size(Files.size(path))
                    .updatedAt(TimeUtils.format(Files.getLastModifiedTime(path).toMillis()))
                    .build();
        } catch (IOException ex) {
            log.warn("跳过无法解析的配置库文件: {}", path);
            return null;
        }
    }

    /** 角色推断：文件名前缀优先，其次看是否含 serverAddr（frpc）或 bindPort（frps） */
    private String detectRole(String name, Map<String, Object> config) {
        if (name.toLowerCase().startsWith(ProfileInspector.ROLE_FRPS)) {
            return ProfileInspector.ROLE_FRPS;
        }
        if (name.toLowerCase().startsWith(ProfileInspector.ROLE_FRPC)) {
            return ProfileInspector.ROLE_FRPC;
        }
        return config.containsKey("serverAddr") ? ProfileInspector.ROLE_FRPC : ProfileInspector.ROLE_FRPS;
    }

    /** 名称规范化：去扩展名、替换非法字符、限长；空名称退化为「<role>-配置」 */
    private String sanitizeName(String rawName, String role) {
        String name = rawName == null ? "" : rawName.trim();
        if (name.toLowerCase().endsWith(FILE_SUFFIX)) {
            name = name.substring(0, name.length() - FILE_SUFFIX.length());
        }
        if (name.isEmpty()) {
            return role + "-配置-" + System.currentTimeMillis();
        }
        name = name.replaceAll("[\\\\/:*?\"<>|]", "-");
        if (!name.matches(SAFE_NAME_PATTERN)) {
            // 含中文标点等仍不安全时，退化为时间戳命名，避免写坏路径
            name = role + "-配置-" + System.currentTimeMillis();
        }
        if (name.length() > NAME_MAX_LENGTH) {
            name = name.substring(0, NAME_MAX_LENGTH);
        }
        return name.toLowerCase().startsWith(role) ? name : role + "-" + name;
    }

    /** 同名不覆盖：存在时依次尝试 -1、-2 … */
    private Path uniquePath(String baseName) {
        Path candidate = libraryDir.resolve(baseName + FILE_SUFFIX);
        int index = 1;
        while (Files.exists(candidate)) {
            candidate = libraryDir.resolve(baseName + "-" + index + FILE_SUFFIX);
            index += 1;
            if (index > 999) {
                throw new BizException(AppResponseCode.CONFLICT, "同名配置过多，请换一个名称");
            }
        }
        return candidate;
    }

    /** 文件名 → 配置库内的绝对路径，任何越界访问一律拒绝 */
    private Path resolveSafely(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            throw BizException.badRequest("文件名不能为空");
        }
        final String name = fileName.trim();
        if (name.contains("..") || name.contains("/") || name.contains("\\")
                || !name.toLowerCase().endsWith(FILE_SUFFIX)) {
            throw BizException.badRequest("非法文件名：" + fileName);
        }
        final Path resolved = libraryDir.resolve(name).normalize();
        if (!resolved.startsWith(libraryDir)) {
            throw BizException.badRequest("非法文件名：" + fileName);
        }
        return resolved;
    }

    /** 美化输出，方便用户直接打开文件阅读或复制 */
    private String toPrettyJson(Map<String, Object> config) throws IOException {
        return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(config);
    }
}
