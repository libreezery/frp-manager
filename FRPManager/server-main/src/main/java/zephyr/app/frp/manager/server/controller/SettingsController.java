package zephyr.app.frp.manager.server.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.setting.SettingsDTO;
import zephyr.app.frp.manager.server.dto.setting.SettingsUpdateRequest;
import zephyr.app.frp.manager.server.dto.setting.StorageRootDTO;
import zephyr.app.frp.manager.server.dto.setting.StorageRootRequest;
import zephyr.app.frp.manager.server.service.SettingService;
import zephyr.app.frp.manager.server.service.StorageRootService;

/**
 * 系统设置接口（需登录）。
 * GET  /api/settings                —— 读取设置（程序路径、存在性、数据根目录、存储目录）
 * PUT  /api/settings                —— 保存程序路径
 * POST /api/settings/root/preview   —— 预览切数据根目录会搬哪些文件（不动磁盘）
 * POST /api/settings/root/apply     —— 执行切换（复制数据 + 写引导文件，重启生效）
 * POST /api/settings/root/confirm   —— 确认“就用默认目录”（首次引导选跳过默认时用）
 *
 * 说明：程序路径是全局设置，不与「配置档案」绑定；
 * 档案只负责配置文件（本地文件或表单生成的 TOML）。
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final SettingService settingService;
    private final StorageRootService storageRootService;

    public SettingsController(SettingService settingService, StorageRootService storageRootService) {
        this.settingService = settingService;
        this.storageRootService = storageRootService;
    }

    /** 读取设置 */
    @GetMapping
    public AppResponse<SettingsDTO> get() {
        return AppResponse.success(settingService.get());
    }

    /** 保存设置 */
    @PutMapping
    public AppResponse<SettingsDTO> update(@RequestBody SettingsUpdateRequest request) {
        return AppResponse.success("设置已保存", settingService.save(request));
    }

    /** 预览切换数据根目录：只算清单不改磁盘，让用户先看清会搬什么 */
    @PostMapping("/root/preview")
    public AppResponse<StorageRootDTO> previewRoot(@RequestBody StorageRootRequest request) {
        return AppResponse.success(storageRootService.preview(request == null ? null : request.getRootDir()));
    }

    /** 执行切换数据根目录：复制数据 + 写引导文件，重启服务后生效 */
    @PostMapping("/root/apply")
    public AppResponse<StorageRootDTO> applyRoot(@RequestBody StorageRootRequest request) {
        final StorageRootDTO result = storageRootService.apply(request == null ? null : request.getRootDir());
        return AppResponse.success(result.getMessage(), result);
    }

    /** 确认“就用默认目录”（不切目录、不重启，仅记录已引导过） */
    @PostMapping("/root/confirm")
    public AppResponse<SettingsDTO> confirmRoot() {
        return AppResponse.success("已使用默认存储位置", settingService.confirmRoot());
    }
}
