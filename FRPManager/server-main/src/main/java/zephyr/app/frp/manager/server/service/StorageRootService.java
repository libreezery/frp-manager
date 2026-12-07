package zephyr.app.frp.manager.server.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.ByteSizeUtils;
import zephyr.app.frp.manager.common.util.WorkspacePaths;
import zephyr.app.frp.manager.server.dto.setting.StorageRootDTO;

/**
 * 数据根目录切换：把数据库、已上传的程序与配置文件搬到用户选的新目录。
 *
 * 为什么切换必须「预览 + 显式执行 + 提示重启」：
 * 1) 根目录决定数据库文件位置，而 SQLite 连接在启动时就绑定了路径，运行中换不了，
 *    所以写了引导文件后必须重启才真正生效，提示必须说清楚；
 * 2) 迁移会动用户的文件，先用 preview 展示「会搬哪些东西」，用户确认后才执行；
 * 3) 数据库不能直接文件复制（可能正被打开，Windows 还会锁文件），
 *    改用 SQLite 的 `VACUUM INTO` 导出一致性快照，任何平台都安全。
 *
 * 迁移策略：**复制而非移动** —— 旧目录原样保留（里面还有正在使用的数据库），
 * 重启并确认新目录正常后，用户可以自行删除旧目录。
 *
 * @author BREEZE
 */
@Service
public class StorageRootService {

    private static final Logger log = LoggerFactory.getLogger(StorageRootService.class);

    private final WorkspacePaths workspacePaths;
    private final JdbcTemplate jdbcTemplate;

    public StorageRootService(WorkspacePaths workspacePaths, JdbcTemplate jdbcTemplate) {
        this.workspacePaths = workspacePaths;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 预览：只做校验与清单计算，不动任何文件。
     * @param rootDir 用户选的目录（可为相对路径，按启动工作目录解析）
     */
    public StorageRootDTO preview(String rootDir) {
        final Path target = resolveTarget(rootDir);
        final boolean sameAsCurrent = target.equals(workspacePaths.root());
        final List<String> warnings = new ArrayList<>();
        if (!workspacePaths.rootSwitchable()) {
            warnings.add("根目录已通过启动参数 app.root.dir 固定，界面不能切换");
        }
        if (!sameAsCurrent && isNested(workspacePaths.root(), target)) {
            warnings.add("新目录与当前根目录存在包含关系，无法迁移（请选一个独立的目录）");
        }
        return StorageRootDTO.builder()
                .rootDir(target.toString())
                .currentRoot(workspacePaths.root().toString())
                .sameAsCurrent(sameAsCurrent)
                .exists(Files.isDirectory(target))
                .writable(isWritableTarget(target))
                // 这里只反映「是否被启动参数锁定」；新旧目录嵌套属于内容问题，用 warnings 提示、
                // 由 apply 阶段拒绝——否则「选中的就是当前目录」时按钮会被误置灰
                .switchable(workspacePaths.rootSwitchable())
                .hasDatabase(Files.exists(target.resolve(dbFileName())))
                .items(describeMigration())
                .warnings(warnings)
                .applied(false)
                .restartRequired(false)
                .message(sameAsCurrent
                        ? "这就是当前使用的目录"
                        : "将把下列内容复制到新目录，重启服务后生效")
                .build();
    }

    /**
     * 执行切换。
     * 步骤：1) 校验目标 → 2) 建目录 + 可写校验 → 3) 冲突检查 → 4) 数据库快照（VACUUM INTO）
     * → 5) 复制配置目录与程序目录 → 6) 写引导文件 → 7) 返回「需重启」结果。
     *
     * @param rootDir 用户选的目录
     */
    public StorageRootDTO apply(String rootDir) {
        final Path target = resolveTarget(rootDir);

        // 1) 前置校验：可切换、不是同一个、不能互相嵌套
        if (!workspacePaths.rootSwitchable()) {
            throw BizException.badRequest("根目录已通过启动参数 app.root.dir 固定，请在配置里修改");
        }
        if (target.equals(workspacePaths.root())) {
            final StorageRootDTO same = preview(rootDir);
            same.setMessage("目标与当前目录相同，无需切换");
            return same;
        }
        if (isNested(workspacePaths.root(), target)) {
            throw BizException.badRequest("新目录与当前根目录存在包含关系，请选择独立的目录");
        }

        // 2) 目录创建与可写校验
        try {
            Files.createDirectories(target);
        } catch (IOException ex) {
            throw BizException.badRequest("无法创建目录：" + ex.getMessage());
        }
        if (!isWritableTarget(target)) {
            throw BizException.badRequest("目录不可写，请换一个位置或检查权限：" + target);
        }

        // 3) 目标已存在数据库时拒绝，避免覆盖别人的数据
        if (Files.exists(target.resolve(dbFileName()))) {
            throw BizException.badRequest("目标目录已存在数据库文件 " + dbFileName() + "，请选择空目录或先手动备份");
        }

        final List<String> items = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();

        // 4) 数据库：用 VACUUM INTO 导出一致性快照（不依赖文件复制，避免锁冲突）
        final Path sourceDb = workspacePaths.dbFile();
        if (Files.isRegularFile(sourceDb)) {
            snapshotDatabase(sourceDb, target.resolve(dbFileName()));
            items.add("数据库 " + dbFileName() + "（" + ByteSizeUtils.format(sizeOf(sourceDb)) + "）");
        }

        // 5) 配置目录与程序目录：逐个文件复制，同名目标已存在的跳过并提示
        final int configCount = copyTree(workspacePaths.configDir(), target.resolve("configs"), warnings);
        if (configCount > 0) {
            items.add("配置文件 " + configCount + " 个（configs）");
        }
        final int binCount = copyTree(workspacePaths.binDir(), target.resolve("bin"), warnings);
        if (binCount > 0) {
            items.add("上传的程序 " + binCount + " 个（bin）");
        }

        // 6) 写引导文件：重启后 WorkspacePaths 按它解析出新的根目录
        workspacePaths.writeBootstrap(target);
        log.info("数据根目录已切换为 {}（重启后生效），迁移项: {}", target, items);

        // 7) 结果
        return StorageRootDTO.builder()
                .rootDir(target.toString())
                .currentRoot(workspacePaths.root().toString())
                .sameAsCurrent(false)
                .exists(true)
                .writable(true)
                .switchable(true)
                .hasDatabase(false)
                .items(items)
                .warnings(warnings)
                .applied(true)
                .restartRequired(true)
                .message("已切换到新目录，重启管理台服务后生效")
                .build();
    }

    // ==================== 内部实现 ====================

    /** 解析用户输入的目录：空白报错、相对路径按启动工作目录转绝对路径 */
    private Path resolveTarget(String rootDir) {
        if (rootDir == null || rootDir.trim().isEmpty()) {
            throw BizException.badRequest("请选择数据根目录");
        }
        return Paths.get(rootDir.trim()).toAbsolutePath().normalize();
    }

    /** 数据库文件名（如 frp-manager.db） */
    private String dbFileName() {
        final Path fileName = workspacePaths.dbFile().getFileName();
        return fileName == null ? "frp-manager.db" : fileName.toString();
    }

    /** 两个目录是否存在包含关系（相同也算，由调用方另行处理相同的情况） */
    private boolean isNested(Path current, Path target) {
        return target.startsWith(current) || current.startsWith(target);
    }

    /** 目标（或其最近的已存在父目录）是否可写：写一个临时文件再删掉 */
    private boolean isWritableTarget(Path target) {
        Path probe = target;
        while (probe != null && !Files.exists(probe)) {
            probe = probe.getParent();
        }
        if (probe == null || !Files.isDirectory(probe)) {
            return false;
        }
        Path temp = null;
        try {
            temp = Files.createTempFile(probe, ".write-test", ".tmp");
            return true;
        } catch (IOException ex) {
            log.warn("目录不可写: {}", probe, ex);
            return false;
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 临时文件删不掉不影响结论
                }
            }
        }
    }

    /** 迁移清单：数据库 / 配置 / 程序三类，给用户看会搬什么 */
    private List<String> describeMigration() {
        final List<String> items = new ArrayList<>();
        final Path db = workspacePaths.dbFile();
        if (Files.isRegularFile(db)) {
            items.add("数据库 " + dbFileName() + "（" + ByteSizeUtils.format(sizeOf(db)) + "）");
        }
        final long configCount = countFiles(workspacePaths.configDir());
        if (configCount > 0) {
            items.add("配置文件 " + configCount + " 个（configs）");
        }
        final long binCount = countFiles(workspacePaths.binDir());
        if (binCount > 0) {
            items.add("上传的程序 " + binCount + " 个（bin）");
        }
        if (items.isEmpty()) {
            items.add("当前没有需要迁移的数据");
        }
        return items;
    }

    /** 数据库一致性快照：VACUUM INTO 只能在空闲连接上执行，参数不支持占位符，路径需转义单引号 */
    private void snapshotDatabase(Path sourceDb, Path targetDb) {
        final String escaped = targetDb.toString().replace("'", "''");
        try {
            jdbcTemplate.execute("VACUUM INTO '" + escaped + "'");
            log.info("数据库快照已导出: {} -> {}", sourceDb, targetDb);
        } catch (RuntimeException ex) {
            log.error("数据库快照导出失败", ex);
            throw BizException.badRequest(
                    "复制数据库失败：" + ex.getMessage() + "；请确认目标目录可写且不是同一个数据库文件");
        }
    }

    /**
     * 递归复制目录（只复制文件，跳过已存在的同名文件）。
     * @return 实际复制的文件数
     */
    private int copyTree(Path from, Path to, List<String> warnings) {
        if (!Files.isDirectory(from)) {
            return 0;
        }
        int copied = 0;
        try (Stream<Path> stream = Files.walk(from)) {
            for (Path source : stream.filter(Files::isRegularFile).collect(Collectors.toList())) {
                final Path relative = from.relativize(source);
                final Path target = to.resolve(relative);
                if (Files.exists(target)) {
                    warnings.add("已存在，跳过：" + relative);
                    continue;
                }
                Files.createDirectories(target.getParent());
                Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
                copied++;
            }
        } catch (IOException ex) {
            log.warn("复制目录失败: {} -> {}", from, to, ex);
            warnings.add("复制 " + from.getFileName() + " 时有文件失败：" + ex.getMessage());
        }
        return copied;
    }

    /** 统计目录下文件数（用于预览清单），读不到按 0 */
    private long countFiles(Path dir) {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        try (Stream<Path> stream = Files.walk(dir, 3)) {
            return stream.filter(Files::isRegularFile).count();
        } catch (IOException ex) {
            return 0;
        }
    }

    /** 文件大小，取不到按 0 */
    private long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException ex) {
            return 0L;
        }
    }
}
