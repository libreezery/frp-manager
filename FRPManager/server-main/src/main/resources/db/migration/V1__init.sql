--
-- FRP 管理器 初始库结构（Flyway V1）
--
-- 说明：
-- 1) 这份脚本 = 引入 Flyway 时数据库的完整结构，是整个 schema 的唯一来源；
--    以后的变更一律新增 V2__、V3__…，**不要回头改这个文件**（已发布的迁移不可变，改了 checksum 校验会失败）。
-- 2) 全部语句都是 IF NOT EXISTS：老库（Flyway 之前由 DatabaseInitializer 建的）baseline 到 0 后会重新执行本文件，
--    已存在的表/索引直接跳过，缺什么补什么——这正是升级老库需要的「补齐」行为。
-- 3) 老库可能缺列（CREATE TABLE IF NOT EXISTS 补不了列），由 V2 的 Java 迁移修复。
--

-- 管理员账号（当前仅支持单账号，首次初始化时写入）
CREATE TABLE IF NOT EXISTS app_user (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    display_name TEXT,
    created_at INTEGER NOT NULL,
    last_login_at INTEGER
);

-- 登录会话：token 为随机串，expires_at 为毫秒时间戳
CREATE TABLE IF NOT EXISTS user_session (
    token TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL,
    created_at INTEGER NOT NULL,
    expires_at INTEGER NOT NULL,
    user_agent TEXT
);
CREATE INDEX IF NOT EXISTS idx_user_session_user ON user_session(user_id);
CREATE INDEX IF NOT EXISTS idx_user_session_expires ON user_session(expires_at);

-- FRP 配置档案：按角色（frps/frpc）保存多套配置
--   config_mode: EXTERNAL（用户本地文件） / MANAGED（表单生成，JSON 存在 config_json）
--   config_write_back: MANAGED 时是否把内容写回 config_path 指向的用户文件
CREATE TABLE IF NOT EXISTS frp_profile (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    role TEXT NOT NULL,
    name TEXT NOT NULL,
    exe_path TEXT NOT NULL,
    config_path TEXT NOT NULL,
    config_mode TEXT NOT NULL DEFAULT 'EXTERNAL',
    config_json TEXT,
    config_write_back INTEGER NOT NULL DEFAULT 0,
    remark TEXT,
    active INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_frp_profile_name ON frp_profile(role, name);
-- 历史遗留：早期「同角色只能启用一套」的部分唯一索引，代码已不再读写，仅为兼容老库保留
CREATE UNIQUE INDEX IF NOT EXISTS uk_frp_profile_active ON frp_profile(role) WHERE active = 1;

-- 远程 frps 面板：frps 跑在别的服务器（常见是 docker）时，管理台直连它的 webServer 面板取监控
CREATE TABLE IF NOT EXISTS frp_remote_panel (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    host TEXT NOT NULL,
    port INTEGER NOT NULL,
    tls INTEGER NOT NULL DEFAULT 0,
    username TEXT,
    password TEXT,
    remark TEXT,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_frp_remote_panel_name ON frp_remote_panel(name);

-- 应用级键值设置（程序路径等）
CREATE TABLE IF NOT EXISTS app_setting (
    key TEXT PRIMARY KEY,
    value TEXT,
    updated_at INTEGER NOT NULL
);

-- 运行实例：一次启动 = 一条记录（档案 + 进程 + 日志），用于多进程多配置与管理台重启后接管
CREATE TABLE IF NOT EXISTS frp_process (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    profile_id INTEGER NOT NULL,
    profile_name TEXT NOT NULL,
    role TEXT NOT NULL,
    exe_path TEXT NOT NULL,
    config_path TEXT NOT NULL,
    pid INTEGER,
    log_file TEXT,
    status TEXT NOT NULL,
    exit_code INTEGER,
    started_at INTEGER NOT NULL,
    stopped_at INTEGER,
    message TEXT
);
CREATE INDEX IF NOT EXISTS idx_frp_process_status ON frp_process(status);
CREATE INDEX IF NOT EXISTS idx_frp_process_profile ON frp_process(profile_id);
