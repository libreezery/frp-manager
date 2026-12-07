package zephyr.app.frp.manager.config;

import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 数据库初始化：启动时幂等建表（CREATE TABLE IF NOT EXISTS），无需引入迁移工具。
 * 表结构一旦变更，需同步升级脚本段落并保证对老库也能重复执行。
 *
 * @author BREEZE
 */
@Component
public class DatabaseInitializer implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(DatabaseInitializer.class);

    /** 建表语句：按依赖顺序执行；全部幂等，可重复启动 */
    private static final List<String> DDL = Arrays.asList(
            // 管理员账号（当前仅支持单账号，首次初始化时写入）
            "CREATE TABLE IF NOT EXISTS app_user ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " username TEXT NOT NULL UNIQUE,"
                    + " password_hash TEXT NOT NULL,"
                    + " display_name TEXT,"
                    + " created_at INTEGER NOT NULL,"
                    + " last_login_at INTEGER)",
            // 登录会话：token 为随机串，expires_at 为毫秒时间戳
            "CREATE TABLE IF NOT EXISTS user_session ("
                    + " token TEXT PRIMARY KEY,"
                    + " user_id INTEGER NOT NULL,"
                    + " created_at INTEGER NOT NULL,"
                    + " expires_at INTEGER NOT NULL,"
                    + " user_agent TEXT)",
            "CREATE INDEX IF NOT EXISTS idx_user_session_user ON user_session(user_id)",
            "CREATE INDEX IF NOT EXISTS idx_user_session_expires ON user_session(expires_at)",
            // FRP 配置档案：按角色（frps/frpc）保存多套 exe + 配置文件路径，active=1 为当前启用
            "CREATE TABLE IF NOT EXISTS frp_profile ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " role TEXT NOT NULL,"
                    + " name TEXT NOT NULL,"
                    + " exe_path TEXT NOT NULL,"
                    + " config_path TEXT NOT NULL,"
                    + " config_mode TEXT NOT NULL DEFAULT 'EXTERNAL',"
                    + " config_json TEXT,"
                    + " remark TEXT,"
                    + " active INTEGER NOT NULL DEFAULT 0,"
                    + " created_at INTEGER NOT NULL,"
                    + " updated_at INTEGER NOT NULL)",
            "CREATE UNIQUE INDEX IF NOT EXISTS uk_frp_profile_name ON frp_profile(role, name)",
            // 应用级键值设置（程序路径等）
            "CREATE TABLE IF NOT EXISTS app_setting ("
                    + " key TEXT PRIMARY KEY,"
                    + " value TEXT,"
                    + " updated_at INTEGER NOT NULL)",
            // 部分唯一索引：同一角色只允许一条 active=1
            "CREATE UNIQUE INDEX IF NOT EXISTS uk_frp_profile_active ON frp_profile(role) WHERE active = 1",
            // 运行实例：一次启动 = 一条记录（档案 + 进程 + 日志），用于多进程多配置与管理台重启后接管
            "CREATE TABLE IF NOT EXISTS frp_process ("
                    + " id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + " profile_id INTEGER NOT NULL,"
                    + " profile_name TEXT NOT NULL,"
                    + " role TEXT NOT NULL,"
                    + " exe_path TEXT NOT NULL,"
                    + " config_path TEXT NOT NULL,"
                    + " pid INTEGER,"
                    + " log_file TEXT,"
                    + " status TEXT NOT NULL,"
                    + " exit_code INTEGER,"
                    + " started_at INTEGER NOT NULL,"
                    + " stopped_at INTEGER,"
                    + " message TEXT)",
            "CREATE INDEX IF NOT EXISTS idx_frp_process_status ON frp_process(status)",
            "CREATE INDEX IF NOT EXISTS idx_frp_process_profile ON frp_process(profile_id)");

    private final JdbcTemplate jdbcTemplate;

    public DatabaseInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 启动即执行建表与 SQLite 运行参数（WAL 提升读写并发下的一致性） */
    @Override
    public void afterPropertiesSet() {
        jdbcTemplate.execute("PRAGMA journal_mode=WAL");
        jdbcTemplate.execute("PRAGMA foreign_keys=ON");
        for (String sql : DDL) {
            jdbcTemplate.execute(sql);
        }
        migrateProfileColumns();
        final Integer users = jdbcTemplate.queryForObject("SELECT COUNT(1) FROM app_user", Integer.class);
        log.info("数据库初始化完成，现有账号数: {}", users);
    }

    /**
     * 增量列迁移：老库里 frp_profile 已存在，CREATE TABLE IF NOT EXISTS 不会补列，
     * 因此逐个检查 PRAGMA table_info 后再 ALTER TABLE，保证升级不丢数据。
     */
    private void migrateProfileColumns() {
        ensureColumn("frp_profile", "config_mode", "config_mode TEXT NOT NULL DEFAULT 'EXTERNAL'");
        ensureColumn("frp_profile", "config_json", "config_json TEXT");
    }

    /** 表缺列时补上（幂等） */
    private void ensureColumn(String table, String column, String columnDdl) {
        final List<String> columns = jdbcTemplate.query(
                "PRAGMA table_info(" + table + ")", (rs, rowNum) -> rs.getString("name"));
        if (!columns.contains(column)) {
            jdbcTemplate.execute("ALTER TABLE " + table + " ADD COLUMN " + columnDdl);
            log.info("数据库迁移：{}.{} 已补齐", table, column);
        }
    }
}
