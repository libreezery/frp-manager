package zephyr.app.frp.manager.server.controller;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import zephyr.app.frp.manager.common.dto.AppResponse;
import zephyr.app.frp.manager.server.dto.upload.UploadResultDTO;
import zephyr.app.frp.manager.server.fs.ConfigUploadService;
import zephyr.app.frp.manager.server.fs.ExecutableUploadService;

/**
 * 文件上传（需登录）。浏览器唯一能「把本机文件交给服务端」的通道，
 * 也是服务部署在无桌面会话的 Linux 服务器时唯一可用的方式。
 *
 * POST /api/upload/exe/{role}    — 上传 frps / frpc 可执行程序，成功后自动写入程序路径设置
 * POST /api/upload/config/{role} — 上传配置文件，返回落盘路径（前端回填到档案表单）
 *
 * 安全说明：与 /api/fs/pick 一样，按「单机自用」设计；文件内容只读头部做格式识别，绝不执行。
 * 若将来把服务暴露到公网，必须同时限制这两个接口，或加更细的权限控制。
 *
 * @author BREEZE
 */
@RestController
@RequestMapping("/api/upload")
public class UploadController {

    private final ExecutableUploadService executableUploadService;
    private final ConfigUploadService configUploadService;

    public UploadController(ExecutableUploadService executableUploadService,
                            ConfigUploadService configUploadService) {
        this.executableUploadService = executableUploadService;
        this.configUploadService = configUploadService;
    }

    /**
     * 上传可执行程序。
     * @param role frps / frpc
     * @param file multipart 表单字段名固定为 file
     */
    @PostMapping(value = "/exe/{role}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AppResponse<UploadResultDTO> uploadExecutable(@PathVariable String role,
                                                         @RequestParam("file") MultipartFile file) {
        final UploadResultDTO result = executableUploadService.upload(role, file);
        final String message = result.getWarning() == null || result.getWarning().isEmpty()
                ? "程序已上传并自动登记"
                : "程序已上传，但需要注意：" + result.getWarning();
        return AppResponse.success(message, result);
    }

    /**
     * 上传配置文件。
     * @param role frps / frpc
     * @param file multipart 表单字段名固定为 file
     */
    @PostMapping(value = "/config/{role}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AppResponse<UploadResultDTO> uploadConfig(@PathVariable String role,
                                                     @RequestParam("file") MultipartFile file) {
        final UploadResultDTO result = configUploadService.upload(role, file);
        final String message = result.getWarning() == null || result.getWarning().isEmpty()
                ? "配置文件已上传"
                : "配置文件已上传，但需要注意：" + result.getWarning();
        return AppResponse.success(message, result);
    }
}
