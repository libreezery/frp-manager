package zephyr.app.frp.manager.server.controller;

import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.monitor.RemotePanelDTO;
import zephyr.app.frp.manager.server.dto.monitor.RemotePanelProbeDTO;
import zephyr.app.frp.manager.server.dto.monitor.RemotePanelSaveRequest;
import zephyr.app.frp.manager.server.service.RemotePanelService;

/**
 * 远程 frps 面板接口（需登录）。
 *
 * GET    /api/monitor/remotes        列表（不含密码）
 * POST   /api/monitor/remotes        新增
 * PUT    /api/monitor/remotes/{id}   编辑（密码留空 = 不修改）
 * DELETE /api/monitor/remotes/{id}   删除
 * POST   /api/monitor/remotes/test   测试连接（读面板 serverinfo，失败回原因不报 500）
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/monitor/remotes")
public class RemotePanelController {

    private final RemotePanelService remotePanelService;

    public RemotePanelController(RemotePanelService remotePanelService) {
        this.remotePanelService = remotePanelService;
    }

    /** 全部远程端 */
    @GetMapping
    public AppResponse<List<RemotePanelDTO>> list() {
        return AppResponse.success(remotePanelService.list());
    }

    /** 新增远程端 */
    @PostMapping
    public AppResponse<RemotePanelDTO> create(@RequestBody RemotePanelSaveRequest request) {
        return AppResponse.success(remotePanelService.create(request));
    }

    /** 编辑远程端 */
    @PutMapping("/{id}")
    public AppResponse<RemotePanelDTO> update(
            @PathVariable long id, @RequestBody RemotePanelSaveRequest request) {
        return AppResponse.success(remotePanelService.update(id, request));
    }

    /** 删除远程端 */
    @DeleteMapping("/{id}")
    public AppResponse<Void> delete(@PathVariable long id) {
        remotePanelService.delete(id);
        return AppResponse.success("远程端已删除", null);
    }

    /** 测试连接：用请求里的值（密码留空则用已保存的密码）打一次面板 */
    @PostMapping("/test")
    public AppResponse<RemotePanelProbeDTO> test(@RequestBody RemotePanelSaveRequest request) {
        return AppResponse.success(remotePanelService.test(request));
    }
}
