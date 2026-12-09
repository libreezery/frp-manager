package zephyr.app.frp.manager.server.runtime;

/**
 * 「现在该不该自动拉起这套档案」的判定（纯函数，可单测）。
 *
 * 抽出来的原因：自启（管理台启动时）与心跳（每 5 分钟）用的是同一套规则，
 * 规则里带「手动停止要尊重」这条容易被后续改动遗漏的条件，单独放一处并加单测最稳。
 *
 * @author BREEZE
 */
public final class AutoStartPolicy {

    private AutoStartPolicy() {
    }

    /**
     * 是否应该自动启动。
     *
     * @param enabled         自动启动机制是否启用（自启/心跳的配置开关）
     * @param autoStart       这套档案是否勾选了「自启」
     * @param manuallyStopped 用户本次是否手动停止过它（手动停止绝不自动拉起）
     * @param alreadyRunning  这套档案是否已经有实例在运行（避免开出第二个进程）
     */
    public static boolean shouldLaunch(
            boolean enabled, boolean autoStart, boolean manuallyStopped, boolean alreadyRunning) {
        return enabled && autoStart && !manuallyStopped && !alreadyRunning;
    }
}
