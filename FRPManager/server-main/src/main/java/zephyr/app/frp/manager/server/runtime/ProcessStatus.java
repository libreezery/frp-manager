package zephyr.app.frp.manager.server.runtime;

/**
 * 运行实例状态机（落库的是枚举名）。
 *
 * RUNNING → STOPPED  用户手动停止
 * RUNNING → EXITED   进程自己退出（配置错、端口被占用、正常运行结束）
 * —     → FAILED     启动阶段就失败（程序不存在、无执行权限、立刻退出）
 *
 * @author BREEZE
 */
public enum ProcessStatus {

    /** 进程存活中 */
    RUNNING,

    /** 用户主动停止 */
    STOPPED,

    /** 进程自行退出 */
    EXITED,

    /** 启动失败 */
    FAILED
}
