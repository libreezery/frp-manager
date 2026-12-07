package zephyr.app.frp.manager.server.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.fs.FilePickRequest;
import zephyr.app.frp.manager.server.fs.FilePickerService;

/**
 * 本机文件能力（需登录）。
 * POST /api/fs/pick —— 在后端所在机器弹出系统对话框，返回选中的绝对路径。
 *   kind=exe|config|any 选文件，kind=dir 选目录（首次引导选数据根目录用）。
 *
 * 说明：浏览器无法把本机绝对路径交给网页，所以「点一下选文件/目录」必须由后端弹窗。
 * 该接口只在「本机自用」的前提下安全；若将来把服务暴露到公网，需一并关闭。
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/fs")
public class FsController {

    private final FilePickerService filePickerService;

    public FsController(FilePickerService filePickerService) {
        this.filePickerService = filePickerService;
    }

    /** 弹出对话框：kind=dir 选目录，其余选文件；用户取消返回 path=null，前端保持原值 */
    @PostMapping("/pick")
    public AppResponse<Map<String, Object>> pick(@RequestBody(required = false) FilePickRequest request) {
        final String kind = request == null || request.getKind() == null ? "any" : request.getKind();
        final String initialDir = request == null ? null : request.getInitialDir();
        final String path = "dir".equals(kind)
                ? filePickerService.pickDirectory(initialDir)
                : filePickerService.pickFile(kind, initialDir);

        final Map<String, Object> data = new LinkedHashMap<>();
        data.put("path", path);
        data.put("canceled", path == null);
        return AppResponse.success(path == null ? "已取消选择" : "已选择文件", data);
    }
}
