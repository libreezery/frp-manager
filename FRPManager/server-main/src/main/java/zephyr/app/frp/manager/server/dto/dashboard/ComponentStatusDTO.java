package zephyr.app.frp.manager.server.dto.dashboard;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 单个 FRP 组件（frps 或 frpc）的状态。
 * 路径来源是「当前启用的配置档案」；没有档案时退化为自动探测的默认路径。
 * detail 用 Map 承载差异字段（frps 是 bindPort/webServer，frpc 是 serverAddr/proxies）。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ComponentStatusDTO {

    /** frps / frpc */
    private String role;

    /** 当前启用档案 id；未配置档案时为 null */
    private Long profileId;

    /** 当前启用档案名称；未配置档案时为 null */
    private String profileName;

    /** 可执行文件绝对路径 */
    private String exePath;

    private boolean exeExists;

    /** 配置文件绝对路径 */
    private String configFile;

    private boolean configExists;

    private boolean running;

    /** 运行中的进程号，未运行时为 null */
    private Long pid;

    /** 关键配置摘要 */
    private Map<String, Object> detail;

    /** 非阻断性提示（文件缺失、未配置 token 等） */
    private List<String> warnings;
}
