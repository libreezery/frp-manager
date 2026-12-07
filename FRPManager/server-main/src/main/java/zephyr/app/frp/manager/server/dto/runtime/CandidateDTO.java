package zephyr.app.frp.manager.server.dto.runtime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 可运行档案候选（GET /api/runtime/candidates?role=）：运行弹窗里勾选用的列表。
 *
 * 把「能不能跑」在前端就用标签说清楚，避免用户点了启动才看到报错：
 * runnable=false 时 hint 一定给出可执行的下一步建议。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CandidateDTO {

    private long profileId;

    private String name;

    /** frps / frpc */
    private String role;

    private String configPath;

    private boolean configExists;

    /** 程序路径已配置且文件存在 */
    private boolean exeReady;

    /** 已有实例在运行 */
    private boolean running;

    /** 运行中的实例 id（running=true 时有值） */
    private long instanceId;

    /** 运行中的进程号 */
    private Long pid;

    /** 是否可勾选启动 */
    private boolean runnable;

    /** 不可运行的原因 / 提示 */
    private String hint;
}
