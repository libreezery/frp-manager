package zephyr.app.frp.manager.server.fs;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import org.springframework.web.multipart.MultipartFile;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.PlatformSupport;

/**
 * 上传落盘的公共小工具：临时文件 + 原子改名 + 执行位，以及文件名清洗与大小格式化。
 *
 * 为什么抽出来：程序上传与配置上传都要走「先写临时文件、校验通过再原子改名」，
 * 这样半途失败不会留下一个看起来存在但内容不全的文件（尤其是可执行文件，半截文件报错很难看懂）。
 *
 * @author BREEZE
 */
final class UploadFiles {

    /** 文件名允许的最大长度（避免超长文件名在部分文件系统上失败） */
    private static final int MAX_NAME_LENGTH = 80;

    private UploadFiles() {
    }

    /** 字节数 → 可读文本（KB/MB/GB，保留一位小数），实现见 ByteSizeUtils */
    static String sizeText(long bytes) {
        return zephyr.app.frp.manager.common.util.ByteSizeUtils.format(bytes);
    }

    /**
     * 读取文件头的若干字节用于格式识别（不把整个文件读进内存）。
     * @param file 上传文件
     * @param maxBytes 最多读取字节数
     */
    static byte[] readHead(MultipartFile file, int maxBytes) throws IOException {
        final byte[] buffer = new byte[maxBytes];
        int total = 0;
        try (InputStream in = file.getInputStream()) {
            int read;
            while (total < maxBytes && (read = in.read(buffer, total, maxBytes - total)) > 0) {
                total += read;
            }
        }
        if (total == maxBytes) {
            return buffer;
        }
        final byte[] head = new byte[total];
        System.arraycopy(buffer, 0, head, 0, total);
        return head;
    }

    /**
     * 清洗用户提供的原始文件名：只取文件名部分（去掉任何目录），过滤掉不安全字符。
     * 目的：杜绝 "../../etc/passwd" 之类靠文件名穿越目录；清洗后为空则返回 fallback。
     */
    static String sanitizeFileName(String original, String fallback) {
        String name = original == null ? "" : original.trim();
        final int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\p{Cntrl}\"*?<>|:\\\\/]", "").trim();
        if (name.startsWith(".") && name.length() > 1) {
            name = name.substring(1);
        }
        if (name.isEmpty()) {
            return fallback;
        }
        if (name.length() > MAX_NAME_LENGTH) {
            final int dot = name.lastIndexOf('.');
            final String extension = dot > 0 && name.length() - dot <= 10 ? name.substring(dot) : "";
            name = name.substring(0, MAX_NAME_LENGTH - extension.length()) + extension;
        }
        return name;
    }

    /**
     * 在同一目录下取一个不冲突的文件名：name / name-1 / name-2 …
     * @param dir 目标目录
     * @param baseName 主体名（无扩展名）
     * @param suffix 扩展名（可空，含点）
     */
    static Path uniqueTarget(Path dir, String baseName, String suffix) {
        Path candidate = dir.resolve(baseName + suffix);
        int index = 1;
        while (Files.exists(candidate)) {
            candidate = dir.resolve(baseName + "-" + index + suffix);
            index++;
        }
        return candidate;
    }

    /**
     * 把上传内容写到目标路径：先写同目录临时文件 → 补执行位 → 原子改名。
     * 同目录是必须的：跨盘/跨文件系统的 ATOMIC_MOVE 会退化甚至失败。
     *
     * @param file 上传文件
     * @param target 最终路径（父目录会被自动创建）
     * @param executable 是否补执行位（Linux/macOS 上才有效；Windows 自动跳过）
     */
    static void writeAtomically(MultipartFile file, Path target, boolean executable) {
        final Path dir = target.getParent();
        Path temp = null;
        try {
            Files.createDirectories(dir);
            temp = Files.createTempFile(dir, ".upload-", ".tmp");
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            if (executable) {
                grantExecute(temp);
            }
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ex) {
                // 个别文件系统不支持原子移动，退化为普通移动（目标已存在时替换）
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            temp = null;
        } catch (IOException ex) {
            throw BizException.badRequest("文件写入失败：" + ex.getMessage());
        } finally {
            deleteQuietly(temp);
        }
    }

    /** 补执行位 0755（Windows 上无 POSIX 视图，直接跳过） */
    static void grantExecute(Path path) {
        if (!PlatformSupport.isUnixLike()) {
            return;
        }
        try {
            Files.setPosixFilePermissions(path,
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                            PosixFilePermission.OWNER_EXECUTE,
                            PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_EXECUTE,
                            PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_EXECUTE));
        } catch (UnsupportedOperationException | IOException ex) {
            // 非 POSIX 文件系统（如 Windows 上的挂载盘）不阻断上传，只记录
            org.slf4j.LoggerFactory.getLogger(UploadFiles.class)
                    .warn("无法设置执行权限: {}", path, ex);
        }
    }

    /** 删除文件，失败不抛出（用于清理临时文件与旧版本程序） */
    static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            org.slf4j.LoggerFactory.getLogger(UploadFiles.class)
                    .warn("删除文件失败（可能正被占用）: {}", path, ex);
        }
    }
}
