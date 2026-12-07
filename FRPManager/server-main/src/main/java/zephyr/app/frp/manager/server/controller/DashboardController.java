package zephyr.app.frp.manager.server.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.dashboard.DashboardOverviewDTO;
import zephyr.app.frp.manager.server.frp.FrpEnvironmentService;

/**
 * 概览接口。
 * GET /api/dashboard/overview —— 返回 FRP 运行目录、frps/frpc 配置摘要与进程状态、统计与系统信息。
 * 需要登录（由 AuthInterceptor 拦截 /api/** 保证）。
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final FrpEnvironmentService frpEnvironmentService;

    public DashboardController(FrpEnvironmentService frpEnvironmentService) {
        this.frpEnvironmentService = frpEnvironmentService;
    }

    /** 概览主页数据 */
    @GetMapping("/overview")
    public AppResponse<DashboardOverviewDTO> overview() {
        return AppResponse.success(frpEnvironmentService.overview());
    }
}
