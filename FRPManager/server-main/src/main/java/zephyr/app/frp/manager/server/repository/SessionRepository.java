package zephyr.app.frp.manager.server.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import zephyr.app.frp.manager.server.entity.UserSession;

/**
 * 登录会话读写。
 * 查询时带上过期条件，避免调用方忘记判过期；过期行由 cleanup 定期清理。
 *
 * @author BREEZE
 */
@Repository
public class SessionRepository {

    private static final RowMapper<UserSession> ROW_MAPPER = (rs, rowNum) -> UserSession.builder()
            .token(rs.getString("token"))
            .userId(rs.getLong("user_id"))
            .createdAt(rs.getLong("created_at"))
            .expiresAt(rs.getLong("expires_at"))
            .userAgent(rs.getString("user_agent"))
            .build();

    private final JdbcTemplate jdbcTemplate;

    public SessionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 新建会话（token 冲突概率可忽略；冲突时由主键约束暴露问题） */
    public void insert(String token, long userId, long now, long expiresAt, String userAgent) {
        jdbcTemplate.update(
                "INSERT INTO user_session (token, user_id, created_at, expires_at, user_agent) VALUES (?, ?, ?, ?, ?)",
                token, userId, now, expiresAt, userAgent);
    }

    /** 查有效会话（已过期视为不存在） */
    public Optional<UserSession> findValid(String token, long now) {
        final List<UserSession> rows = jdbcTemplate.query(
                "SELECT * FROM user_session WHERE token = ? AND expires_at > ?", ROW_MAPPER, token, now);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 删除单个会话（登出） */
    public void deleteByToken(String token) {
        jdbcTemplate.update("DELETE FROM user_session WHERE token = ?", token);
    }

    /** 删除某账号的全部会话（改密/禁用时使用） */
    public void deleteByUserId(long userId) {
        jdbcTemplate.update("DELETE FROM user_session WHERE user_id = ?", userId);
    }

    /** 删除某账号除当前 token 之外的会话（改密后保留当前登录） */
    public int deleteByUserIdExceptToken(long userId, String keepToken) {
        return jdbcTemplate.update(
                "DELETE FROM user_session WHERE user_id = ? AND token <> ?", userId, keepToken);
    }

    /** 清理过期会话，返回清理条数（登录时顺带执行，成本极低） */
    public int deleteExpired(long now) {
        return jdbcTemplate.update("DELETE FROM user_session WHERE expires_at <= ?", now);
    }
}
