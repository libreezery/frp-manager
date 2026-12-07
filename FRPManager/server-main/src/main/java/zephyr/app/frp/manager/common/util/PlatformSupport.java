package zephyr.app.frp.manager.common.util;

import java.util.Locale;

/**
 * 平台能力抽象：集中处理「这套程序要在 Windows / Linux / macOS 上都能跑」带来的差异。
 *
 * 为什么要单独一个类：
 * 1) 可执行文件后缀（Windows 必须带 .exe，Linux/macOS 不带）散落在文件选择、进程探测、
 *    上传落盘三处，散着写迟早不一致；
 * 2) 路径比较的大小写敏感度不同（Windows 不敏感、Linux 敏感），也需要一处统一；
 * 3) 前端要把「当前系统 + 架构」显示给用户（提示该下载哪个版本的 frp），也在本类产出。
 *
 * 只读系统属性，无状态、无副作用。
 *
 * @author BREEZE
 */
public final class PlatformSupport {

    /** 操作系统归类 */
    public enum Os {
        WINDOWS, MACOS, LINUX, OTHER
    }

    private static final String RAW_OS_NAME = System.getProperty("os.name", "");
    private static final String RAW_OS_ARCH = System.getProperty("os.arch", "");

    private PlatformSupport() {
    }

    /** 当前系统归类（懒判断，避免类加载顺序带来的意外） */
    public static Os os() {
        final String name = RAW_OS_NAME.toLowerCase(Locale.ROOT);
        if (name.contains("win")) {
            return Os.WINDOWS;
        }
        if (name.contains("mac") || name.contains("darwin")) {
            return Os.MACOS;
        }
        if (name.contains("nux") || name.contains("nix") || name.contains("aix")) {
            return Os.LINUX;
        }
        return Os.OTHER;
    }

    /** 是否 Windows */
    public static boolean isWindows() {
        return os() == Os.WINDOWS;
    }

    /** 是否 macOS */
    public static boolean isMac() {
        return os() == Os.MACOS;
    }

    /** 是否 Linux（含常见的 *nix） */
    public static boolean isLinux() {
        return os() == Os.LINUX;
    }

    /** 是否类 Unix（Linux / macOS），决定是否需要补执行位、是否大小写敏感 */
    public static boolean isUnixLike() {
        final Os current = os();
        return current == Os.LINUX || current == Os.MACOS;
    }

    /** 可执行文件后缀：Windows 为 ".exe"，其它平台为空串 */
    public static String exeSuffix() {
        return isWindows() ? ".exe" : "";
    }

    /** 路径比较是否忽略大小写：只有 Windows 忽略 */
    public static boolean isCaseInsensitivePath() {
        return isWindows();
    }

    /** 展示用系统名：Windows 10 / Linux / macOS */
    public static String osLabel() {
        switch (os()) {
            case WINDOWS:
                return "Windows";
            case MACOS:
                return "macOS";
            case LINUX:
                return "Linux";
            default:
                return RAW_OS_NAME.isEmpty() ? "未知系统" : RAW_OS_NAME;
        }
    }

    /** 展示用架构名，归一到常见叫法（amd64 / arm64 / 386 / arm） */
    public static String archLabel() {
        return normalizeArch(RAW_OS_ARCH);
    }

    /**
     * 归一化架构名：JVM 报 x86_64/amd64/aarch64/arm64 等不同写法，
     * 这里统一成 frp 发行包的命名（amd64 / arm64 / 386 / arm），方便提示用户下载对应版本。
     */
    public static String normalizeArch(String raw) {
        if (raw == null) {
            return "";
        }
        final String arch = raw.trim().toLowerCase(Locale.ROOT);
        if (arch.isEmpty()) {
            return "";
        }
        if (arch.equals("x86_64") || arch.equals("amd64") || arch.equals("x8664")) {
            return "amd64";
        }
        if (arch.equals("aarch64") || arch.equals("arm64")) {
            return "arm64";
        }
        if (arch.equals("x86") || arch.equals("i386") || arch.equals("i486")
                || arch.equals("i586") || arch.equals("i686")) {
            return "386";
        }
        if (arch.startsWith("arm")) {
            return "arm";
        }
        return arch;
    }

    /** frp 发行包命名风格的系统标识：windows / darwin / linux */
    public static String osKey() {
        switch (os()) {
            case WINDOWS:
                return "windows";
            case MACOS:
                return "darwin";
            case LINUX:
                return "linux";
            default:
                return "unknown";
        }
    }

    /** frp 发行包目标的完整标识，如 linux_amd64（前端提示下载哪个压缩包时用） */
    public static String osArchKey() {
        final String arch = archLabel();
        return arch.isEmpty() ? osKey() : osKey() + "_" + arch;
    }
}
