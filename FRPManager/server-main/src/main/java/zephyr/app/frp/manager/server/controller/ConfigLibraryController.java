package zephyr.app.frp.manager.server.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.config.ConfigLibraryItem;
import zephyr.app.frp.manager.server.dto.config.ConfigLibrarySaveRequest;
import zephyr.app.frp.manager.server.service.ConfigLibraryService;

/**
 * 配置库接口（需登录）：把表单生成的 JSON 配置存成文件，便于复用与快速切换。
 * GET    /api/config-library?role=      列出条目
 * GET    /api/config-library/{fileName} 读取条目内容（fileName 需 URL 编码）
 * POST   /api/config-library            保存条目（校验通过才落盘）
 * DELETE /api/config-library/{fileName} 删除条目
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/config-library")
public class ConfigLibraryController {

    private final ConfigLibraryService configLibraryService;

    public ConfigLibraryController(ConfigLibraryService configLibraryService) {
        this.configLibraryService = configLibraryService;
    }

    /** 配置库列表（可按角色过滤） */
    @GetMapping
    public AppResponse<List<ConfigLibraryItem>> list(@RequestParam(required = false) String role) {
        return AppResponse.success(configLibraryService.list(role));
    }

    /** 读取条目内容：返回原始 JSON 文本，前端可直接填入编辑器 */
    @GetMapping("/{fileName}")
    public AppResponse<Map<String, Object>> read(@PathVariable String fileName) {
        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("fileName", fileName);
        data.put("content", configLibraryService.read(fileName));
        return AppResponse.success(data);
    }

    /** 保存条目 */
    @PostMapping
    public AppResponse<ConfigLibraryItem> save(@RequestBody ConfigLibrarySaveRequest request) {
        return AppResponse.success("配置已保存到配置库", configLibraryService.save(request));
    }

    /** 删除条目 */
    @DeleteMapping("/{fileName}")
    public AppResponse<Void> delete(@PathVariable String fileName) {
        configLibraryService.delete(fileName);
        return AppResponse.success("配置已删除", null);
    }
}
