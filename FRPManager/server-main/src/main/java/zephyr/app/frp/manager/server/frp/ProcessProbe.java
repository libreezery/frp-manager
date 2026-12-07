package zephyr.app.frp.manager.server.frp;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.common.util.PlatformSupport;

/**
 * 进程探测：用 JDK 自带 ProcessHandle 枚举本机进程，判断 frps / frpc 是否在运行。
 * 只读探测，不启动也不结束任何进程；取不到命令行（权限不足）时视为未运行。
 *
 * 跨平台细节（Windows / Linux / macOS 都适用）：
 * 1) 可执行文件名后缀由 PlatformSupport 提供（Windows 带 .exe，其它平台不带），
 *    同时兼容两种写法，避免用户把带 .exe 的文件放到 Linux 上时探测不到；
 * 2) 路径比较只有 Windows 忽略大小写，Linux 必须精确比较（/opt/FRPS 与 /opt/frps 是两个文件）。
 *
 * @author BREEZE
 */
@Component
public class ProcessProbe {

    /**
     * 查找指定可执行文件对应的存活进程号。
     * @param exeBaseName 不含扩展名的可执行文件名，如 frps / frpc
     * @return 进程号；未运行返回 null
     */
    public Long findPid(String exeBaseName) {
        return findPid(null, exeBaseName);
    }

    /**
     * 按「完整路径优先、文件名兜底」查找进程。
     * 优先用完整路径：多个同目录/不同目录的 frpc 同时运行时不会认错进程；
     * 路径缺失或取不到命令行时退化为文件名匹配。
     *
     * @param exePath     期望的可执行文件路径（可为空）
     * @param exeBaseName 不含扩展名的可执行文件名
     */
    public Long findPid(String exePath, String exeBaseName) {
        final String expectedPath = normalizePath(exePath);
        final String expected = exeBaseName.toLowerCase();
        final String expectedExe = expected + ".exe";
        final String expectedNative = expected + PlatformSupport.exeSuffix();
        return ProcessHandle.allProcesses()
                .filter(handle -> matches(handle, expectedPath, expected, expectedExe, expectedNative))
                .map(ProcessHandle::pid)
                .findFirst()
                .orElse(null);
    }

    /** 单个进程是否命中：给了完整路径就比路径，否则比文件名（平台后缀 + .exe 都算命中） */
    private boolean matches(ProcessHandle handle, String expectedPath, String expected,
                            String expectedExe, String expectedNative) {
        final Optional<String> command = handle.info().command();
        if (!command.isPresent()) {
            return false;
        }
        try {
            final Path path = Paths.get(command.get()).toAbsolutePath().normalize();
            if (expectedPath != null) {
                return comparable(path.toString()).equals(expectedPath);
            }
            final Path fileName = path.getFileName();
            if (fileName == null) {
                return false;
            }
            final String name = comparable(fileName.toString());
            return name.equals(expected) || name.equals(expectedExe) || name.equals(expectedNative);
        } catch (RuntimeException ex) {
            // 非法路径（如某些系统进程的怪异命令行）直接跳过
            return false;
        }
    }

    /** 目标路径规范化：空/null 返回 null；Windows 统一小写比较，Linux/macOS 保持原样 */
    private String normalizePath(String exePath) {
        if (exePath == null || exePath.trim().isEmpty()) {
            return null;
        }
        return comparable(Paths.get(exePath.trim()).toAbsolutePath().normalize().toString());
    }

    /** 路径比较用的形态：Windows 不区分大小写，其它平台区分 */
    private String comparable(String value) {
        return PlatformSupport.isCaseInsensitivePath() ? value.toLowerCase() : value;
    }
}
