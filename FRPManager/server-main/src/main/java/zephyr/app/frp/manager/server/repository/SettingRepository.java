package zephyr.app.frp.manager.server.repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 应用级键值设置读写（表 app_setting）。
 * 用 key/value 而不是宽表：设置项会随功能增长，加一项不必改表结构。
 *
 * @author BREEZE
 */
@Repository
public class SettingRepository {

    private final JdbcTemplate jdbcTemplate;

    public SettingRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 读取全部设置，key → value */
    public Map<String, String> findAll() {
        final Map<String, String> settings = new LinkedHashMap<>();
        final List<Map<String, Object>> rows =
                jdbcTemplate.queryForList("SELECT key, value FROM app_setting");
        for (Map<String, Object> row : rows) {
            settings.put(String.valueOf(row.get("key")), row.get("value") == null ? "" : String.valueOf(row.get("value")));
        }
        return settings;
    }

    /** 按 key 读取，不存在返回空字符串 */
    public String findValue(String key) {
        final List<String> values = jdbcTemplate.query(
                "SELECT value FROM app_setting WHERE key = ?",
                (rs, rowNum) -> rs.getString("value"), key);
        return values.isEmpty() || values.get(0) == null ? "" : values.get(0);
    }

    /** upsert：存在则更新，不存在则插入 */
    public void upsert(String key, String value, long now) {
        final int updated = jdbcTemplate.update(
                "UPDATE app_setting SET value = ?, updated_at = ? WHERE key = ?", value, now, key);
        if (updated == 0) {
            jdbcTemplate.update(
                    "INSERT INTO app_setting (key, value, updated_at) VALUES (?, ?, ?)", key, value, now);
        }
    }
}
