package zephyr.app.frp.manager.server.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import zephyr.app.frp.manager.server.entity.FrpProcessRecord;
import zephyr.app.frp.manager.server.runtime.ProcessStatus;

/**
 * 运行实例（表 frp_process）读写。
 *
 * 约定：
 * 1) 只做数据访问，状态机语义由 FrpProcessManager 负责；
 * 2) 「当前运行中」一律按 status='RUNNING' 查，历史记录按时间倒序；
 * 3) 表会不断增长，插入后裁剪到最近 {@link #KEEP_ROWS} 条（历史只用于排查，不需要永久保留）。
 *
 * @author BREEZE
 */
@Repository
public class FrpProcessRepository {

    /** 保留的历史记录条数 */
    private static final int KEEP_ROWS = 300;

    private static final String COLUMNS = "id, profile_id, profile_name, role, exe_path, config_path,"
            + " pid, log_file, status, exit_code, started_at, stopped_at, message";

    private final JdbcTemplate jdbcTemplate;

    public FrpProcessRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 插入一条实例记录（pid 可空），返回自增 id */
    public long insert(FrpProcessRecord record) {
        jdbcTemplate.update(
                "INSERT INTO frp_process (profile_id, profile_name, role, exe_path, config_path,"
                        + " pid, log_file, status, exit_code, started_at, stopped_at, message)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                record.getProfileId(), record.getProfileName(), record.getRole(), record.getExePath(),
                record.getConfigPath(), record.getPid(), record.getLogFile(), record.getStatus(),
                record.getExitCode(), record.getStartedAt(), record.getStoppedAt(), record.getMessage());
        final Long id = jdbcTemplate.queryForObject("SELECT last_insert_rowid()", Long.class);
        trim();
        return id == null ? 0L : id;
    }

    /** 更新进程号（保留接口：启动失败时先插记录后补 pid 的场景） */
    public void updatePid(long id, Long pid) {
        jdbcTemplate.update("UPDATE frp_process SET pid = ? WHERE id = ?", pid, id);
    }

    /** 更新状态与结束信息 */
    public void updateStatus(long id, ProcessStatus status, Integer exitCode, Long stoppedAt, String message) {
        jdbcTemplate.update(
                "UPDATE frp_process SET status = ?, exit_code = ?, stopped_at = ?, message = ? WHERE id = ?",
                status.name(), exitCode, stoppedAt, message, id);
    }

    /** 按 id 查 */
    public Optional<FrpProcessRecord> findById(long id) {
        final List<FrpProcessRecord> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM frp_process WHERE id = ?", ROW_MAPPER, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 全部运行中的实例（按启动时间正序，前端按先后展示） */
    public List<FrpProcessRecord> findRunning() {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM frp_process WHERE status = ? ORDER BY started_at ASC",
                ROW_MAPPER, ProcessStatus.RUNNING.name());
    }

    /** 某个档案当前运行中的实例（一个档案同时最多一个） */
    public Optional<FrpProcessRecord> findRunningByProfile(long profileId) {
        final List<FrpProcessRecord> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM frp_process WHERE profile_id = ? AND status = ?"
                        + " ORDER BY id DESC LIMIT 1",
                ROW_MAPPER, profileId, ProcessStatus.RUNNING.name());
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 最近的实例记录（含已结束的），按 id 倒序 */
    public List<FrpProcessRecord> findRecent(int limit) {
        return jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM frp_process ORDER BY id DESC LIMIT ?", ROW_MAPPER, limit);
    }

    /** 裁剪历史，只保留最近 KEEP_ROWS 条 */
    private void trim() {
        jdbcTemplate.update(
                "DELETE FROM frp_process WHERE id NOT IN (SELECT id FROM frp_process ORDER BY id DESC LIMIT ?)",
                KEEP_ROWS);
    }

    /** 行映射：字段顺序与 COLUMNS 一致 */
    private static final RowMapper<FrpProcessRecord> ROW_MAPPER = (rs, rowNum) -> {
        final FrpProcessRecord record = new FrpProcessRecord();
        record.setId(rs.getLong("id"));
        record.setProfileId(rs.getLong("profile_id"));
        record.setProfileName(rs.getString("profile_name"));
        record.setRole(rs.getString("role"));
        record.setExePath(rs.getString("exe_path"));
        record.setConfigPath(rs.getString("config_path"));
        final long pid = rs.getLong("pid");
        record.setPid(rs.wasNull() ? null : pid);
        record.setLogFile(rs.getString("log_file"));
        record.setStatus(rs.getString("status"));
        final int exitCode = rs.getInt("exit_code");
        record.setExitCode(rs.wasNull() ? null : exitCode);
        record.setStartedAt(rs.getLong("started_at"));
        final long stoppedAt = rs.getLong("stopped_at");
        record.setStoppedAt(rs.wasNull() ? null : stoppedAt);
        record.setMessage(rs.getString("message"));
        return record;
    };
}
