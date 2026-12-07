package zephyr.app.frp.manager.server.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import zephyr.app.frp.manager.common.enums.AppResponseCode;
import zephyr.app.frp.manager.common.exception.BizException;

/**
 * 登录限流单元测试：验证阈值锁定、成功清零、IP 维度兜底与 429 响应码。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class LoginThrottleTest {

    /** 阈值 3 次、锁 1 分钟，方便断言 */
    private LoginThrottle throttle() {
        return new LoginThrottle(3, 1);
    }

    @Test
    @DisplayName("同一 IP+账号连续失败达到阈值后被锁定，且返回 429")
    void lockAfterMaxAttempts() {
        final LoginThrottle throttle = throttle();
        final String user = "admin";
        final String ip = "10.0.0.1";

        for (int i = 0; i < 3; i++) {
            throttle.checkAllowed(user, ip);
            throttle.onFailure(user, ip);
        }

        final BizException ex = assertThrows(BizException.class, () -> throttle.checkAllowed(user, ip));
        assertEquals(AppResponseCode.TOO_MANY_REQUESTS, ex.getCode());
        assertTrue(throttle.lockedForMillis(user, ip) > 0, "锁定剩余时间应大于 0");
    }

    @Test
    @DisplayName("登录成功后失败计数清零，可以继续登录")
    void successResetsCounter() {
        final LoginThrottle throttle = throttle();
        throttle.onFailure("admin", "10.0.0.2");
        throttle.onFailure("admin", "10.0.0.2");
        throttle.onSuccess("admin", "10.0.0.2");

        // 清零后再失败两次仍不应锁定（阈值 3）
        throttle.onFailure("admin", "10.0.0.2");
        throttle.onFailure("admin", "10.0.0.2");
        assertDoesNotThrow(() -> throttle.checkAllowed("admin", "10.0.0.2"));
    }

    @Test
    @DisplayName("换用户名也绕不过同一 IP 的总失败阈值")
    void ipThresholdCatchesUsernameRotation() {
        final LoginThrottle throttle = throttle();
        final String ip = "10.0.0.3";
        // 账号阈值 3，IP 阈值 3*4=12：用 12 个不同用户名各失败一次即可触发 IP 维度锁定
        for (int i = 0; i < 12; i++) {
            throttle.onFailure("user" + i, ip);
        }
        final BizException ex = assertThrows(BizException.class, () -> throttle.checkAllowed("another", ip));
        assertEquals(AppResponseCode.TOO_MANY_REQUESTS, ex.getCode());
    }

    @Test
    @DisplayName("不同 IP 之间互不影响")
    void otherIpNotAffected() {
        final LoginThrottle throttle = throttle();
        for (int i = 0; i < 3; i++) {
            throttle.onFailure("admin", "10.0.0.4");
        }
        assertThrows(BizException.class, () -> throttle.checkAllowed("admin", "10.0.0.4"));
        assertDoesNotThrow(() -> throttle.checkAllowed("admin", "10.0.0.5"));
    }
}
