package zephyr.app.frp.manager.server.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import zephyr.app.frp.manager.server.entity.FrpRemotePanel;

/**
 * 远程 frps 面板读写（表 frp_remote_panel）。
 * 只做存取，字段校验与服务逻辑都在 RemotePanelService。
 *
 * @author BREEZE
 */
@Repository
public class FrpRemotePanelRepository {

    private static final RowMapper<FrpRemotePanel> ROW_MAPPER = (rs, rowNum) -> FrpRemotePanel.builder()
            .id(rs.getLong("id"))
            .name(rs.getString("name"))
            .host(rs.getString("host"))
            .port(rs.getInt("port"))
            .tls(rs.getInt("tls") == 1)
            .username(rs.getString("username"))
            .password(rs.getString("password"))
            .remark(rs.getString("remark"))
            .createdAt(rs.getLong("created_at"))
            .updatedAt(rs.getLong("updated_at"))
            .build();

    private final JdbcTemplate jdbcTemplate;

    public FrpRemotePanelRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 全部远程端（按 id 升序，列表顺序稳定） */
    public List<FrpRemotePanel> findAll() {
        return jdbcTemplate.query("SELECT * FROM frp_remote_panel ORDER BY id ASC", ROW_MAPPER);
    }

    /** 按主键查询 */
    public Optional<FrpRemotePanel> findById(long id) {
        final List<FrpRemotePanel> rows =
                jdbcTemplate.query("SELECT * FROM frp_remote_panel WHERE id = ?", ROW_MAPPER, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 按名称查询（保存前的友好查重，不依赖数据库唯一索引报错） */
    public Optional<FrpRemotePanel> findByName(String name) {
        final List<FrpRemotePanel> rows =
                jdbcTemplate.query("SELECT * FROM frp_remote_panel WHERE name = ?", ROW_MAPPER, name);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 新增，返回自增主键 */
    public long insert(FrpRemotePanel panel, long now) {
        final KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            final java.sql.PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO frp_remote_panel (name, host, port, tls, username, password, remark,"
                            + " created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    new String[] {"id"});
            ps.setString(1, panel.getName());
            ps.setString(2, panel.getHost());
            ps.setInt(3, panel.getPort());
            ps.setInt(4, panel.isTls() ? 1 : 0);
            ps.setString(5, panel.getUsername());
            ps.setString(6, panel.getPassword());
            ps.setString(7, panel.getRemark());
            ps.setLong(8, now);
            ps.setLong(9, now);
            return ps;
        }, keyHolder);
        final Number key = keyHolder.getKey();
        return key == null ? -1L : key.longValue();
    }

    /** 更新可编辑字段 */
    public void update(FrpRemotePanel panel, long now) {
        jdbcTemplate.update(
                "UPDATE frp_remote_panel SET name = ?, host = ?, port = ?, tls = ?, username = ?,"
                        + " password = ?, remark = ?, updated_at = ? WHERE id = ?",
                panel.getName(), panel.getHost(), panel.getPort(), panel.isTls() ? 1 : 0,
                panel.getUsername(), panel.getPassword(), panel.getRemark(), now, panel.getId());
    }

    /** 删除 */
    public void delete(long id) {
        jdbcTemplate.update("DELETE FROM frp_remote_panel WHERE id = ?", id);
    }
}
