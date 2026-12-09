package zephyr.app.frp.manager.server.frp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.common.enums.AppResponseCode;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.WorkspacePaths;

/**
 * 外部配置文件写回器：把表单编辑后的内容**覆盖回用户自己指定的配置文件**。
 *
 * 为什么要有它：用户不一定用管理台启动 frp（也可能用 docker / systemd 跑），
 * 所以表单里的修改必须落到用户那份文件上才真正生效，另存一份新文件对它们是没用的。
 *
 * 安全约束（覆盖用户文件是有副作用操作，必须谨慎）：
 * 1) 只写已存在、可写、格式受支持的普通文件（toml / json），yaml 等一律拒绝，绝不猜格式；
 * 2) 按原扩展名渲染（.toml → TOML 文本，.json → JSON 文本），保证 frp 按扩展名还能读；
 * 3) 覆盖前把原文件复制到 {@code <数据根目录>/configs/backup}，同一文件名只保留最近 10 份；备份失败则放弃写回；
 * 4) 先写同目录临时文件再原子替换，避免 docker 场景下 frp 恰好重启读到半截配置；
 * 5) 渲染前过一道 {@link ConfigSanitizer}：代理里的 remark 是管理台备注，frp 严格解析会报未知字段。
 *
 * @author BREEZE
 */
@Component
public class ExternalConfigWriter {

    private static final Logger log = LoggerFactory.getLogger(ExternalConfigWriter.class);

    private static final String FORMAT_TOML = "toml";
    private static final String FORMAT_JSON = "json";

    /** 每个配置文件保留的备份份数（再多就删旧的） */
    private static final int MAX_BACKUPS_PER_FILE = 10;

    /** 备份名时间戳（到毫秒）：连续保存时不会互相覆盖，导致丢失上一版） */
    private static final DateTimeFormatter BACKUP_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final Path backupDir;
    private final ObjectMapper objectMapper;

    public ExternalConfigWriter(WorkspacePaths workspacePaths, ObjectMapper objectMapper) {
        this.backupDir = workspacePaths.configDir().resolve("backup");
        this.objectMapper = objectMapper;
    }

    /** 按扩展名识别格式：toml / json；其它（yaml、ini、无扩展名）返回 null 表示不支持 */
    public String detectFormat(Path file) {
        if (file == null || file.getFileName() == null) {
            return null;
        }
        final String name = file.getFileName().toString().toLowerCase();
        if (name.endsWith(".toml")) {
            return FORMAT_TOML;
        }
        if (name.endsWith(".json")) {
            return FORMAT_JSON;
        }
        return null;
    }

    /** 这份文件能否按原格式写回（前端用来决定「保存时写回」开关的默认值） */
    public boolean supportsWriteBack(Path file) {
        return detectFormat(file) != null;
    }

    /**
     * 校验写回目标：非空、存在、是普通文件、有写权限、格式受支持；返回规范化后的绝对路径。
     * 校验放在保存前做，让用户在表单里就看到问题，而不是点了保存才发现写不进去。
     */
    public Path resolveWritableTarget(String rawPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            throw BizException.badRequest("写回原文件需要指定配置文件路径");
        }
        final Path file = Paths.get(rawPath.trim()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw BizException.badRequest("配置文件不存在，无法写回：" + file);
        }
        if (!Files.isWritable(file)) {
            throw BizException.badRequest("配置文件没有写权限：" + file);
        }
        if (!supportsWriteBack(file)) {
            throw BizException.badRequest("该格式暂不支持写回（仅支持 toml / json）：" + file.getFileName());
        }
        return file;
    }

    /**
     * 把配置写回用户文件。
     * 步骤：1) 按扩展名渲染内容；2) 备份原文件（失败即放弃）；3) 写同目录临时文件并原子替换。
     *
     * @param target 已经过 {@link #resolveWritableTarget(String)} 校验的绝对路径
     * @return 实际写入的路径
     */
    public Path writeBack(Path target, Map<String, Object> config) {
        final String format = detectFormat(target);
        if (format == null) {
            throw BizException.badRequest("该格式暂不支持写回（仅支持 toml / json）：" + target.getFileName());
        }
        // 写回前先清洗：代理里的 remark 是管理台备注，frp 严格解析会当成未知字段直接报错
        final Map<String, Object> safe = ConfigSanitizer.forFrp(config);
        final String text = render(format, safe);
        if (FORMAT_TOML.equals(format)) {
            // 写回前先自检：这类操作会覆盖用户文件，宁可报错也不能悄悄写坏
            verifyTomlRoundTrip(text, safe);
        }
        final byte[] content = text.getBytes(StandardCharsets.UTF_8);
        backup(target);

        Path temp = null;
        try {
            temp = Files.createTempFile(target.getParent(), ".frp-manager-", ".tmp");
            Files.write(temp, content);
            copyPermissions(target, temp);
            moveIntoPlace(temp, target);
            temp = null;
        } catch (IOException ex) {
            throw new BizException(AppResponseCode.FAIL, "写回配置文件失败：" + ex.getMessage());
        } finally {
            deleteQuietly(temp);
        }
        log.info("配置已写回原文件: {}（格式 {}，{} 字节）", target, format, content.length);
        return target;
    }

    /** 备份目录（错误提示与排查用） */
    public String backupDirText() {
        return backupDir.toString();
    }

    /**
     * 写回前自检：把渲染结果再用 TomlLite 解析一遍，与要写入的配置逐值比对。
     * 为什么需要：TomlLite 是「够用就好」的子集解析器，不支持内联表、多行字符串、带引号的键等写法；
     * 用户的 TOML 若用了这些，渲染回去就会丢字段/类型变了——那等于把别人的配置改坏。
     * 比对不通过就抛错，原文件保持不动，并提示用户关掉写回或手改文件。
     */
    private void verifyTomlRoundTrip(String rendered, Map<String, Object> config) {
        final Map<String, Object> reparsed = TomlLite.parse(rendered).toMap();
        if (!sameTable(config == null ? new LinkedHashMap<String, Object>() : config, reparsed)) {
            throw BizException.badRequest(
                    "这份 TOML 里有管理台不支持的写法（如内联表、多行字符串、带引号的键），"
                            + "写回会丢字段，已取消写回，原文件未改动；可关掉「保存时写回原文件」或先手改成普通写法");
        }
    }

    /** 两张表逐值对比（忽略 null；数字按数值比，数字与字符串化数字宽容相等——解析器会把数组里的数字还原成字符串） */
    private boolean sameTable(Map<?, ?> expected, Map<?, ?> actual) {
        final List<String> expectedKeys = keysWithoutNull(expected);
        if (!expectedKeys.equals(keysWithoutNull(actual))) {
            return false;
        }
        for (String key : expectedKeys) {
            if (!sameValue(expected.get(key), actual.get(key))) {
                return false;
            }
        }
        return true;
    }

    /** 取非 null 值的键名（保持顺序，便于和同样保持插入顺序的解析结果对齐） */
    private List<String> keysWithoutNull(Map<?, ?> table) {
        final List<String> keys = new ArrayList<>();
        for (Map.Entry<?, ?> entry : table.entrySet()) {
            if (entry.getValue() != null) {
                keys.add(String.valueOf(entry.getKey()));
            }
        }
        keys.sort(Comparator.naturalOrder());
        return keys;
    }

    /** 单值对比：表/数组递归，数字按数值，其余按字符串宽容对比 */
    private boolean sameValue(Object expected, Object actual) {
        if (expected instanceof Map && actual instanceof Map) {
            return sameTable((Map<?, ?>) expected, (Map<?, ?>) actual);
        }
        if (expected instanceof Collection && actual instanceof Collection) {
            final List<?> left = new ArrayList<>((Collection<?>) expected);
            final List<?> right = new ArrayList<>((Collection<?>) actual);
            if (left.size() != right.size()) {
                return false;
            }
            for (int i = 0; i < left.size(); i++) {
                if (!sameValue(left.get(i), right.get(i))) {
                    return false;
                }
            }
            return true;
        }
        if (expected instanceof Number && actual instanceof Number) {
            return Double.compare(((Number) expected).doubleValue(), ((Number) actual).doubleValue()) == 0;
        }
        return String.valueOf(expected).equals(String.valueOf(actual));
    }

    /** 按目标格式渲染：toml 走 TomlWriter，json 直接美化输出（与托管模式保持一致） */
    private String render(String format, Map<String, Object> config) {
        final Map<String, Object> safe = config == null ? new LinkedHashMap<String, Object>() : config;
        if (FORMAT_TOML.equals(format)) {
            return TomlWriter.render(safe);
        }
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(safe);
        } catch (JsonProcessingException ex) {
            throw new BizException(AppResponseCode.BAD_REQUEST, "配置内容无法序列化为 JSON");
        }
    }

    /**
     * 覆盖前备份：原文件复制到 {@code <数据根目录>/configs/backup}，文件名带时间戳。
     * 备份失败直接抛错——宁可这次保存失败，也不能让用户的原文件在无备份的情况下被改掉。
     */
    private void backup(Path target) {
        if (!Files.isRegularFile(target)) {
            return;
        }
        try {
            if (Files.size(target) == 0) {
                return;
            }
            Files.createDirectories(backupDir);
            final String fileName = target.getFileName().toString();
            final Path backupFile = backupDir.resolve(
                    fileName + "-" + LocalDateTime.now().format(BACKUP_STAMP) + ".bak");
            Files.copy(target, backupFile, StandardCopyOption.REPLACE_EXISTING);
            pruneBackups(fileName);
        } catch (IOException ex) {
            throw new BizException(AppResponseCode.FAIL,
                    "备份原配置失败，已取消写回（" + backupDir + "）：" + ex.getMessage());
        }
    }

    /** 同一文件只留最近 N 份备份：按名字倒序，超出的删掉（失败只记日志，不影响本次保存） */
    private void pruneBackups(String fileName) {
        final List<Path> backups = new ArrayList<>();
        try (Stream<Path> stream = Files.list(backupDir)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(fileName + "-"))
                    .forEach(backups::add);
        } catch (IOException ex) {
            log.warn("清理备份时读取目录失败（忽略）: {}", backupDir, ex);
            return;
        }
        backups.sort(Comparator.comparing((Path path) -> path.getFileName().toString()).reversed());
        for (int i = MAX_BACKUPS_PER_FILE; i < backups.size(); i++) {
            try {
                Files.deleteIfExists(backups.get(i));
            } catch (IOException ex) {
                log.warn("删除旧备份失败（忽略）: {}", backups.get(i), ex);
            }
        }
    }

    /** 临时文件 → 目标文件：优先原子替换，文件系统不支持时退化成普通覆盖 */
    private void moveIntoPlace(Path temp, Path target) throws IOException {
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 尽量沿用原文件的权限位：Linux 上替换文件会丢权限，docker 挂载时常因此踩坑 */
    private void copyPermissions(Path source, Path temp) {
        try {
            Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(source));
        } catch (IOException | UnsupportedOperationException ex) {
            // Windows / 非 POSIX 文件系统：忽略
        }
    }

    /** 删临时文件：删不掉只记日志（残留不影响主流程） */
    private void deleteQuietly(Path temp) {
        if (temp == null) {
            return;
        }
        try {
            Files.deleteIfExists(temp);
        } catch (IOException ex) {
            log.warn("删除临时文件失败（可手动清理）: {}", temp, ex);
        }
    }
}
