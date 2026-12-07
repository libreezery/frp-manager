package zephyr.app.frp.manager.server.runtime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 自动重启判定单元测试：覆盖开关、次数上限、用户主动停止、档案删除、已有实例等分支。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class RestartPolicyTest {

    @Test
    @DisplayName("正常崩溃且未超次数上限时重启")
    void restartWhenCrashedWithinLimit() {
        assertTrue(RestartPolicy.shouldRestart(true, 0, 3, false, true, false));
        assertTrue(RestartPolicy.shouldRestart(true, 2, 3, false, true, false));
    }

    @Test
    @DisplayName("达到上限后不再重启（防止配置错导致死循环拉起）")
    void stopAtMaxRestarts() {
        assertFalse(RestartPolicy.shouldRestart(true, 3, 3, false, true, false));
        assertFalse(RestartPolicy.shouldRestart(true, 9, 3, false, true, false));
    }

    @Test
    @DisplayName("用户主动停止、开关关闭、档案被删、已有实例都不重启")
    void neverRestartInThoseCases() {
        assertFalse(RestartPolicy.shouldRestart(true, 0, 3, true, true, false), "用户主动停止");
        assertFalse(RestartPolicy.shouldRestart(false, 0, 3, false, true, false), "开关关闭");
        assertFalse(RestartPolicy.shouldRestart(true, 0, 3, false, false, false), "档案不存在");
        assertFalse(RestartPolicy.shouldRestart(true, 0, 3, false, true, true), "已有实例在跑");
    }

    @Test
    @DisplayName("上限为 0 表示不允许自动重启")
    void zeroMaxMeansDisabled() {
        assertFalse(RestartPolicy.shouldRestart(true, 0, 0, false, true, false));
    }
}
