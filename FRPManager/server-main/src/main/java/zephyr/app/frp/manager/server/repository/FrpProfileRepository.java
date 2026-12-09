package zephyr.app.frp.manager.server.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import zephyr.app.frp.manager.server.entity.FrpProfile;

/**
 * FRP 配置档案读写。
 * 说明：`active` 列与「同角色唯一启用」索引是历史遗留（早期"一套管理台只跟一份配置"），
 * 现在多进程并行后不再使用，本类不再读写它。
 *
 * @author BREEZE
 */
@Repository
public class FrpProfileRepository {

    private static final RowMapper<FrpProfile> ROW_MAPPER = (rs, rowNum) -> FrpProfile.builder()
            .id(rs.getLong("id"))
            .role(rs.getString("role"))
            .name(rs.getString("name"))
            .configPath(rs.getString("config_path"))
            .configMode(rs.getString("config_mode"))
            .configJson(rs.getString("config_json"))
            .writeBack(rs.getInt("config_write_back") == 1)
            .remark(rs.getString("remark"))
            .autoStart(rs.getInt("auto_start") == 1)
            .active(rs.getInt("active") == 1)
            .createdAt(rs.getLong("created_at"))
            .updatedAt(rs.getLong("updated_at"))
            .build();

    private final JdbcTemplate jdbcTemplate;

    public FrpProfileRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 全部档案，启用中的排前面（列表页直接按此顺序渲染） */
    public List<FrpProfile> findAll() {
        return jdbcTemplate.query(
                "SELECT * FROM frp_profile ORDER BY role ASC, id ASC", ROW_MAPPER);
    }

    /** 按角色查询（role 为空则返回全部） */
    public List<FrpProfile> findByRole(String role) {
        if (role == null || role.isEmpty()) {
            return findAll();
        }
        return jdbcTemplate.query(
                "SELECT * FROM frp_profile WHERE role = ? ORDER BY id ASC", ROW_MAPPER, role);
    }

    /** 勾选了「自启」的全部档案（自启与后台心跳按这份清单守护） */
    public List<FrpProfile> findAutoStart() {
        return jdbcTemplate.query(
                "SELECT * FROM frp_profile WHERE auto_start = 1 ORDER BY role ASC, id ASC", ROW_MAPPER);
    }


    /** 按主键查询 */
    public Optional<FrpProfile> findById(long id) {
        final List<FrpProfile> rows = jdbcTemplate.query("SELECT * FROM frp_profile WHERE id = ?", ROW_MAPPER, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 档案总数（统计用） */
    public long count() {
        final Long total = jdbcTemplate.queryForObject("SELECT COUNT(1) FROM frp_profile", Long.class);
        return total == null ? 0L : total;
    }

    /** 同角色内按名称查重（保存前做友好提示，不依赖数据库抛唯一约束） */
    public Optional<FrpProfile> findByRoleAndName(String role, String name) {
        final List<FrpProfile> rows = jdbcTemplate.query(
                "SELECT * FROM frp_profile WHERE role = ? AND name = ?", ROW_MAPPER, role, name);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 新增档案，返回自增主键；exe_path 为历史列（已迁到系统设置），统一写空串 */
    public long insert(FrpProfile profile, long now) {
        final KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            final java.sql.PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO frp_profile (role, name, exe_path, config_path, config_mode, config_json,"
                            + " config_write_back, remark, auto_start, active, created_at, updated_at)"
                            + " VALUES (?, ?, '', ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new String[] {"id"});
            ps.setString(1, profile.getRole());
            ps.setString(2, profile.getName());
            ps.setString(3, profile.getConfigPath());
            ps.setString(4, profile.getConfigMode());
            ps.setString(5, profile.getConfigJson());
            ps.setInt(6, profile.isWriteBack() ? 1 : 0);
            ps.setString(7, profile.getRemark());
            ps.setInt(8, profile.isAutoStart() ? 1 : 0);
            ps.setInt(9, profile.isActive() ? 1 : 0);
            ps.setLong(10, now);
            ps.setLong(11, now);
            return ps;
        }, keyHolder);
        final Number key = keyHolder.getKey();
        return key == null ? -1L : key.longValue();
    }

    /** 更新档案的可编辑字段（role 不允许改，避免启用标记错位） */
    public void update(FrpProfile profile, long now) {
        jdbcTemplate.update(
                "UPDATE frp_profile SET name = ?, config_path = ?, config_mode = ?, config_json = ?,"
                        + " config_write_back = ?, remark = ?, auto_start = ?, updated_at = ? WHERE id = ?",
                profile.getName(), profile.getConfigPath(), profile.getConfigMode(),
                profile.getConfigJson(), profile.isWriteBack() ? 1 : 0, profile.getRemark(),
                profile.isAutoStart() ? 1 : 0, now, profile.getId());
    }

    /** 只改「自启」标记（档案卡片上的开关，不碰配置内容） */
    public void updateAutoStart(long id, boolean autoStart, long now) {
        jdbcTemplate.update(
                "UPDATE frp_profile SET auto_start = ?, updated_at = ? WHERE id = ?",
                autoStart ? 1 : 0, now, id);
    }

    /** 删除档案 */
    public void delete(long id) {
        jdbcTemplate.update("DELETE FROM frp_profile WHERE id = ?", id);
    }


}
