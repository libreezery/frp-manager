package zephyr.app.frp.manager.server.dto.dashboard;

import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zephyr.app.frp.manager.server.dto.runtime.RuntimeOverviewDTO;

/**
 * 概览主页数据（GET /api/dashboard/overview）：
 * frpDir 运行目录 + frps/frpc 组件状态 + 统计数字 + 系统信息。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DashboardOverviewDTO {

    /** FRP 运行目录绝对路径（frp_exe） */
    private String frpDir;

    private ComponentStatusDTO frps;

    private ComponentStatusDTO frpc;

    /** 统计：serverCount / clientCount / proxyCount / runningCount */
    private Map<String, Object> stats;

    /** 运行实例（运行中 + 最近结束），概览页「运行中进程」面板直接用 */
    private RuntimeOverviewDTO runtime;

    /** 系统信息：os / javaVersion / appVersion / serverTime */
    private Map<String, Object> system;
}
