package zephyr.app.frp.manager.server.entity;

import lombok.Data;

/**
 * 运行实例记录（表 frp_process）：一次「启动」= 一条记录。
 *
 * 为什么落库而不是只放内存：
 * 1) 管理台重启后进程可能还在跑（尤其 frps），靠这条记录 + PID 才能「接管」而不是显示成未运行；
 * 2) 用户需要看到「哪个档案、什么时候启的、退出码是多少、日志在哪」；
 * 3) 多进程多配置场景下，光靠进程名探测无法区分是哪个档案。
 *
 * @author BREEZE
 */
@Data
public class FrpProcessRecord {

    private long id;

    /** 关联的配置档案 id */
    private long profileId;

    /** 启动时的档案名（档案可能改名/删除，这里留快照） */
    private String profileName;

    /** frps / frpc */
    private String role;

    /** 启动时使用的程序全路径 */
    private String exePath;

    /** 启动时使用的配置文件全路径（-c 参数） */
    private String configPath;

    /** 进程号，启动失败时为空 */
    private Long pid;

    /** 标准输出/错误重定向到的日志文件 */
    private String logFile;

    /** 见 ProcessStatus */
    private String status;

    /** 进程退出码（仅正常启动后有值） */
    private Integer exitCode;

    /** 启动时间（epoch 毫秒） */
    private long startedAt;

    /** 结束时间（epoch 毫秒），未结束为空 */
    private Long stoppedAt;

    /** 人话状态说明（如「手动停止」「启动后立即退出」） */
    private String message;
}
