package zephyr.app.frp.manager.server.runtime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 自启/心跳判定单元测试：覆盖开关、未勾自启、手动停止、已有实例等分支。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class AutoStartPolicyTest {

    @Test
    @DisplayName("勾了自启、没在跑、没被手动停止时拉起")
    void launchWhenEligible() {
        assertTrue(AutoStartPolicy.shouldLaunch(true, true, false, false));
    }

    @Test
    @DisplayName("总开关关闭时不拉起")
    void skipWhenDisabled() {
        assertFalse(AutoStartPolicy.shouldLaunch(false, true, false, false));
    }

    @Test
    @DisplayName("没勾自启的档案一律不动（避免拉起用户不想要的配置）")
    void skipWhenAutoStartOff() {
        assertFalse(AutoStartPolicy.shouldLaunch(true, false, false, false));
    }

    @Test
    @DisplayName("用户手动停止过就不再拉起（否则用户停不掉进程）")
    void skipWhenManuallyStopped() {
        assertFalse(AutoStartPolicy.shouldLaunch(true, true, true, false));
    }

    @Test
    @DisplayName("已经有实例在跑时不重复启动")
    void skipWhenAlreadyRunning() {
        assertFalse(AutoStartPolicy.shouldLaunch(true, true, false, true));
    }
}
