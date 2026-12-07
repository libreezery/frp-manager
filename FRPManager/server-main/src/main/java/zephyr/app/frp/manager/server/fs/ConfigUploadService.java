package zephyr.app.frp.manager.server.fs;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.WorkspacePaths;
import zephyr.app.frp.manager.server.dto.upload.UploadResultDTO;
import zephyr.app.frp.manager.server.frp.ProfileInspector;

/**
 * 配置文件上传：把用户电脑上的 frps.toml / frpc.toml 直接传到服务端，返回绝对路径。
 *
 * 用途：配置档案的「本地文件」来源原来只能填路径或让后端弹对话框选，
 * 远程场景（服务在 Linux 服务器上）没法用；上传后路径直接回填到档案表单，
 * 保存时再走原有的「存在性 + 摘要 + 提示」检查，语义不变。
 *
 * 落盘约定：数据根目录下 `configs/uploaded/<role>/<原始文件名>`，
 * 同名不覆盖、自动加 -1/-2，避免悄悄改掉一个正在生效的配置。
 *
 * @author BREEZE
 */
@Service
public class ConfigUploadService {

    private static final Logger log = LoggerFactory.getLogger(ConfigUploadService.class);

    /** 配置文件大小上限（MB）：TOML/YAML 配置通常几 KB，5 MB 足够 */
    private static final long MAX_SIZE_MB = 5L;

    private final Path uploadRoot;

    public ConfigUploadService(WorkspacePaths workspacePaths) {
        this.uploadRoot = workspacePaths.configUploadDir();
    }

    /**
     * 上传配置文件。
     * 步骤：1) 角色校验 → 2) 空文件/大小校验 → 3) 文件名清洗 → 4) 文本与格式初判
     * → 5) 原子落盘（同名不覆盖）→ 6) 返回路径与提示。
     *
     * @param role frps / frpc
     * @param file 上传文件
     */
    public UploadResultDTO upload(String role, MultipartFile file) {
        // 1) 角色校验
        final String normalizedRole = normalizeRole(role);

        // 2) 空文件与大小上限
        if (file == null || file.isEmpty()) {
            throw BizException.badRequest("请选择要上传的配置文件");
        }
        if (file.getSize() > MAX_SIZE_MB * 1024L * 1024L) {
            throw BizException.badRequest("配置文件不应超过 " + MAX_SIZE_MB + " MB，请确认上传的是配置文件");
        }

        // 3) 文件名清洗：去目录、去危险字符，保证只会落在这个角色的目录内
        final String fallback = normalizedRole + ".toml";
        final String fileName = UploadFiles.sanitizeFileName(file.getOriginalFilename(), fallback);

        // 4) 文本与扩展名初判（只给提示，不阻断：frp 也支持其它格式的配置文件）
        final String warning = buildWarning(file, fileName);

        // 5) 落盘：同名不覆盖，自动加序号
        final Path roleDir = uploadRoot.resolve(normalizedRole);
        final int dot = fileName.lastIndexOf('.');
        final String baseName = dot > 0 ? fileName.substring(0, dot) : fileName;
        final String suffix = dot > 0 ? fileName.substring(dot) : "";
        final Path target = UploadFiles.uniqueTarget(roleDir, baseName, suffix);
        UploadFiles.writeAtomically(file, target, false);
        log.info("{} 配置文件已上传: {} ({})", normalizedRole, target, UploadFiles.sizeText(file.getSize()));

        // 6) 返回结果
        return UploadResultDTO.builder()
                .kind("config")
                .role(normalizedRole)
                .path(target.toString())
                .fileName(target.getFileName().toString())
                .sizeBytes(file.getSize())
                .sizeText(UploadFiles.sizeText(file.getSize()))
                .formatLabel(formatLabel(suffix))
                .platformMatch(null)
                .warning(warning)
                .build();
    }

    /** 角色归一化 */
    private String normalizeRole(String role) {
        final String value = role == null ? "" : role.trim().toLowerCase();
        if (!ProfileInspector.ROLE_FRPS.equals(value) && !ProfileInspector.ROLE_FRPC.equals(value)) {
            throw BizException.badRequest("角色只能是 frps 或 frpc");
        }
        return value;
    }

    /** 扩展名 → 展示用格式名 */
    private String formatLabel(String suffix) {
        final String extension = suffix.toLowerCase(Locale.ROOT);
        switch (extension) {
            case ".toml":
                return "TOML 配置";
            case ".yaml":
            case ".yml":
                return "YAML 配置";
            case ".json":
                return "JSON 配置";
            case ".ini":
            case ".conf":
                return "INI/文本配置";
            default:
                return extension.isEmpty() ? "无扩展名文本" : extension + " 文件";
        }
    }

    /** 初判提示：非文本、非常见配置扩展名都给一句提醒，但不阻断保存 */
    private String buildWarning(MultipartFile file, String fileName) {
        try {
            final BinaryInspector.Detected detected =
                    BinaryInspector.detect(UploadFiles.readHead(file, BinaryInspector.HEAD_BYTES));
            if (detected.getFormat() == BinaryInspector.Format.ELF
                    || detected.getFormat() == BinaryInspector.Format.PE
                    || detected.getFormat() == BinaryInspector.Format.MACHO
                    || detected.getFormat() == BinaryInspector.Format.ARCHIVE) {
                return "上传的是二进制/压缩文件，不是配置文件，请确认是否选错文件";
            }
            if (detected.getFormat() == BinaryInspector.Format.UNKNOWN) {
                return "无法识别文件内容，请确认这是一份 frp 配置文件";
            }
        } catch (IOException ex) {
            log.warn("读取配置文件头失败: {}", fileName, ex);
        }
        final String lower = fileName.toLowerCase(Locale.ROOT);
        if (!(lower.endsWith(".toml") || lower.endsWith(".yaml") || lower.endsWith(".yml")
                || lower.endsWith(".json") || lower.endsWith(".ini") || lower.endsWith(".conf"))) {
            return "扩展名不是常见的配置文件格式（toml/yaml/json），请确认能正常使用";
        }
        return "";
    }
}
