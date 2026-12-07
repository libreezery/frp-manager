package zephyr.app.frp.manager.server.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.server.dto.runtime.CandidateDTO;
import zephyr.app.frp.manager.server.dto.runtime.ProcessDTO;
import zephyr.app.frp.manager.server.dto.runtime.RuntimeOverviewDTO;
import zephyr.app.frp.manager.server.dto.runtime.RuntimeRequest;
import zephyr.app.frp.manager.server.dto.runtime.StartResultDTO;
import zephyr.app.frp.manager.server.runtime.FrpProcessManager;

/**
 * 运行管理接口（需登录）——概览页「运行」按钮背后的能力。
 *
 * GET  /api/runtime/list            —— 运行中 + 最近结束的实例（多进程多配置）
 * GET  /api/runtime/candidates      —— 某角色下可启动的档案清单（含不可启动原因）
 * POST /api/runtime/start           —— 启动一个档案（{profileId}）；「启动后立即退出」返回 started=false + 日志
 * POST /api/runtime/stop            —— 停止一个实例（{instanceId, force}）
 * POST /api/runtime/stop-all        —— 一键停止全部
 * GET  /api/runtime/log/{instanceId}—— 日志尾部（排障用）
 *
 * 安全提示：启动/停止进程是有副作用的操作，只在本机自用前提下安全；
 * 接口全部走登录拦截，不做免登录白名单。
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/runtime")
public class RuntimeController {

    private final FrpProcessManager processManager;

    public RuntimeController(FrpProcessManager processManager) {
        this.processManager = processManager;
    }

    /** 运行总览：运行中的实例 + 最近结束的实例 */
    @GetMapping("/list")
    public AppResponse<RuntimeOverviewDTO> list() {
        return AppResponse.success(processManager.overview());
    }

    /** 可启动档案候选：role 为空时返回两个角色 */
    @GetMapping("/candidates")
    public AppResponse<List<CandidateDTO>> candidates(@RequestParam(required = false) String role) {
        return AppResponse.success(processManager.candidates(role));
    }

    /**
     * 启动一个档案。
     * 参数类错误（未配程序/配置不存在/已在运行/端口冲突）→ 4xx；
     * 启动后立即退出 → 200 + started=false（带实例 id 与日志，前端用日志框展示）。
     */
    @PostMapping("/start")
    public AppResponse<StartResultDTO> start(@RequestBody RuntimeRequest request) {
        final Long profileId = request == null ? null : request.getProfileId();
        if (profileId == null) {
            throw BizException.badRequest("请选择要启动的配置档案");
        }
        final StartResultDTO result = processManager.start(profileId);
        return AppResponse.success(result.getMessage(), result);
    }

    /** 停止一个实例 */
    @PostMapping("/stop")
    public AppResponse<ProcessDTO> stop(@RequestBody RuntimeRequest request) {
        final Long instanceId = request == null ? null : request.getInstanceId();
        if (instanceId == null) {
            throw BizException.badRequest("缺少运行实例 id（页面数据可能已过期，请刷新概览后重试）");
        }
        final ProcessDTO result = processManager.stop(instanceId, request.isForce());
        return AppResponse.success("已停止：" + result.getProfileName(), result);
    }

    /** 一键停止全部运行中的实例 */
    @PostMapping("/stop-all")
    public AppResponse<Map<String, Object>> stopAll() {
        final int count = processManager.stopAll();
        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("stopped", count);
        return AppResponse.success(count == 0 ? "当前没有运行中的进程" : "已停止 " + count + " 个进程", data);
    }

    /** 日志尾部（默认 200 行，最多 1000 行） */
    @GetMapping("/log/{instanceId}")
    public AppResponse<Map<String, Object>> log(@PathVariable long instanceId,
                                                @RequestParam(required = false) Integer lines) {
        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("tail", processManager.logTail(instanceId, lines == null ? 200 : lines));
        return AppResponse.success(data);
    }
}
