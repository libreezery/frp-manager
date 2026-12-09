package zephyr.app.frp.manager.server.controller;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.profile.ExternalConfigParseRequest;
import zephyr.app.frp.manager.server.dto.profile.ProfileAutoStartRequest;
import zephyr.app.frp.manager.server.dto.profile.ProfileDTO;
import zephyr.app.frp.manager.server.dto.profile.ProfileSaveRequest;
import zephyr.app.frp.manager.server.dto.profile.ProfileValidateResult;
import zephyr.app.frp.manager.server.service.ProfileService;

/**
 * FRP 配置档案接口（全部需要登录）。
 * 档案只描述「配置文件」；可执行程序路径在系统设置（/api/settings）里配置。
 *
 * GET    /api/profiles?role=frps|frpc  档案列表（role 可省略）
 * GET    /api/profiles/template?role=  表单生成配置的 JSON 模板
 * POST   /api/profiles/config/validate 校验表单生成配置（返回错误 + TOML 预览）
 * GET    /api/profiles/{id}/preview    预览当前生效的配置内容
 * POST   /api/profiles/config/inspect  校验一份本地配置文件路径（只读）
 * POST   /api/profiles/config/parse   把本地配置文件解析成 JSON（供「用表单编辑」接管，只读）
 * POST   /api/profiles                 新增档案
 * PUT    /api/profiles/{id}            编辑档案（角色不可改）
 * PUT    /api/profiles/{id}/auto-start 只切换「自启」开关（卡片上用，不动配置）
 * DELETE /api/profiles/{id}            删除档案
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/profiles")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    /** 档案列表 */
    @GetMapping
    public AppResponse<List<ProfileDTO>> list(@RequestParam(required = false) String role) {
        return AppResponse.success(profileService.list(role));
    }

    /** 表单生成配置的 JSON 模板（新增时预填） */
    @GetMapping("/template")
    public AppResponse<Map<String, Object>> template(@RequestParam String role) {
        return AppResponse.success(profileService.configTemplate(role));
    }

    /** 校验表单生成配置（返回错误列表与渲染好的 TOML 供预览） */
    @PostMapping("/config/validate")
    public AppResponse<Map<String, Object>> validateConfig(@RequestBody ProfileSaveRequest request) {
        return AppResponse.success(
                profileService.validateManagedConfig(request.getRole(), request.getConfig()));
    }

    /** 预览档案当前生效的配置内容（MANAGED 渲染，EXTERNAL 读文件） */
    @GetMapping("/{id}/preview")
    public AppResponse<Map<String, Object>> preview(@PathVariable long id) {
        return AppResponse.success(profileService.preview(id));
    }

    /** 配置文件校验：返回存在性、配置摘要与提示，不落库 */
    @PostMapping("/config/inspect")
    public AppResponse<ProfileValidateResult> inspectConfig(@RequestBody ProfileSaveRequest request) {
        return AppResponse.success(
                profileService.inspectConfig(request.getRole(), request.getConfigPath()));
    }

    /** 把本地配置文件解析成 JSON 结构（「用表单编辑」用；只读，不动原文件） */
    @PostMapping("/config/parse")
    public AppResponse<Map<String, Object>> parseExternalConfig(
            @RequestBody ExternalConfigParseRequest request) {
        return AppResponse.success(
                profileService.parseExternalConfig(request.getRole(), request.getConfigPath()));
    }

    /** 新增档案 */
    @PostMapping
    public AppResponse<ProfileDTO> create(@RequestBody ProfileSaveRequest request) {
        return AppResponse.success("档案已保存", profileService.create(request));
    }

    /** 编辑档案 */
    @PutMapping("/{id}")
    public AppResponse<ProfileDTO> update(@PathVariable long id, @RequestBody ProfileSaveRequest request) {
        return AppResponse.success("档案已更新", profileService.update(id, request));
    }

    /** 只切换「自启」开关：管理台启动时自动拉起 + 后台心跳守护 */
    @PutMapping("/{id}/auto-start")
    public AppResponse<ProfileDTO> setAutoStart(@PathVariable long id,
                                                @RequestBody(required = false) ProfileAutoStartRequest request) {
        final boolean enabled = request != null && Boolean.TRUE.equals(request.getEnabled());
        return AppResponse.success(enabled ? "已开启自启" : "已关闭自启",
                profileService.setAutoStart(id, enabled));
    }

    /** 删除档案 */
    @DeleteMapping("/{id}")
    public AppResponse<Void> delete(@PathVariable long id) {
        profileService.delete(id);
        return AppResponse.success("档案已删除", null);
    }
}
