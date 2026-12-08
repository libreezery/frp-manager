package db.migration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * V2：给「Flyway 之前的老库」补齐 frp_profile 缺失的列。
 *
 * 为什么用 Java 迁移而不是 SQL：
 * 1) SQLite 的 `ALTER TABLE ... ADD COLUMN` 没有 IF NOT EXISTS，纯 SQL 做不到「缺了才加」；
 * 2) V1 里的 CREATE TABLE IF NOT EXISTS 对已存在的表是整体跳过，补不了列——老库升级只能逐列检查；
 * 3) 逻辑就是原来 DatabaseInitializer 里的 ensureColumn，搬到这里后 schema 变更只剩 Flyway 一条路。
 *
 * 幂等：先 PRAGMA table_info 查列，缺了才 ALTER；表不存在（全新库由 V1 建）直接跳过。
 * 注意：这个文件发布后不要再改（checksum 会变，validate 会失败）。
 *
 * @author BREEZE
 */
public class V2__Legacy_column_repair extends BaseJavaMigration {

    /** 老库可能缺的列：表名 → (列名, 列定义) */
    private static final Object[][] LEGACY_COLUMNS = {
        {"frp_profile", "config_mode", "config_mode TEXT NOT NULL DEFAULT 'EXTERNAL'"},
        {"frp_profile", "config_json", "config_json TEXT"},
        {"frp_profile", "config_write_back", "config_write_back INTEGER NOT NULL DEFAULT 0"},
    };

    @Override
    public void migrate(Context context) throws Exception {
        final Connection connection = context.getConnection();
        for (Object[] entry : LEGACY_COLUMNS) {
            ensureColumn(connection, (String) entry[0], (String) entry[1], (String) entry[2]);
        }
    }

    /** 表缺列时补上；表不存在则跳过（由 V1 负责建表） */
    private void ensureColumn(Connection connection, String table, String column, String columnDdl)
            throws SQLException {
        final List<String> columns = columnNames(connection, table);
        if (columns.isEmpty() || columns.contains(column)) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + columnDdl);
        }
    }

    /** 读 PRAGMA table_info 拿列名；表不存在时返回空列表 */
    private List<String> columnNames(Connection connection, String table) throws SQLException {
        final List<String> names = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rows.next()) {
                names.add(rows.getString("name"));
            }
        }
        return names;
    }
}
