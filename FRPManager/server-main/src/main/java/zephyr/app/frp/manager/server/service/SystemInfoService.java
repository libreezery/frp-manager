package zephyr.app.frp.manager.server.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import zephyr.app.frp.manager.common.util.PlatformSupport;
import zephyr.app.frp.manager.common.util.WorkspacePaths;
import zephyr.app.frp.manager.config.AppVersion;
import zephyr.app.frp.manager.server.dto.system.SystemInfoDTO;

/**
 * 后端运行信息：把「当前版本 + 启动时间 + 运行环境」记下来，供日志、落盘文件与查询接口共用。
 *
 * 为什么启动时写文件：管理台重启后，运维最常问的两件事是「现在跑的是哪个版本」和
 * 「这次是什么时候起的」。写在数据根目录的 {@code runtime-info.json} 里，
 * 不用登录界面、不用翻日志就能确认（每次启动覆盖写，历史以日志为准）。
 *
 * 注意：数据根目录切换后必须重启才生效，所以本文件的写入时机（ApplicationReadyEvent）
 * 天然只会落到「当前生效的那个根目录」，不会出现新旧目录各写一份的混乱。
 *
 * @author BREEZE
 */
@Service
public class SystemInfoService {

    private static final Logger log = LoggerFactory.getLogger(SystemInfoService.class);

    /** 运行信息文件名（放在数据根目录下，跟着数据走） */
    public static final String RUNTIME_INFO_FILE = "runtime-info.json";

    private final AppVersion appVersion;
    private final WorkspacePaths workspacePaths;
    private final ObjectMapper objectMapper;

    public SystemInfoService(
            AppVersion appVersion, WorkspacePaths workspacePaths, ObjectMapper objectMapper) {
        this.appVersion = appVersion;
        this.workspacePaths = workspacePaths;
        this.objectMapper = objectMapper;
    }

    /** 组装运行信息（每次调用都重新计算已运行时长） */
    public SystemInfoDTO info() {
        return SystemInfoDTO.builder()
                .versionName(appVersion.getName())
                .versionCode(appVersion.getCode())
                .versionLabel(appVersion.getCodeLabel())
                .startedAt(appVersion.getStartedAtText())
                .startedAtMillis(appVersion.getStartedAtMillis())
                .uptime(appVersion.getUptimeText())
                .uptimeSeconds(appVersion.getUptimeSeconds())
                .javaVersion(System.getProperty("java.version"))
                .os(PlatformSupport.osLabel() + " / " + PlatformSupport.archLabel())
                .rootDir(workspacePaths.root().toString())
                .dbFile(workspacePaths.dbFile().toString())
                .build();
    }

    /**
     * 启动完成：先打一条摘要日志，再把运行信息写进数据根目录。
     * 写文件失败只告警——不能让「记录版本」这种辅助动作挡住服务启动。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recordStartup() {
        final SystemInfoDTO info = info();
        log.info("后端已启动 · 版本 {} · 版本号 {}（{}）· 启动时间 {} · Java {} · {} · 数据目录 {}",
                info.getVersionName(),
                info.getVersionCode(),
                info.getVersionLabel(),
                info.getStartedAt(),
                info.getJavaVersion(),
                info.getOs(),
                info.getRootDir());
        writeRuntimeFile(info);
    }

    /** 写入 {@code <根目录>/runtime-info.json}（美化 JSON，覆盖旧内容） */
    private void writeRuntimeFile(SystemInfoDTO info) {
        final Path file = workspacePaths.root().resolve(RUNTIME_INFO_FILE);
        try {
            Files.createDirectories(file.getParent());
            // 文件是「本次启动」的存档：不写实时运行时长（写入瞬间永远是 0），
            // 要看已运行多久请调 /api/system/info 或看日志
            final SystemInfoDTO snapshot = SystemInfoDTO.builder()
                    .versionName(info.getVersionName())
                    .versionCode(info.getVersionCode())
                    .versionLabel(info.getVersionLabel())
                    .startedAt(info.getStartedAt())
                    .startedAtMillis(info.getStartedAtMillis())
                    .javaVersion(info.getJavaVersion())
                    .os(info.getOs())
                    .rootDir(info.getRootDir())
                    .dbFile(info.getDbFile())
                    .build();
            final String text = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(snapshot);
            Files.writeString(file, text + System.lineSeparator(), StandardCharsets.UTF_8);
            log.info("运行信息已写入: {}", file);
        } catch (IOException ex) {
            log.warn("写入运行信息失败（不影响运行）: {}", file, ex);
        }
    }
}
