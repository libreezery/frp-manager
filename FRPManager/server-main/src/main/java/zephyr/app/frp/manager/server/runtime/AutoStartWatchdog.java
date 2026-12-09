package zephyr.app.frp.manager.server.runtime;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.server.entity.FrpProfile;
import zephyr.app.frp.manager.server.repository.FrpProfileRepository;
import zephyr.app.frp.manager.server.repository.FrpProcessRepository;

/**
 * 自启与心跳守护：勾了「自启」的档案，管理台启动时自动拉起，并每 N 分钟检查一次是否还在跑。
 *
 * 设计要点（为什么这么写）：
 * 1) **只管勾了自启的档案**：未勾选的仍完全手动控制，避免把用户不想要的配置拉起来；
 * 2) **尊重手动停止**：用户点「停止」后写进 {@link ManualStopRegistry}，本次管理台运行期间
 *    心跳不再动它，直到手动运行或重启管理台（否则会出现"停不掉"的体验）；
 * 3) **启动时延后一轮**：管理台启动阶段 {@link FrpProcessManager#recoverOnStartup()} 先接管仍活着的进程，
 *    这里延后几秒再跑第一轮，避免和接管/恢复抢同一个档案（两边都能启动但没必要重复尝试）；
 * 4) **每轮先对齐真实状态**：进程可能自己崩了但库里还写着 RUNNING，
 *    先 {@link FrpProcessManager#syncStatus()} 收尾，再判断"要不要拉起"才不会误判已在运行；
 * 5) **失败按间隔继续重试**：配置写错时每次心跳留一条失败记录（概览「最近结束」可见），
 *    用户改好磁盘上的配置后无需任何操作即可自动恢复；
 * 6) 调度器是单线程守护线程：一轮跑完再计间隔，不阻止 JVM 退出。
 *
 * 与既有机制的边界：
 * - 崩溃自动重启（`app.runtime.auto-restart`）负责"秒级"拉起（带次数上限）；
 * - 本类负责"分钟级"兜底，崩溃重试用完、进程被外部杀掉、管理台重启等场景都靠它恢复。
 *
 * @author BREEZE
 */
@Component
public class AutoStartWatchdog implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(AutoStartWatchdog.class);

    private final FrpProcessManager processManager;
    private final FrpProfileRepository profileRepository;
    private final FrpProcessRepository processRepository;
    private final ManualStopRegistry manualStopRegistry;

    /** 管理台启动时是否拉起勾了自启的档案 */
    private final boolean bootEnabled;

    /** 是否开启心跳守护 */
    private final boolean heartbeatEnabled;

    /** 心跳间隔（秒），默认 300 = 5 分钟 */
    private final long heartbeatSeconds;

    /** 启动后等待多久跑第一轮（给启动接管/恢复留时间） */
    private final long startupDelaySeconds;

    /** 自启与心跳共用的单线程调度器（守护线程，不阻止 JVM 退出） */
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "frp-autostart-watchdog");
        thread.setDaemon(true);
        return thread;
    });

    public AutoStartWatchdog(
            FrpProcessManager processManager,
            FrpProfileRepository profileRepository,
            FrpProcessRepository processRepository,
            ManualStopRegistry manualStopRegistry,
            @Value("${app.runtime.autostart-on-boot:true}") boolean bootEnabled,
            @Value("${app.runtime.heartbeat-enabled:true}") boolean heartbeatEnabled,
            @Value("${app.runtime.heartbeat-seconds:300}") long heartbeatSeconds,
            @Value("${app.runtime.autostart-delay-seconds:10}") long startupDelaySeconds) {
        this.processManager = processManager;
        this.profileRepository = profileRepository;
        this.processRepository = processRepository;
        this.manualStopRegistry = manualStopRegistry;
        this.bootEnabled = bootEnabled;
        this.heartbeatEnabled = heartbeatEnabled;
        this.heartbeatSeconds = heartbeatSeconds > 0 ? Math.max(10, heartbeatSeconds) : 0;
        this.startupDelaySeconds = Math.max(0, startupDelaySeconds);
    }

    // ==================== 生命周期 ====================

    /**
     * 应用就绪后挂两个任务：
     * 1) 开机自启：延后 startupDelaySeconds 跑一轮（等进程接管/恢复完成）；
     * 2) 心跳：每 heartbeatSeconds 跑一轮（上一轮结束后开始计时）。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void startWatching() {
        if (bootEnabled) {
            scheduler.schedule(this::bootPass, startupDelaySeconds, TimeUnit.SECONDS);
        }
        if (heartbeatEnabled && heartbeatSeconds > 0) {
            scheduler.scheduleWithFixedDelay(this::heartbeatPass, heartbeatSeconds, heartbeatSeconds,
                    TimeUnit.SECONDS);
        }
        log.info("自启/心跳守护已挂载：自启={}，心跳={}（{} 秒），启动延迟 {} 秒",
                bootEnabled, heartbeatEnabled, heartbeatSeconds, startupDelaySeconds);
    }

    /** 应用关闭：只停调度器，不杀 frp 进程（管理台退出不该影响业务隧道） */
    @Override
    public void destroy() {
        scheduler.shutdownNow();
    }

    // ==================== 两轮扫描 ====================

    /**
     * 开机自启一轮：管理台刚启动，把勾了自启、当前没在跑的档案逐个拉起。
     */
    private void bootPass() {
        try {
            final int started = launchAll("开机自启", bootEnabled);
            log.info("开机自启完成：本次拉起 {} 套配置", started);
        } catch (RuntimeException ex) {
            log.warn("开机自启失败: {}", ex.getMessage());
        }
    }

    /**
     * 心跳一轮：先对齐真实存活状态，再把"勾了自启但没在跑"的补起来。
     * 任何异常都只记日志，调度器继续按间隔执行。
     */
    private void heartbeatPass() {
        try {
            final int started = launchAll("心跳", heartbeatEnabled);
            if (started > 0) {
                log.info("心跳：检测到自启配置未运行，已重新拉起 {} 套", started);
            }
        } catch (RuntimeException ex) {
            log.warn("心跳检查失败: {}", ex.getMessage());
        }
    }

    /**
     * 扫描全部自启档案并逐个尝试拉起。
     * 1) 先 syncStatus()，把库里残留的 RUNNING（进程已死）收尾，避免误判"已在运行"；
     * 2) 逐套按 AutoStartPolicy 判定（自启/手动停止/是否已在跑）；
     * 3) 单套启动失败不影响其它档案。
     *
     * @param source  日志里的来源标识（开机自启 / 心跳）
     * @param enabled 本次扫描对应的开关（关掉时一律不拉起）
     * @return 本次实际启动成功的数量
     */
    private int launchAll(String source, boolean enabled) {
        processManager.syncStatus();
        final List<FrpProfile> targets = profileRepository.findAutoStart();
        int started = 0;
        for (FrpProfile profile : targets) {
            try {
                if (!shouldLaunch(profile, enabled)) {
                    continue;
                }
                if (processManager.startAuto(profile.getId())) {
                    started++;
                }
            } catch (RuntimeException ex) {
                log.warn("{}：拉起档案 {} 失败 — {}", source, profile.getName(), ex.getMessage());
            }
        }
        return started;
    }

    /** 单套档案的判定：规则在 AutoStartPolicy（纯函数），这里只负责取三个事实 */
    private boolean shouldLaunch(FrpProfile profile, boolean enabled) {
        final boolean alreadyRunning = processRepository.findRunningByProfile(profile.getId()).isPresent();
        final boolean manuallyStopped = manualStopRegistry.isManuallyStopped(profile.getId());
        return AutoStartPolicy.shouldLaunch(enabled, profile.isAutoStart(), manuallyStopped, alreadyRunning);
    }
}
