package zephyr.app.frp.manager.server.fs;

import zephyr.app.frp.manager.common.util.PlatformSupport;

/**
 * 上传文件类型识别：只读文件头几十个字节，判断它是哪个系统的可执行文件。
 *
 * 为什么需要：用户很容易把 Windows 的 frps.exe 传到 Linux 服务器上（或者反过来），
 * 甚至直接传压缩包。识别出来就能立刻提示「这是 Windows 程序，当前服务器是 Linux」，
 * 而不是等到运行时才发现 exec 失败。
 *
 * 识别依据（都是公开的二进制头规范，只读不执行）：
 * - ELF：\x7FELF，e_machine(偏移 18) 区分 x86-64(0x3E)/x86(0x03)/AArch64(0xB7)/ARM(0x28)
 * - PE：'MZ' 开头，e_lfanew(偏移 0x3C) 指向 'PE\0\0'，machine 字段区分 x86-64/ARM64
 * - Mach-O：FEEDFACE/FEEDFACF/CAFEBABE 的四种字节序写法，cputype 区分 x86_64/arm64
 * - 压缩包：PK(ZIP) / \x1F\x8B(GZIP)，直接判为不可用（frp 官方发行包是 zip）
 *
 * @author BREEZE
 */
public final class BinaryInspector {

    /** 读取头部需要的字节数（PE 的 e_lfanew + machine 也在 0x40 之后，读 4KB 足够） */
    public static final int HEAD_BYTES = 4096;

    /** 文件格式 */
    public enum Format {
        /** Linux 可执行文件 */
        ELF("Linux 可执行文件"),
        /** Windows 可执行文件 */
        PE("Windows 可执行文件"),
        /** macOS 可执行文件 */
        MACHO("macOS 可执行文件"),
        /** 压缩包（zip/gzip），不能直接作为程序使用 */
        ARCHIVE("压缩包"),
        /** Shell 脚本（#! 开头） */
        SCRIPT("脚本文件"),
        /** 纯文本（可能是还没编译的源码或下载网页） */
        TEXT("文本文件"),
        /** 识别不出来 */
        UNKNOWN("未知格式");

        private final String label;

        Format(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private BinaryInspector() {
    }

    /**
     * 识别结果：格式 + 架构 + 与当前系统的匹配情况。
     * platformMatch 含义：true 匹配、false 不匹配、null 无法判断（未知格式/脚本，不做结论）。
     */
    public static final class Detected {

        private final Format format;
        private final String arch;
        private final Boolean platformMatch;
        private final String hint;

        Detected(Format format, String arch, Boolean platformMatch, String hint) {
            this.format = format;
            this.arch = arch;
            this.platformMatch = platformMatch;
            this.hint = hint;
        }

        public Format getFormat() {
            return format;
        }

        /** 归一化架构名（amd64 / arm64 / 386 / arm），未知为空串 */
        public String getArch() {
            return arch;
        }

        public Boolean getPlatformMatch() {
            return platformMatch;
        }

        /** 面向用户的补充说明，无需提示时为空串 */
        public String getHint() {
            return hint;
        }

        /** 展示用描述：Linux 可执行文件 · amd64 */
        public String getLabel() {
            return arch.isEmpty() ? format.getLabel() : format.getLabel() + " · " + arch;
        }

        /** 是否可以直接作为程序使用（压缩包/文本不行） */
        public boolean isRunnableBinary() {
            return format == Format.ELF || format == Format.PE || format == Format.MACHO;
        }
    }

    /**
     * 识别文件头。
     * @param head 文件前若干个字节（至少 64 字节才有机会判断架构，不足也能识别格式）
     */
    public static Detected detect(byte[] head) {
        if (head == null || head.length < 4) {
            return new Detected(Format.UNKNOWN, "", null, "文件内容为空");
        }
        if (isElf(head)) {
            return detectElf(head);
        }
        if (isPe(head)) {
            return detectPe(head);
        }
        final Detected macho = detectMacho(head);
        if (macho != null) {
            return macho;
        }
        if (head[0] == 'P' && head[1] == 'K') {
            return new Detected(Format.ARCHIVE, "", Boolean.FALSE,
                    "这是 zip 压缩包，请解压后上传里面的 frps / frpc 可执行文件");
        }
        if ((head[0] & 0xFF) == 0x1F && (head[1] & 0xFF) == 0x8B) {
            return new Detected(Format.ARCHIVE, "", Boolean.FALSE,
                    "这是 gzip 压缩包，请解压后上传里面的 frps / frpc 可执行文件");
        }
        if (head[0] == '#' && head[1] == '!') {
            return new Detected(Format.SCRIPT, "", null, "这是脚本文件，不是 frp 可执行程序");
        }
        if (looksLikeText(head)) {
            return new Detected(Format.TEXT, "", Boolean.FALSE,
                    "这是文本文件，不是可执行程序（可能下载到了网页或源码）");
        }
        return new Detected(Format.UNKNOWN, "", null, "无法识别该文件格式，请确认是 frp 官方发行包里的可执行文件");
    }

    // ==================== 各格式判断 ====================

    /** ELF：按 e_machine 判断架构，再与当前系统比对 */
    private static Detected detectElf(byte[] head) {
        String arch = "";
        if (head.length >= 20) {
            final int machine = u16(head, 18, head[5] == 2);
            switch (machine) {
                case 0x3E:
                    arch = "amd64";
                    break;
                case 0x03:
                    arch = "386";
                    break;
                case 0xB7:
                    arch = "arm64";
                    break;
                case 0x28:
                    arch = "arm";
                    break;
                default:
                    arch = "";
            }
        }
        final Boolean match = PlatformSupport.isLinux() ? archMatches(arch) : Boolean.FALSE;
        final String hint = PlatformSupport.isLinux()
                ? archMismatchHint(arch, "Linux")
                : "当前运行这套管理台的是 " + PlatformSupport.osLabel() + "，这是 Linux 程序，本机无法直接运行";
        return new Detected(Format.ELF, arch, match, hint);
    }

    /** PE：先找 'PE\0\0' 再读 machine */
    private static Detected detectPe(byte[] head) {
        String arch = "";
        if (head.length >= 0x40) {
            final int peOffset = (int) u32(head, 0x3C, true);
            if (peOffset > 0 && peOffset + 6 <= head.length
                    && head[peOffset] == 'P' && head[peOffset + 1] == 'E') {
                final int machine = u16(head, peOffset + 4, true);
                switch (machine) {
                    case 0x8664:
                        arch = "amd64";
                        break;
                    case 0x014C:
                        arch = "386";
                        break;
                    case 0xAA64:
                        arch = "arm64";
                        break;
                    case 0x01C4:
                        arch = "arm";
                        break;
                    default:
                        arch = "";
                }
            }
        }
        final Boolean match = PlatformSupport.isWindows() ? archMatches(arch) : Boolean.FALSE;
        final String hint = PlatformSupport.isWindows()
                ? archMismatchHint(arch, "Windows")
                : "当前运行这套管理台的是 " + PlatformSupport.osLabel() + "，这是 Windows 程序，本机无法直接运行";
        return new Detected(Format.PE, arch, match, hint);
    }

    /** Mach-O：四种 magic（含字节序）+ fat 包；不是则返回 null */
    private static Detected detectMacho(byte[] head) {
        final int magic = ((head[0] & 0xFF) << 24) | ((head[1] & 0xFF) << 16)
                | ((head[2] & 0xFF) << 8) | (head[3] & 0xFF);
        if (magic == 0xFEEDFACE || magic == 0xFEEDFACF || magic == 0xCAFEBABE) {
            // 大端写法：cputype 紧随其后，按大端读
            return machoDetected(u32(head, 4, false));
        }
        if (magic == 0xCEFAEDFE || magic == 0xCFFAEDFE || magic == 0xBEBAFECA) {
            return machoDetected(u32(head, 4, true));
        }
        return null;
    }

    /** Mach-O 的 cputype → 架构名，再与当前系统比对 */
    private static Detected machoDetected(long cpuType) {
        String arch = "";
        switch ((int) (cpuType & 0xFFFFFFFFL)) {
            case 0x01000007:
            case 0x07:
                arch = "amd64";
                break;
            case 0x0100000C:
            case 0x0C:
                arch = "arm64";
                break;
            default:
                arch = "";
        }
        final Boolean match = PlatformSupport.isMac() ? archMatches(arch) : Boolean.FALSE;
        final String hint = PlatformSupport.isMac()
                ? archMismatchHint(arch, "macOS")
                : "当前运行这套管理台的是 " + PlatformSupport.osLabel() + "，这是 macOS 程序，本机无法直接运行";
        return new Detected(Format.MACHO, arch, match, hint);
    }

    // ==================== 小工具 ====================

    /** 格式对得上时再比架构：架构识别不出来就不下「不匹配」的结论 */
    private static Boolean archMatches(String arch) {
        if (arch.isEmpty()) {
            return Boolean.TRUE;
        }
        return arch.equalsIgnoreCase(PlatformSupport.archLabel()) ? Boolean.TRUE : Boolean.FALSE;
    }

    /** 架构不一致时给出可执行的建议（该去下哪个包） */
    private static String archMismatchHint(String arch, String osLabel) {
        if (arch.isEmpty() || arch.equalsIgnoreCase(PlatformSupport.archLabel())) {
            return "";
        }
        return "当前系统架构是 " + PlatformSupport.archLabel() + "，这个文件是 " + arch
                + " 版本，请在 " + osLabel + " 上下载对应架构的发行包";
    }

    private static boolean isElf(byte[] head) {
        return (head[0] & 0xFF) == 0x7F && head[1] == 'E' && head[2] == 'L' && head[3] == 'F';
    }

    private static boolean isPe(byte[] head) {
        return head[0] == 'M' && head[1] == 'Z';
    }

    /** 是否是「可打印文本」：带头 64 字节里没有控制字符（除 \t\r\n） */
    private static boolean looksLikeText(byte[] head) {
        final int limit = Math.min(head.length, 64);
        for (int i = 0; i < limit; i++) {
            final int value = head[i] & 0xFF;
            final boolean printable = (value >= 0x20 && value < 0x7F)
                    || value == '\t' || value == '\r' || value == '\n' || value >= 0x80;
            if (!printable) {
                return false;
            }
        }
        return true;
    }

    /** 读无符号 16 位整数，bigEndian 决定字节序 */
    private static int u16(byte[] data, int offset, boolean bigEndian) {
        if (offset + 2 > data.length) {
            return 0;
        }
        final int b0 = data[offset] & 0xFF;
        final int b1 = data[offset + 1] & 0xFF;
        return bigEndian ? (b0 << 8) | b1 : (b1 << 8) | b0;
    }

    /** 读无符号 32 位整数，bigEndian 决定字节序 */
    private static long u32(byte[] data, int offset, boolean bigEndian) {
        if (offset + 4 > data.length) {
            return 0L;
        }
        long value = 0L;
        for (int i = 0; i < 4; i++) {
            final int index = bigEndian ? offset + i : offset + 3 - i;
            value = (value << 8) | (data[index] & 0xFF);
        }
        return value;
    }
}
