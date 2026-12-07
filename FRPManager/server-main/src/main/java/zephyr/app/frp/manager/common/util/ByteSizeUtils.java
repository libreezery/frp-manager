package zephyr.app.frp.manager.common.util;

/**
 * 字节数格式化：上传结果、目录迁移预览等处统一显示「12.4 MB」这种可读文本。
 * 抽成公共件是因为上传服务与存储迁移服务都要用，避免两处各写一份格式规则。
 *
 * @author BREEZE
 */
public final class ByteSizeUtils {

    private ByteSizeUtils() {
    }

    /** 字节数 → 可读文本（B / KB / MB / GB，保留一位小数） */
    public static String format(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        final double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format("%.1f KB", kb);
        }
        final double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format("%.1f MB", mb);
        }
        return String.format("%.2f GB", mb / 1024.0);
    }
}
