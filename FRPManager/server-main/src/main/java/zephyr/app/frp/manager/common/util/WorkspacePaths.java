package zephyr.app.frp.manager.common.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 工作区路径：**数据根目录**的唯一解析入口。
 *
 * 为什么要有它：数据库文件、上传的可执行程序、托管/上传的配置文件都在同一个根目录下，
 * 首次进入时用户可以选这个目录。若各处继续各读各的 `@Value`（app.db.file / app.config.dir …），
 * 一旦根目录变了必然出现「数据库在新目录、配置还在旧目录」的错位。
 *
 * 目录布局（root 默认 `./data`，与历史行为完全一致）：
 * <pre>
 *   &lt;root&gt;/frp-manager.db      SQLite 数据库
 *   &lt;root&gt;/bin/&lt;role&gt;/         上传的 frps / frpc
 *   &lt;root&gt;/configs/            托管配置渲染出的 TOML
 *   &lt;root&gt;/configs/library/    配置库（JSON）
 *   &lt;root&gt;/configs/uploaded/   上传的配置文件
 *   &lt;root&gt;/logs/               启动的 frps/frpc 输出日志（每个实例一个文件）
 * </pre>
 *
 * 根目录来源优先级（前三项由 {@link Source} 标记，界面据此决定能否切换）：
 * 1) 系统属性 / 环境变量 `app.root.dir`（显式指定 → 界面不给切换，避免与运维配置打架）；
 * 2) 启动目录下的引导文件 `frp-manager.root`（首次引导写入，重启后生效）；
 * 3) 默认 `./data`（老版本行为）。
 *
 * 单独的 `app.db.file` / `app.config.dir` / … 仍可作为**高级覆盖**：留空即从根目录派生。
 *
 * @author BREEZE
 */
@Component
public class WorkspacePaths {

    private static final Logger log = LoggerFactory.getLogger(WorkspacePaths.class);

    /** 引导文件名（放在启动工作目录下，与数据根目录分离，避免鸡生蛋问题） */
    public static final String BOOTSTRAP_FILE_NAME = "frp-manager.root";

    /** 根目录来源 */
    public enum Source {
        /** 由 app.root.dir 显式指定 */
        PROPERTY("启动参数指定"),
        /** 由启动目录下的 frp-manager.root 引导文件指定 */
        BOOTSTRAP("引导文件指定"),
        /** 默认 ./data */
        DEFAULT("默认位置");

        private final String label;

        Source(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private final Path workingDir;
    private final Path bootstrapFile;
    private final Source source;
    private final Path root;
    private final Path dbFile;
    private final Path configDir;
    private final Path libraryDir;
    private final Path configUploadDir;
    private final Path binDir;
    private final Path logsDir;

    public WorkspacePaths(
            @Value("${app.root.dir:}") String rootProperty,
            @Value("${app.db.file:}") String dbFileProperty,
            @Value("${app.config.dir:}") String configDirProperty,
            @Value("${app.config.library-dir:}") String libraryDirProperty,
            @Value("${app.config.upload-dir:}") String configUploadDirProperty,
            @Value("${app.bin.dir:}") String binDirProperty) {
        this.workingDir = Paths.get("").toAbsolutePath().normalize();
        this.bootstrapFile = workingDir.resolve(BOOTSTRAP_FILE_NAME);

        // 1) 根目录：属性 > 引导文件 > 默认
        final String fromProperty = trimToNull(rootProperty);
        final String fromBootstrap = readBootstrap();
        if (fromProperty != null) {
            this.root = absolute(fromProperty);
            this.source = Source.PROPERTY;
        } else if (fromBootstrap != null) {
            this.root = absolute(fromBootstrap);
            this.source = Source.BOOTSTRAP;
        } else {
            this.root = absolute("data");
            this.source = Source.DEFAULT;
        }

        // 2) 派生路径（高级覆盖属性留空则跟随根目录）
        this.dbFile = derive(dbFileProperty, root.resolve("frp-manager.db"));
        this.configDir = derive(configDirProperty, root.resolve("configs"));
        this.libraryDir = derive(libraryDirProperty, configDir.resolve("library"));
        this.configUploadDir = derive(configUploadDirProperty, configDir.resolve("uploaded"));
        this.binDir = derive(binDirProperty, root.resolve("bin"));
        this.logsDir = root.resolve("logs").toAbsolutePath().normalize();

        log.info("数据根目录: {}（{}），引导文件: {}", root, source.getLabel(), bootstrapFile);
    }

    /** 数据根目录（绝对路径） */
    public Path root() {
        return root;
    }

    /** 根目录来源 */
    public Source source() {
        return source;
    }

    /** 启动工作目录（引导文件所在目录） */
    public Path workingDir() {
        return workingDir;
    }

    /** 引导文件路径（不一定存在） */
    public Path bootstrapFile() {
        return bootstrapFile;
    }

    /** SQLite 数据库文件 */
    public Path dbFile() {
        return dbFile;
    }

    /** 托管配置（TOML）目录 */
    public Path configDir() {
        return configDir;
    }

    /** 配置库（JSON）目录 */
    public Path libraryDir() {
        return libraryDir;
    }

    /** 上传的配置文件目录 */
    public Path configUploadDir() {
        return configUploadDir;
    }

    /** 上传的可执行程序目录 */
    public Path binDir() {
        return binDir;
    }

    /** 运行实例日志目录（启动 frps/frpc 时输出重定向到这里） */
    public Path logsDir() {
        return logsDir;
    }

    /** 界面是否允许切换根目录（被 app.root.dir 显式锁定时不允许） */
    public boolean rootSwitchable() {
        return source != Source.PROPERTY;
    }

    /** 引导文件是否存在（存在即说明用户已经选过根目录） */
    public boolean hasBootstrap() {
        return Files.isRegularFile(bootstrapFile);
    }

    /**
     * 引导文件里写的根目录与当前生效根目录不一致时返回它（即「已切换，等待重启生效」）。
     * @return 待生效根目录；没有或相同则返回 null
     */
    public Path pendingRoot() {
        final String fromBootstrap = readBootstrap();
        if (fromBootstrap == null) {
            return null;
        }
        final Path pending = absolute(fromBootstrap);
        return pending.equals(root) ? null : pending;
    }

    /**
     * 写入引导文件（**重启后生效**：数据库连接在启动时已绑定，运行时不能换）。
     * @param newRoot 新的数据根目录
     */
    public void writeBootstrap(Path newRoot) {
        final String content = "# FRP 管理器数据根目录（由界面写入，也可手动修改）\n"
                + "# 数据库、上传的程序与配置文件都放在这个目录下；修改后需重启服务生效。\n"
                + newRoot.toAbsolutePath().normalize() + System.lineSeparator();
        try {
            Files.createDirectories(bootstrapFile.getParent());
            Files.write(bootstrapFile, content.getBytes(StandardCharsets.UTF_8));
            log.info("引导文件已写入: {} -> {}", bootstrapFile, newRoot);
        } catch (IOException ex) {
            throw new IllegalStateException("写入引导文件失败：" + ex.getMessage(), ex);
        }
    }

    /** 读取引导文件里的路径（忽略空行与 # 注释），没有则返回 null */
    private String readBootstrap() {
        if (!Files.isRegularFile(bootstrapFile)) {
            return null;
        }
        try {
            final List<String> lines = Files.readAllLines(bootstrapFile, StandardCharsets.UTF_8);
            for (String line : lines) {
                final String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    return trimmed;
                }
            }
        } catch (IOException ex) {
            log.warn("读取引导文件失败，按默认根目录处理: {}", bootstrapFile, ex);
        }
        return null;
    }

    /** 派生或覆盖：覆盖属性留空时使用根目录下的默认位置 */
    private Path derive(String override, Path fallback) {
        final String value = trimToNull(override);
        return value == null ? fallback.toAbsolutePath().normalize() : absolute(value);
    }

    /** 相对路径转绝对路径（相对启动工作目录） */
    private Path absolute(String path) {
        return Paths.get(path).toAbsolutePath().normalize();
    }

    /** 去空白，空串按 null 处理 */
    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
