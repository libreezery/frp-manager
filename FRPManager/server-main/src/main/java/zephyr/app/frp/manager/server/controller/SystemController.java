package zephyr.app.frp.manager.server.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.system.SystemInfoDTO;
import zephyr.app.frp.manager.server.service.SystemInfoService;

/**
 * 系统信息接口（需登录）。
 *
 * GET /api/system/info —— 当前后端版本（名称 + 版本号）、启动时间、已运行时长、运行环境。
 *
 * 与启动时写入的 {@code <数据根目录>/runtime-info.json} 同源同结构：
 * 界面用的是实时值（已运行时长会增长），文件是本次启动的存档。
 *
 * 说明：如果以后要在登录页显示版本号，需要把本接口加进 WebConfig 的放行名单
 * （现在它在 /api/** 下，未登录访问返回 401）。
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final SystemInfoService systemInfoService;

    public SystemController(SystemInfoService systemInfoService) {
        this.systemInfoService = systemInfoService;
    }

    /** 当前后端的版本与运行信息 */
    @GetMapping("/info")
    public AppResponse<SystemInfoDTO> info() {
        return AppResponse.success(systemInfoService.info());
    }
}
