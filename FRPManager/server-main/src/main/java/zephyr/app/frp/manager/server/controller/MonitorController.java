package zephyr.app.frp.manager.server.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.monitor.MonitorOverviewDTO;
import zephyr.app.frp.manager.server.dto.monitor.TrafficTrendDTO;
import zephyr.app.frp.manager.server.service.MonitorService;

/**
 * 运行监控接口（需登录，只读）。
 *
 * GET /api/monitor/overview                frps 面板概况 + 代理运行状态 + 统计
 * GET /api/monitor/traffic?name=xxx        单个代理的按天流量
 *
 * 说明：数据来自 frps 内置面板（webServer 段），管理台不另存副本；
 * 目标可以是本机运行中的 frps 实例（profileId），也可以是已配置的远程端（remoteId）。
 * 面板没开或 frps 没跑时返回 available=false 与原因，不抛 500。
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/monitor")
public class MonitorController {

    private final MonitorService monitorService;

    public MonitorController(MonitorService monitorService) {
        this.monitorService = monitorService;
    }

    /** 监控总览；profileId 指定本机运行实例，remoteId 指定已配置的远程端 */
    @GetMapping("/overview")
    public AppResponse<MonitorOverviewDTO> overview(
            @RequestParam(required = false) Long profileId,
            @RequestParam(required = false) Long remoteId) {
        return AppResponse.success(monitorService.overview(profileId, remoteId));
    }

    /** 单个代理的日流量趋势（远程端要带上 remoteId，否则会去问本机实例） */
    @GetMapping("/traffic")
    public AppResponse<TrafficTrendDTO> traffic(
            @RequestParam String name,
            @RequestParam(required = false) Long profileId,
            @RequestParam(required = false) Long remoteId) {
        return AppResponse.success(monitorService.traffic(name, profileId, remoteId));
    }
}
