package zephyr.app.frp.manager.server.dto.runtime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 运行实例视图（概览页「运行中」列表与启动/停止接口的返回）。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessDTO {

    /** 实例 id（表 frp_process 主键） */
    private long id;

    private long profileId;

    private String profileName;

    /** frps / frpc */
    private String role;

    private String exePath;

    private String configPath;

    private Long pid;

    /** RUNNING / STOPPED / EXITED / FAILED */
    private String status;

    /** 状态中文名，前端直接展示 */
    private String statusLabel;

    private Integer exitCode;

    private String logFile;

    /** 启动时间（yyyy-MM-dd HH:mm:ss） */
    private String startedAt;

    /** 结束时间，未结束为空 */
    private String stoppedAt;

    /** 已运行时长（如 1 小时 12 分钟），未运行显示运行总时长 */
    private String uptime;

    /** 状态补充说明（手动停止 / 进程已退出 等） */
    private String message;

    /** 进程当前是否存活（落库状态可能滞后，前端以这个为准显示绿点） */
    private boolean alive;
}
