package zephyr.app.frp.manager.server.runtime;

/**
 * 自动重启判定（纯函数）：进程意外退出后要不要再拉起来。
 *
 * 为什么单独抽出来：判定涉及 5 个条件，写成 if 链埋在 FrpProcessManager 里既难读也没法单测。
 * 这里保持零依赖，单测直接覆盖各种组合。
 *
 * @author BREEZE
 */
public final class RestartPolicy {

    private RestartPolicy() {
    }

    /**
     * 是否应该自动重启。
     * @param enabled       是否开启自动重启（配置开关）
     * @param usedRestarts  该档案已经自动重启过几次
     * @param maxRestarts   允许的最大自动重启次数（防止配置错导致反复拉起）
     * @param userStopped   是否用户主动停止（主动停止绝不重启）
     * @param profileExists 配置档案是否还存在（删掉的不能重启）
     * @param alreadyRunning 该档案是否已经有别的实例在跑（避免开出第二个进程）
     */
    public static boolean shouldRestart(
            boolean enabled,
            int usedRestarts,
            int maxRestarts,
            boolean userStopped,
            boolean profileExists,
            boolean alreadyRunning) {
        if (!enabled || userStopped || !profileExists || alreadyRunning) {
            return false;
        }
        return usedRestarts < Math.max(0, maxRestarts);
    }
}
