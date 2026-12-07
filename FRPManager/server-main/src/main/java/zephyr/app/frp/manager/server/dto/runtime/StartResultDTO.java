package zephyr.app.frp.manager.server.dto.runtime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 启动结果（POST /api/runtime/start）。
 *
 * 为什么「启动后立刻退出」不走异常而是走这个结构：
 * 1) 这类失败**已经产生了运行记录**（状态 FAILED），前端需要 instanceId 才能点开完整日志；
 * 2) 结论（message）和日志正文（logTail）要分开，界面才能用「日志框」渲染而不是一坨糊在一起的文本；
 * 3) 批量启动时一个失败不影响其它，前端逐条展示更自然。
 *
 * 真正的参数类错误（没配程序、配置文件不存在、已在运行、端口冲突）仍然抛异常返回 4xx。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StartResultDTO {

    /** 是否成功进入运行状态 */
    private boolean started;

    /** 运行实例 id（失败也有，便于查看日志） */
    private long instanceId;

    private long profileId;

    private String profileName;

    /** frps / frpc */
    private String role;

    /** 进程号，启动失败时为空 */
    private Long pid;

    /** 一句话结论（结论已包含「该改什么」的建议） */
    private String message;

    /** 日志尾部（已去掉 ANSI 颜色码），供日志框展示 */
    private String logTail;

    /** 日志文件绝对路径，便于用户直接用编辑器打开 */
    private String logFile;
}
