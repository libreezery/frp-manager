package zephyr.app.frp.manager.common.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 时间工具：数据库统一存 epoch 毫秒，接口统一输出「yyyy-MM-dd HH:mm」字符串，
 * 前端不必再处理时区与格式。
 *
 * @author BREEZE
 */
public final class TimeUtils {

    private static final DateTimeFormatter FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private TimeUtils() {
    }

    /** 当前毫秒时间戳 */
    public static long nowMillis() {
        return System.currentTimeMillis();
    }

    /** 毫秒时间戳 → 可读时间；空值返回 null，便于前端显示「—」 */
    public static String format(Long millis) {
        return millis == null ? null : FORMATTER.format(Instant.ofEpochMilli(millis));
    }
}
