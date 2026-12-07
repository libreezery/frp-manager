package zephyr.app.frp.manager.server.dto.system;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 后端运行信息：版本 + 启动时间 + 运行环境。
 *
 * 同一份结构用于三处：启动日志、{@code <数据根目录>/runtime-info.json}、{@code GET /api/system/info}，
 * 这样运维看到的和程序自己记录的永远一致。
 *
 * @author BREEZE
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SystemInfoDTO {

    /** 版本名称（app.version.name） */
    private String versionName;

    /** 版本号（app.version.code，yyyyMMddNN） */
    private String versionCode;

    /** 版本号的可读形式：2026-12-07 第 1 版 */
    private String versionLabel;

    /** 启动时间（可读） */
    private String startedAt;

    /** 启动时间（epoch 毫秒） */
    private long startedAtMillis;

    /** 已运行时长文案 */
    private String uptime;

    /** 已运行秒数（机器可读，便于监控对比） */
    private long uptimeSeconds;

    /** Java 版本 */
    private String javaVersion;

    /** 平台：如 Windows 11 / amd64 */
    private String os;

    /** 数据根目录 */
    private String rootDir;

    /** 当前使用的数据库文件 */
    private String dbFile;
}
