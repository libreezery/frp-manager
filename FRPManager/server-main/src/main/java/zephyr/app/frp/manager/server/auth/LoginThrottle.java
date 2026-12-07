package zephyr.app.frp.manager.server.auth;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.common.exception.BizException;

/**
 * 登录限流：同一「来源 + 账号」连续失败达到阈值后锁定一段时间。
 *
 * 为什么必须有（开源后会有人直接暴露到公网）：
 * 单账号 + 密码登录，没有限流就等于把爆破入口敞开；这个类不引入任何依赖，
 * 纯内存计数，重启即清零——对本工具（单机自用）足够。
 *
 * 两道阈值：
 * 1) 同一 IP + 同一用户名：{@code app.auth.login-max-attempts} 次失败即锁；
 * 2) 同一 IP 总失败次数达到阈值 × {@value #IP_FACTOR} 次：防止换用户名绕开第一道。
 *
 * 计数窗口：失败后的锁定时长为 {@code app.auth.login-lock-minutes} 分钟，成功登录立即清零。
 * 内存清理：每次检查顺带清理已过期的条目，条目超过 {@value #CLEANUP_THRESHOLD} 时强制整理，
 * 避免长期运行后 Map 无限增长。
 *
 * @author BREEZE
 */
@Component
public class LoginThrottle {

    private static final Logger log = LoggerFactory.getLogger(LoginThrottle.class);

    /** 单 IP 阈值的倍数（相对单账号阈值） */
    private static final int IP_FACTOR = 4;

    /** 条目数超过该值就清理一次过期条目 */
    private static final int CLEANUP_THRESHOLD = 512;

    private final int maxAttempts;
    private final long lockMillis;

    /** key = "u:用户名@IP" 或 "ip:IP" */
    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

    public LoginThrottle(
            @Value("${app.auth.login-max-attempts:5}") int maxAttempts,
            @Value("${app.auth.login-lock-minutes:5}") int lockMinutes) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.lockMillis = Math.max(1, lockMinutes) * 60_000L;
    }

    /**
     * 登录前检查：被锁定时直接拒绝（429），并告知剩余时间。
     * @param username 归一化后的用户名
     * @param clientIp 来源 IP
     */
    public void checkAllowed(String username, String clientIp) {
        final long now = System.currentTimeMillis();
        cleanupIfNeeded(now);
        assertNotLocked(userKey(username, clientIp), now, maxAttempts);
        assertNotLocked(ipKey(clientIp), now, maxAttempts * IP_FACTOR);
    }

    /** 记录一次失败（用户名或密码错误时调用） */
    public void onFailure(String username, String clientIp) {
        final long now = System.currentTimeMillis();
        increment(userKey(username, clientIp), now);
        increment(ipKey(clientIp), now);
    }

    /** 登录成功：清除该来源与账号的失败计数 */
    public void onSuccess(String username, String clientIp) {
        attempts.remove(userKey(username, clientIp));
        attempts.remove(ipKey(clientIp));
    }

    /**
     * 当前是否处于锁定状态（供单测与排查使用）。
     * @return 剩余锁定毫秒数，未锁定返回 0
     */
    public long lockedForMillis(String username, String clientIp) {
        final long now = System.currentTimeMillis();
        final long userLeft = remain(attempts.get(userKey(username, clientIp)), now, maxAttempts);
        final long ipLeft = remain(attempts.get(ipKey(clientIp)), now, maxAttempts * IP_FACTOR);
        return Math.max(userLeft, ipLeft);
    }

    // ==================== 内部实现 ====================

    /** 被锁定时抛 429，消息里给剩余分钟数 */
    private void assertNotLocked(String key, long now, int threshold) {
        final Attempt attempt = attempts.get(key);
        final long left = remain(attempt, now, threshold);
        if (left > 0) {
            final long minutes = Math.max(1, (left + 59_999L) / 60_000L);
            log.warn("登录尝试被限流: {}，剩余 {} 分钟", key, minutes);
            throw BizException.tooManyRequests("登录尝试过于频繁，请 " + minutes + " 分钟后再试");
        }
    }

    /** 累计一次失败；达到阈值则开始锁定计时 */
    private void increment(String key, long now) {
        attempts.compute(key, (ignored, current) -> {
            final Attempt attempt = current == null ? new Attempt() : current;
            attempt.failures++;
            if (attempt.failures >= thresholdOf(key)) {
                attempt.lockedUntil = now + lockMillis;
            }
            attempt.lastTouched = now;
            return attempt;
        });
    }

    /** 阈值：IP 维度是账号维度的 IP_FACTOR 倍 */
    private int thresholdOf(String key) {
        return key.startsWith("ip:") ? maxAttempts * IP_FACTOR : maxAttempts;
    }

    /** 剩余锁定毫秒；未锁定返回 0 */
    private long remain(Attempt attempt, long now, int threshold) {
        if (attempt == null || attempt.failures < threshold) {
            return 0L;
        }
        return Math.max(0L, attempt.lockedUntil - now);
    }

    /** 条目过多时清理：锁定已过期且超过一个锁定周期没动过的记录 */
    private void cleanupIfNeeded(long now) {
        if (attempts.size() < CLEANUP_THRESHOLD) {
            return;
        }
        final Iterator<Map.Entry<String, Attempt>> iterator = attempts.entrySet().iterator();
        while (iterator.hasNext()) {
            final Attempt attempt = iterator.next().getValue();
            if (attempt.lockedUntil < now && now - attempt.lastTouched > lockMillis) {
                iterator.remove();
            }
        }
    }

    private String userKey(String username, String clientIp) {
        return "u:" + (username == null ? "" : username) + "@" + (clientIp == null ? "-" : clientIp);
    }

    private String ipKey(String clientIp) {
        return "ip:" + (clientIp == null ? "-" : clientIp);
    }

    /** 单个来源/账号的失败计数与锁定截止时间 */
    private static final class Attempt {

        private int failures;

        private long lockedUntil;

        private long lastTouched;
    }
}
