package zephyr.app.frp.manager.server.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.proxy.ProxyOverviewDTO;
import zephyr.app.frp.manager.server.service.ProxyOverviewService;

/**
 * 代理总览接口（需登录）。
 * GET /api/proxies/overview —— 所有 frpc 配置里的 proxies，按配置分组（只读聚合）。
 *
 * 说明：这里只读不写。代理的真正修改走「客户端管理 → 配置档案 → 表单配置」，
 * 那条路会做语义校验并落 JSON，避免出现跑不起来的配置。
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/proxies")
public class ProxyOverviewController {

    private final ProxyOverviewService proxyOverviewService;

    public ProxyOverviewController(ProxyOverviewService proxyOverviewService) {
        this.proxyOverviewService = proxyOverviewService;
    }

    /** 代理总览 */
    @GetMapping("/overview")
    public AppResponse<ProxyOverviewDTO> overview() {
        return AppResponse.success(proxyOverviewService.overview());
    }
}
