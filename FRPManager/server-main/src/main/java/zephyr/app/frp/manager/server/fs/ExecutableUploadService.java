package zephyr.app.frp.manager.server.fs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.PlatformSupport;
import zephyr.app.frp.manager.common.util.WorkspacePaths;
import zephyr.app.frp.manager.server.dto.upload.UploadResultDTO;
import zephyr.app.frp.manager.server.frp.ProfileInspector;
import zephyr.app.frp.manager.server.service.SettingService;

/**
 * 可执行程序上传：让用户把 frps / frpc 直接通过网页传上来，不必先把文件拷到服务器再用系统对话框选。
 *
 * 为什么需要这个功能（相比「本机弹窗选择路径」）：
 * 1) 服务部署在 Linux 服务器 / 无桌面会话时根本弹不出对话框；
 * 2) 远程管理时用户手上只有自己电脑上的 frp 发行包，要先 scp 才能用；
 * 3) Linux 下可执行文件没有 .exe 后缀，光填路径很容易填错。
 *
 * 落盘约定：
 * - 目录 `&lt;数据根目录&gt;/bin/&lt;role&gt;/`（由 {@link WorkspacePaths} 决定）；
 * - 文件名 `frps-20261207-153012`（Windows 上传的带 .exe）——带时间戳是为了「重传不覆盖正在跑的程序」；
 *   同一角色保留最近 {@value #KEEP_COPIES} 份，更旧的自动清理；
 * - 落盘后**自动写入系统设置的程序路径**，用户不需要再填一遍。
 *
 * 安全：文件名一律由服务端生成，用户提供的原始名只用来判断是不是 .exe；
 * 内容只读头部做格式识别，不执行、不解压。
 *
 * @author BREEZE
 */
@Service
public class ExecutableUploadService {

    private static final Logger log = LoggerFactory.getLogger(ExecutableUploadService.class);

    /** 每个角色保留的历史版本份数（含最新一份） */
    private static final int KEEP_COPIES = 3;

    /** 文件名时间戳格式 */
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final SettingService settingService;
    private final Path binRoot;
    private final long maxSizeBytes;

    public ExecutableUploadService(
            SettingService settingService,
            WorkspacePaths workspacePaths,
            @Value("${" + UploadSettings.KEY_MAX_SIZE_MB + ":" + UploadSettings.DEFAULT_MAX_SIZE_MB + "}") long maxSizeMb) {
        this.settingService = settingService;
        this.binRoot = workspacePaths.binDir();
        this.maxSizeBytes = Math.max(1, maxSizeMb) * 1024L * 1024L;
    }

    /**
     * 上传某个角色的可执行程序。
     * 步骤：1) 角色校验 → 2) 空文件/大小校验 → 3) 读头识别格式 → 4) 明显不可用的直接拒
     * → 5) 临时文件 + 原子改名落盘 → 6) 清理旧版本 → 7) 写回系统设置。
     *
     * @param role frps / frpc
     * @param file 上传文件
     */
    public UploadResultDTO upload(String role, MultipartFile file) {
        // 1) 角色必须是 frps / frpc，避免在 data/bin 下建出任意目录
        final String normalizedRole = normalizeRole(role);

        // 2) 空文件与大小上限
        if (file == null || file.isEmpty()) {
            throw BizException.badRequest("请选择要上传的程序文件");
        }
        if (file.getSize() > maxSizeBytes) {
            throw BizException.badRequest("文件超过上限 " + UploadFiles.sizeText(maxSizeBytes)
                    + "，frp 单个可执行文件通常在 20 MB 左右，请检查是否传错");
        }

        // 3) 只读头部识别（不解压、不执行）
        final BinaryInspector.Detected detected;
        try {
            detected = BinaryInspector.detect(UploadFiles.readHead(file, BinaryInspector.HEAD_BYTES));
        } catch (IOException ex) {
            throw BizException.badRequest("读取上传文件失败：" + ex.getMessage());
        }

        // 4) 压缩包 / 文本文件不可能直接运行，直接拒绝并说明该怎么做
        if (detected.getFormat() == BinaryInspector.Format.ARCHIVE) {
            throw BizException.badRequest(detected.getHint());
        }
        if (detected.getFormat() == BinaryInspector.Format.TEXT) {
            throw BizException.badRequest(detected.getHint());
        }

        // 5) 落盘：文件名由服务端生成，原始名只用于判断是否要带 .exe
        final Path roleDir = binRoot.resolve(normalizedRole);
        final String suffix = resolveSuffix(file.getOriginalFilename());
        final String baseName = normalizedRole + "-" + LocalDateTime.now().format(STAMP);
        final Path target = UploadFiles.uniqueTarget(roleDir, baseName, suffix);
        UploadFiles.writeAtomically(file, target, true);
        log.info("{} 程序已上传: {} ({})", normalizedRole, target, UploadFiles.sizeText(file.getSize()));

        // 6) 只留最近几份，避免 data 目录越传越大
        trimOldCopies(roleDir, normalizedRole);

        // 7) 自动登记为当前使用的程序路径
        settingService.updateExePath(normalizedRole, target.toString());

        return UploadResultDTO.builder()
                .kind("exe")
                .role(normalizedRole)
                .path(target.toString())
                .fileName(target.getFileName().toString())
                .sizeBytes(file.getSize())
                .sizeText(UploadFiles.sizeText(file.getSize()))
                .formatLabel(detected.getLabel())
                .platformMatch(detected.getPlatformMatch())
                .warning(buildWarning(detected))
                .build();
    }

    /** 角色归一化：非 frps/frpc 直接拒绝 */
    private String normalizeRole(String role) {
        final String value = role == null ? "" : role.trim().toLowerCase();
        if (!ProfileInspector.ROLE_FRPS.equals(value) && !ProfileInspector.ROLE_FRPC.equals(value)) {
            throw BizException.badRequest("角色只能是 frps 或 frpc");
        }
        return value;
    }

    /**
     * 决定落盘文件的后缀：原始名以 .exe 结尾就保留 .exe（Windows 上必须有，
     * Linux 上先传着也便于识别），否则用当前平台的后缀。
     */
    private String resolveSuffix(String originalFilename) {
        final String original = originalFilename == null ? "" : originalFilename.toLowerCase();
        if (original.endsWith(".exe")) {
            return ".exe";
        }
        return PlatformSupport.exeSuffix();
    }

    /** 清理同角色的旧版本，仅保留最近 KEEP_COPIES 份（失败只记日志） */
    private void trimOldCopies(Path roleDir, String role) {
        final List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.list(roleDir)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(role + "-"))
                    .forEach(files::add);
        } catch (IOException ex) {
            log.warn("列出上传目录失败: {}", roleDir, ex);
            return;
        }
        if (files.size() <= KEEP_COPIES) {
            return;
        }
        files.sort(Comparator.comparingLong(this::lastModified));
        for (int i = 0; i < files.size() - KEEP_COPIES; i++) {
            UploadFiles.deleteQuietly(files.get(i));
        }
    }

    /** 文件修改时间（取不到按 0 处理，排到最前优先被清理） */
    private long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    /** 组装需要提醒用户的一句话（平台不匹配、架构不匹配、格式未知） */
    private String buildWarning(BinaryInspector.Detected detected) {
        if (Boolean.FALSE.equals(detected.getPlatformMatch())) {
            return detected.getHint().isEmpty()
                    ? "上传的程序与当前服务器平台不一致，可能无法在本机运行"
                    : detected.getHint();
        }
        if (detected.getFormat() == BinaryInspector.Format.UNKNOWN) {
            return detected.getHint();
        }
        return "";
    }
}
