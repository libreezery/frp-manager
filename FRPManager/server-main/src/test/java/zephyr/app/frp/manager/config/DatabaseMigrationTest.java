package zephyr.app.frp.manager.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Flyway 迁移测试（用临时 SQLite 文件，不碰真实工作区）。
 *
 * 覆盖两件事：
 * 1) 全新库：V1 建出全部表与关键列，V2/V3 不报错；
 * 2) 老库升级：Flyway 之前建的库（frp_profile 没有 config_ 开头的列、也没有 auto_start）baseline → V1 跳过已存在的表
 *    → V2/V3 补列，历史数据保留且补出来的列有合法默认值。
 *
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class DatabaseMigrationTest {

    @Test
    @DisplayName("全新库：建出全部表、索引与关键列")
    void migrateFreshDatabase() throws Exception {
        final Path db = tempDb();

        final int executed = flyway(db).migrate().migrationsExecuted;

        assertTrue(executed >= 3, "应至少执行 V1、V2、V3 三个迁移，实际 " + executed);
        final List<String> tables = tables(db);
        assertTrue(tables.containsAll(Arrays.asList(
                        "app_user", "user_session", "frp_profile", "frp_remote_panel",
                        "app_setting", "frp_process", "flyway_schema_history")),
                "缺表: " + tables);
        assertTrue(columns(db, "frp_profile").containsAll(
                        Arrays.asList("config_mode", "config_json", "config_write_back", "auto_start")),
                "frp_profile 缺列: " + columns(db, "frp_profile"));
        assertTrue(indexes(db).contains("uk_frp_remote_panel_name"), "缺远程端唯一索引: " + indexes(db));
    }

    @Test
    @DisplayName("老库升级：缺的列补齐、历史数据保留、重复启动不再执行")
    void upgradeLegacyDatabase() throws Exception {
        final Path db = tempDb();
        // 造一个 Flyway 之前的老库：frp_profile 没有 config_* 列，且已有一条在用档案
        try (Connection connection = open(db); Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE frp_profile ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " role TEXT NOT NULL,"
                    + " name TEXT NOT NULL,"
                    + " exe_path TEXT NOT NULL,"
                    + " config_path TEXT NOT NULL,"
                    + " remark TEXT,"
                    + " active INTEGER NOT NULL DEFAULT 0,"
                    + " created_at INTEGER NOT NULL,"
                    + " updated_at INTEGER NOT NULL)");
            statement.executeUpdate("INSERT INTO frp_profile"
                    + " (role, name, exe_path, config_path, created_at, updated_at)"
                    + " VALUES ('frps', '旧档案', '', '/data/frps.toml', 1, 1)");
        }

        flyway(db).migrate();

        assertTrue(columns(db, "frp_profile").containsAll(
                        Arrays.asList("config_mode", "config_json", "config_write_back", "auto_start")),
                "老库没有补列: " + columns(db, "frp_profile"));
        try (Connection connection = open(db);
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT name, config_mode, config_write_back, auto_start FROM frp_profile")) {
            assertTrue(rows.next(), "历史档案丢了");
            assertEquals("旧档案", rows.getString("name"));
            // 补出来的列要能容下老数据：有默认值，不会出现 null / 非法值
            assertEquals("EXTERNAL", rows.getString("config_mode"));
            assertEquals(0, rows.getInt("config_write_back"));
            assertEquals(0, rows.getInt("auto_start"));
        }
        // 二次启动幂等：已经是最新版本时不应再执行任何迁移
        assertEquals(0, flyway(db).migrate().migrationsExecuted);
    }

    /** 临时库文件路径 */
    private Path tempDb() throws IOException {
        return Files.createTempDirectory("frp-flyway-test").resolve("frp-manager.db");
    }

    /** 按生产同样的策略加载 Flyway（baseline 到 0 → V1 幂等补齐 → V2 补列） */
    private Flyway flyway(Path db) {
        return Flyway.configure()
                .dataSource("jdbc:sqlite:" + db, null, null)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .cleanDisabled(true)
                .load();
    }

    /** 打开数据库连接 */
    private Connection open(Path db) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + db);
    }

    /** 全部表名 */
    private List<String> tables(Path db) throws SQLException {
        return queryNames(db, "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name");
    }

    /** 全部索引名 */
    private List<String> indexes(Path db) throws SQLException {
        return queryNames(db, "SELECT name FROM sqlite_master WHERE type = 'index' ORDER BY name");
    }

    /** 某表的列名 */
    private List<String> columns(Path db, String table) throws SQLException {
        final List<String> names = new ArrayList<>();
        try (Connection connection = open(db);
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rows.next()) {
                names.add(rows.getString("name"));
            }
        }
        return names;
    }

    /** 跑一条返回单列 name 的查询 */
    private List<String> queryNames(Path db, String sql) throws SQLException {
        final List<String> names = new ArrayList<>();
        try (Connection connection = open(db);
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                names.add(rows.getString(1));
            }
        }
        return names;
    }
}
