package zephyr.app.frp.manager.server.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import zephyr.app.frp.manager.server.entity.AppUser;

/**
 * 账号读写（JdbcTemplate + 参数化 SQL，禁止字符串拼接参数）。
 * 只做数据访问，业务规则留在 AuthService。
 *
 * @author BREEZE
 */
@Repository
public class UserRepository {

    private static final RowMapper<AppUser> ROW_MAPPER = (rs, rowNum) -> AppUser.builder()
            .id(rs.getLong("id"))
            .username(rs.getString("username"))
            .passwordHash(rs.getString("password_hash"))
            .displayName(rs.getString("display_name"))
            .createdAt(rs.getLong("created_at"))
            .lastLoginAt(rs.getObject("last_login_at") == null ? null : rs.getLong("last_login_at"))
            .build();

    private final JdbcTemplate jdbcTemplate;

    public UserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 账号总数：>0 即视为已完成首次初始化 */
    public long count() {
        final Long total = jdbcTemplate.queryForObject("SELECT COUNT(1) FROM app_user", Long.class);
        return total == null ? 0L : total;
    }

    /** 按用户名查账号（登录用） */
    public Optional<AppUser> findByUsername(String username) {
        final List<AppUser> rows = jdbcTemplate.query(
                "SELECT * FROM app_user WHERE username = ?", ROW_MAPPER, username);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 按主键查账号（会话换取用户信息用） */
    public Optional<AppUser> findById(long id) {
        final List<AppUser> rows = jdbcTemplate.query("SELECT * FROM app_user WHERE id = ?", ROW_MAPPER, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 取最早创建的账号（用于展示已初始化账号名，前端登录页提示） */
    public Optional<AppUser> findFirst() {
        final List<AppUser> rows = jdbcTemplate.query(
                "SELECT * FROM app_user ORDER BY id LIMIT 1", ROW_MAPPER);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 新增账号并返回自增主键 */
    public long insert(String username, String passwordHash, String displayName, long now) {
        final KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            final java.sql.PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO app_user (username, password_hash, display_name, created_at) VALUES (?, ?, ?, ?)",
                    new String[] {"id"});
            ps.setString(1, username);
            ps.setString(2, passwordHash);
            ps.setString(3, displayName);
            ps.setLong(4, now);
            return ps;
        }, keyHolder);
        final Number key = keyHolder.getKey();
        return key == null ? -1L : key.longValue();
    }

    /** 更新最近登录时间 */
    public void touchLastLogin(long id, long now) {
        jdbcTemplate.update("UPDATE app_user SET last_login_at = ? WHERE id = ?", now, id);
    }

    /** 更新账号名与昵称（用户名唯一性由调用方先查重） */
    public void updateProfile(long id, String username, String displayName) {
        jdbcTemplate.update(
                "UPDATE app_user SET username = ?, display_name = ? WHERE id = ?",
                username, displayName, id);
    }

    /** 更新密码哈希（旧会话由 AuthService 负责清理） */
    public void updatePassword(long id, String passwordHash) {
        jdbcTemplate.update("UPDATE app_user SET password_hash = ? WHERE id = ?", passwordHash, id);
    }
}
