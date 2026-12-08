package zephyr.app.frp.manager.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 数据库启动引导：只负责 SQLite 运行参数，**不碰表结构**。
 *
 * 表结构与版本迁移全部交给 Flyway（脚本在 `classpath:db/migration`，配置见 application.properties）：
 * - 新增/修改表 → 新增 `V{n}__xxx.sql`，已发布的脚本不要改（checksum 校验会失败）；
 * - 需要「缺列才补」这类判断（SQLite 没有 ADD COLUMN IF NOT EXISTS）→ 写 Java 迁移；
 * - 迁移在启动时自动执行，失败即启动失败——宁可起不来，也不要带着错结构继续跑。
 *
 * 这里只做与结构无关的事：WAL（读写并发下更稳）、foreign_keys（连接级设置，连接池只有 1 个连接，
 * 启动时开一次即对该连接生效）。
 *
 * @author BREEZE
 */
@Component
public class DatabaseInitializer implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(DatabaseInitializer.class);

    private final JdbcTemplate jdbcTemplate;

    public DatabaseInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 启动即设置 SQLite 运行参数（不改结构，因此不依赖迁移执行顺序） */
    @Override
    public void afterPropertiesSet() {
        jdbcTemplate.execute("PRAGMA journal_mode=WAL");
        jdbcTemplate.execute("PRAGMA foreign_keys=ON");
        log.info("SQLite 运行参数已设置（WAL / foreign_keys）；表结构由 Flyway 维护");
    }
}
