package zephyr.app.frp.manager.config;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.common.util.TimeUtils;

/**
 * 当前后端版本与进程启动时间（运行期只读）。
 *
 * 版本由 {@code application.properties} 管理：
 * - {@code app.version.name}：版本名称，短版本号（如 {@code 1.0}）
 * - {@code app.version.code}：版本号，格式 {@code yyyyMMddNN}，如 2026120701 = 2026 年 12 月 7 日第 1 版
 *
 * 为什么把启动时间放在这里：它是「本次进程的运行信息」，只该在启动时确定一次；
 * 后续日志、落盘的 runtime-info.json、查询接口都取同一份，避免各处各算一次出现偏差。
 *
 * @author BREEZE
 */
@Component
public class AppVersion {

    private static final Logger log = LoggerFactory.getLogger(AppVersion.class);

    /** 版本号格式：8 位日期 + 2 位当日序号 */
    private static final String CODE_PATTERN = "\\d{10}";

    private final String name;
    private final String code;
    private final long startedAtMillis;

    public AppVersion(
            @Value("${app.version.name:1.0}") String name,
            @Value("${app.version.code:0000000000}") String code) {
        this.name = blankTo(name, "1.0");
        this.code = blankTo(code, "0000000000");
        this.startedAtMillis = TimeUtils.nowMillis();
        // 只提醒不阻断：版本号写错不该让服务起不来，但要在日志里留下痕迹
        if (!this.code.matches(CODE_PATTERN)) {
            log.warn("版本号格式不符合 yyyyMMddNN（10 位数字）：{}，请检查 app.version.code", this.code);
        }
    }

    public String getName() {
        return name;
    }

    public String getCode() {
        return code;
    }

    public long getStartedAtMillis() {
        return startedAtMillis;
    }

    /** 启动时间（可读） */
    public String getStartedAtText() {
        return TimeUtils.format(startedAtMillis);
    }

    /** 版本号的可读形式：2026120701 → 2026-12-07 第 1 版（格式不对/未配置时原样或提示） */
    public String getCodeLabel() {
        if ("0000000000".equals(code)) {
            return "未配置版本号";
        }
        if (!code.matches(CODE_PATTERN)) {
            return code;
        }
        final String date = code.substring(0, 4) + "-" + code.substring(4, 6) + "-" + code.substring(6, 8);
        final int build = Integer.parseInt(code.substring(8));
        return date + " 第 " + build + " 版";
    }

    /** 已运行秒数 */
    public long getUptimeSeconds() {
        return Math.max(0, (TimeUtils.nowMillis() - startedAtMillis) / 1000);
    }

    /** 已运行时长的可读文案：3 天 4 小时 5 分 / 2 小时 8 分 / 46 秒 */
    public String getUptimeText() {
        final Duration uptime = Duration.ofSeconds(getUptimeSeconds());
        final long days = uptime.toDays();
        final long hours = uptime.toHoursPart();
        final long minutes = uptime.toMinutesPart();
        if (days > 0) {
            return days + " 天 " + hours + " 小时 " + minutes + " 分";
        }
        if (hours > 0) {
            return hours + " 小时 " + minutes + " 分";
        }
        if (minutes > 0) {
            return minutes + " 分 " + uptime.toSecondsPart() + " 秒";
        }
        return uptime.toSecondsPart() + " 秒";
    }

    /** 空值兜底 */
    private String blankTo(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }
}
