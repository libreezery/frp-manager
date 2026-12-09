package zephyr.app.frp.manager.server.dto.runtime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 概览页「配置运行」网格里的一张卡（GET /api/dashboard/overview 的 runtime.cards）。
 *
 * 为什么由后端算好：卡片要同时表达「有没有在跑」「能不能跑」「上次为什么挂」三件事，
 * 这些数据分散在档案表 + 运行记录里，前端拼接既费请求也容易不同步。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RunCardDTO {

    private long profileId;

    /** 档案名 */
    private String name;

    /** frps / frpc */
    private String role;

    private String configPath;

    private boolean configExists;

    /** 程序路径已配置且文件存在 */
    private boolean exeReady;

    /** 是否可以点「运行」 */
    private boolean runnable;

    /** 不可运行的原因 */
    private String hint;

    /** 这套配置里的代理条数（仅 frpc 有意义；frps 为 0） */
    private int proxyCount;

    /** 是否勾选了「自启」（概览卡片上显示标记） */
    private boolean autoStart;

    /** 当前是否在运行 */
    private boolean running;

    /** 运行中的实例 id（running=true 时有值） */
    private long instanceId;

    private Long pid;

    /** 已运行时长（运行中） */
    private String uptime;

    /** 最近一次运行结果：状态标签，如「已停止」「启动失败」；从未运行过为空 */
    private String lastStatusLabel;

    /** 最近一次结果状态码：RUNNING/STOPPED/EXITED/FAILED */
    private String lastStatus;

    /** 最近一次结果说明（失败原因在这） */
    private String lastMessage;

    /** 最近一次启动时间 */
    private String lastStartedAt;

    /** 是否有可查看的日志（从未运行过为 false） */
    private boolean hasLog;

    /** 日志文件路径（供日志弹窗展示） */
    private String logFile;

    /** 最近一次运行的实例 id（点「日志」用） */
    private long lastInstanceId;
}
