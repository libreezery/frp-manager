package zephyr.app.frp.manager.server.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;

/**
 * 连通性自检：确认服务已启动、统一响应体工作正常。
 * 与业务无关，用于部署后快速验证（GET /main/test）。
 *
 * @author BREEZE
 * @date 2026-12-07 14:24
 */
@RestController
@RequestMapping("/main")
public class MainView {

    /** 健康检查：返回固定成功体 */
    @GetMapping("/test")
    public AppResponse<Object> test() {
        return AppResponse.success("请求成功", null);
    }
}
