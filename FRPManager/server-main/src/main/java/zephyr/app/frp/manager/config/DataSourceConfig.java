package zephyr.app.frp.manager.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import zephyr.app.frp.manager.common.util.WorkspacePaths;

/**
 * SQLite 数据源：内嵌单文件数据库，零外部依赖。
 * 1) 数据库文件位置由 {@link WorkspacePaths}（数据根目录）决定，启动时自动建目录；
 * 2) 连接池固定 1 个连接：SQLite 同一时刻只允许一个写者，串行化可彻底规避 SQLITE_BUSY；
 * 3) 覆盖 Spring Boot 默认数据源，因此无需在 properties 里配 datasource。
 *
 * 注意：SQLite 路径在启动时绑定，**切换数据根目录后必须重启服务**才会生效。
 *
 * @author BREEZE
 */
@Configuration
public class DataSourceConfig {

    private static final Logger log = LoggerFactory.getLogger(DataSourceConfig.class);

    @Bean
    public DataSource dataSource(WorkspacePaths workspacePaths) throws IOException {
        final Path dbPath = workspacePaths.dbFile();
        final Path parent = dbPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:sqlite:" + dbPath);
        config.setDriverClassName("org.sqlite.JDBC");
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        config.setPoolName("sqlite-pool");
        config.setConnectionTimeout(10_000);
        config.addDataSourceProperty("busy_timeout", "5000");
        log.info("SQLite 数据库文件: {}", dbPath);
        return new HikariDataSource(config);
    }
}
