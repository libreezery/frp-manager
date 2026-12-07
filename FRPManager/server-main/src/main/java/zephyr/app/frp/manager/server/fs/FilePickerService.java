package zephyr.app.frp.manager.server.fs;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import zephyr.app.frp.manager.common.util.PlatformSupport;

/**
 * 原生文件选择：在**后端所在机器**上弹出系统文件对话框，返回用户选中的绝对路径。
 *
 * 为什么必须由后端弹窗：浏览器安全模型不会把本机绝对路径交给网页
 * （<input type="file"> 只能拿到 "C:\fakepath\xxx"），因此点了等于没点。
 * 本项目是「单机自用管理台」，前端与后端跑在同一台机器，由后端调起系统对话框最直接。
 *
 * 实现方式（零依赖，按平台选命令，平台判断统一走 PlatformSupport）：
 * - Windows：PowerShell + System.Windows.Forms.OpenFileDialog（-STA 必须有），exe 按 *.exe 过滤
 * - macOS：osascript 的 choose file
 * - Linux：优先 zenity，其次 kdialog；**Linux 的可执行文件没有扩展名，所以不做过滤**
 * 都不支持或用户取消时返回 null，前端提示「请手动粘贴路径 / 直接上传文件」。
 *
 * @author BREEZE
 */
@Service
public class FilePickerService {

    private static final Logger log = LoggerFactory.getLogger(FilePickerService.class);

    /** 对话框最长等待时间：用户可能开着不选，超时就放弃并返回取消 */
    private static final long TIMEOUT_SECONDS = 300;

    /**
     * 弹出**目录**选择框（首次进入选数据根目录用；普通的 pickFile 只能选文件）。
     * @param initialDir 初始目录（可为空）
     * @return 绝对路径；用户取消或平台不支持时返回 null
     */
    public String pickDirectory(String initialDir) {
        final List<String> command;
        if (PlatformSupport.isWindows()) {
            command = windowsDirCommand(initialDir);
        } else if (PlatformSupport.isMac()) {
            command = macDirCommand(initialDir);
        } else {
            command = linuxDirCommand(initialDir);
        }
        if (command == null) {
            return null;
        }
        return runAndReadPath(command);
    }

    /** Windows：PowerShell + WinForms 的 FolderBrowserDialog */
    private List<String> windowsDirCommand(String initialDir) {
        final String script = "Add-Type -AssemblyName System.Windows.Forms;"
                + "$d = New-Object System.Windows.Forms.FolderBrowserDialog;"
                + "$d.Description = '选择数据存放目录';"
                + "$d.ShowNewFolderButton = $true;"
                + (isBlank(initialDir) ? "" : "$d.SelectedPath = '" + escapeSingleQuoted(initialDir) + "';")
                + "if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) { Write-Output $d.SelectedPath }";
        final List<String> command = new ArrayList<>();
        command.add("powershell");
        command.add("-NoProfile");
        command.add("-NonInteractive");
        command.add("-STA");
        command.add("-Command");
        command.add(script);
        return command;
    }

    /** macOS：osascript 的 choose folder */
    private List<String> macDirCommand(String initialDir) {
        final List<String> command = new ArrayList<>();
        command.add("osascript");
        command.add("-e");
        final String location = isBlank(initialDir)
                ? ""
                : " default location POSIX file \""
                        + initialDir.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        command.add("POSIX path of (choose folder with prompt \"选择数据存放目录\"" + location + ")");
        return command;
    }

    /** Linux：zenity --directory / kdialog --getexistingdirectory */
    private List<String> linuxDirCommand(String initialDir) {
        final List<String> command = new ArrayList<>();
        if (hasExecutable("zenity")) {
            command.add("zenity");
            command.add("--file-selection");
            command.add("--directory");
            command.add("--title=选择数据存放目录");
            if (!isBlank(initialDir)) {
                // zenity 用目录作为初始位置时路径需以分隔符结尾
                command.add("--filename=" + (initialDir.endsWith("/") ? initialDir : initialDir + "/"));
            }
            return command;
        }
        if (hasExecutable("kdialog")) {
            command.add("kdialog");
            command.add("--getexistingdirectory");
            command.add(isBlank(initialDir) ? "." : initialDir);
            return command;
        }
        log.warn("当前平台没有 zenity/kdialog，无法弹出目录选择框");
        return null;
    }

    /** 弹出文件选择框。
     * @param kind 过滤类型：exe（可执行文件）/ config（配置文件）/ any（任意文件）
     * @param initialDir 初始目录（可为空）
     * @return 绝对路径；用户取消或平台不支持时返回 null
     */
    public String pickFile(String kind, String initialDir) {
        final List<String> command;
        if (PlatformSupport.isWindows()) {
            command = windowsCommand(kind, initialDir);
        } else if (PlatformSupport.isMac()) {
            command = macCommand(initialDir);
        } else {
            command = linuxCommand(kind, initialDir);
        }
        if (command == null) {
            return null;
        }
        return runAndReadPath(command);
    }

    /** Windows：PowerShell + WinForms 的 OpenFileDialog */
    private List<String> windowsCommand(String kind, String initialDir) {
        final String filter = "exe".equals(kind)
                ? "可执行文件 (*.exe)|*.exe|所有文件 (*.*)|*.*"
                : "config".equals(kind)
                        ? "配置文件 (*.toml;*.yaml;*.yml;*.json)|*.toml;*.yaml;*.yml;*.json|所有文件 (*.*)|*.*"
                        : "所有文件 (*.*)|*.*";
        final String script = "Add-Type -AssemblyName System.Windows.Forms;"
                + "$d = New-Object System.Windows.Forms.OpenFileDialog;"
                + "$d.Title = '选择文件';"
                + "$d.Filter = '" + filter + "';"
                + "$d.CheckFileExists = $false;"
                + (isBlank(initialDir) ? "" : "$d.InitialDirectory = '" + escapeSingleQuoted(initialDir) + "';")
                + "if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) { Write-Output $d.FileName }";
        final List<String> command = new ArrayList<>();
        command.add("powershell");
        command.add("-NoProfile");
        command.add("-NonInteractive");
        command.add("-STA");
        command.add("-Command");
        command.add(script);
        return command;
    }

    /**
     * macOS：osascript 的 choose file（取消时 osascript 返回非 0，统一按取消处理）。
     * 不加 of type 过滤：macOS 与 Linux 一样不靠扩展名识别可执行文件，加过滤反而会选不到文件。
     */
    private List<String> macCommand(String initialDir) {
        final List<String> command = new ArrayList<>();
        command.add("osascript");
        command.add("-e");
        final String location = isBlank(initialDir)
                ? ""
                : " default location POSIX file \""
                        + initialDir.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        command.add("POSIX path of (choose file with prompt \"选择文件\"" + location + ")");
        return command;
    }

    /**
     * Linux：zenity / kdialog，都没有则返回 null（前端提示手动输入或直接上传）。
     * 注意：Linux 下的可执行文件没有扩展名，给 exe 加 *.exe 过滤会一个都选不到，所以不过滤。
     */
    private List<String> linuxCommand(String kind, String initialDir) {
        final List<String> command = new ArrayList<>();
        if (hasExecutable("zenity")) {
            command.add("zenity");
            command.add("--file-selection");
            command.add("--title=选择文件");
            if (isBlank(initialDir) == false) {
                command.add("--filename=" + initialDir);
            }
            if ("config".equals(kind)) {
                command.add("--file-filter=配置文件|*.toml *.yaml *.yml *.json *.conf");
                command.add("--file-filter=所有文件|*");
            }
            return command;
        }
        if (hasExecutable("kdialog")) {
            command.add("kdialog");
            command.add("--getopenfilename");
            command.add(isBlank(initialDir) ? "." : initialDir);
            if ("config".equals(kind)) {
                command.add("*.toml *.yaml *.yml *.json *.conf|配置文件");
            }
            return command;
        }
        log.warn("当前平台没有 zenity/kdialog，无法弹出文件选择框，可改用网页上传");
        return null;
    }

    /** 执行命令并读取输出（只取第一行非空内容），失败/取消返回 null */
    private String runAndReadPath(List<String> command) {
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                log.warn("文件选择框等待超时");
                return null;
            }
            final String output = readOutput(process);
            final String path = firstNonBlankLine(output);
            if (path == null) {
                return null;
            }
            log.info("用户选择了文件: {}", path);
            return path;
        } catch (IOException ex) {
            log.warn("调起文件选择框失败，可能是服务以无桌面会话方式运行", ex);
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    /** 读取子进程全部输出（Windows 控制台优先按 GBK 解码，避免中文路径乱码） */
    private String readOutput(Process process) throws IOException {
        final Charset charset = PlatformSupport.isWindows()
                ? Charset.forName("GBK")
                : StandardCharsets.UTF_8;
        final StringBuilder buffer = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), charset))) {
            String line;
            while ((line = reader.readLine()) != null) {
                buffer.append(line).append('\n');
            }
        }
        return buffer.toString();
    }

    /** 取第一行非空输出（PowerShell 可能输出空行/警告） */
    private String firstNonBlankLine(String output) {
        for (String line : output.split("\\R")) {
            final String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return null;
    }

    /** 判断命令是否可用（Linux 分支用） */
    private boolean hasExecutable(String name) {
        try {
            return new ProcessBuilder("which", name).start().waitFor(2, TimeUnit.SECONDS);
        } catch (IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    /** PowerShell 单引号字符串转义：内部单引号翻倍 */
    private String escapeSingleQuoted(String value) {
        return value.replace("'", "''");
    }

    /** 空值判断 */
    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
