package zephyr.app.frp.manager.server.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.common.util.PlatformSupport;
import zephyr.app.frp.manager.common.util.TimeUtils;
import zephyr.app.frp.manager.common.util.WorkspacePaths;
import zephyr.app.frp.manager.server.dto.runtime.CandidateDTO;
import zephyr.app.frp.manager.server.dto.runtime.ProcessDTO;
import zephyr.app.frp.manager.server.dto.runtime.RunCardDTO;
import zephyr.app.frp.manager.server.dto.runtime.RuntimeOverviewDTO;
import zephyr.app.frp.manager.server.dto.runtime.StartResultDTO;
import zephyr.app.frp.manager.server.entity.FrpProcessRecord;
import zephyr.app.frp.manager.server.entity.FrpProfile;
import zephyr.app.frp.manager.server.frp.ProfileInspector;
import zephyr.app.frp.manager.server.frp.TomlLite;
import zephyr.app.frp.manager.server.repository.FrpProcessRepository;
import zephyr.app.frp.manager.server.repository.FrpProfileRepository;
import zephyr.app.frp.manager.server.service.SettingService;

/**
 * frps / frpc 进程管理：启动、停止、接管、看日志。
 *
 * 设计要点（为什么这么写）：
 * 1) **运行单位是「配置档案」**：一个档案同时最多一个进程；同一角色可以同时跑多份不同档案，
 *    这就是「多进程多配置」（例如本机同时跑多个 frpc，各自一套 [[proxies]]）。
 * 2) **内存句柄 + 数据库记录双轨**：库里的 frp_process 记录「谁在什么时候用哪份配置起的」，
 *    内存里存 ProcessHandle 用于停止；管理台重启后进程可能还在跑，用 PID + 程序路径校验后
 *    **接管（adopt）**，避免误报「未运行」。
 * 3) **启动后静置 1.2 秒**：配置写错或端口被占时 frp 会立刻退出，这段时间内退出就把日志尾部
 *    当作错误信息返回，用户不用去翻文件。
 * 4) **优雅停止**：先 destroy()（SIGTERM），8 秒不退再 destroyForcibly()。
 * 5) 输出统一重定向到 `<数据根目录>/logs/<role>-<档案id>-<时间>.log`，每个档案只留最近 5 份。
 * 6) **崩溃自动重启**：进程非用户停止地退出时，按退避延迟重新拉起，最多 N 次（`app.runtime.*`），
 *    判定逻辑在 RestartPolicy（纯函数、可单测）；
 * 7) **启动恢复**：管理台启动时若发现"记录为 RUNNING 但进程已不在"，可按设置自动重新拉起；
 * 8) **自启与心跳**：勾了「自启」的档案由 {@link AutoStartWatchdog} 拉起并定时守护，
 *    自动启动一律走 {@link #startAuto(long)}（不动重启计数、不解除手动停止登记）。
 *
 * 线程安全：start/stop 互斥（synchronized），句柄表用 ConcurrentHashMap 供只读查询。
 *
 * @author BREEZE
 */
@Component
public class FrpProcessManager implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(FrpProcessManager.class);

    /** 启动后静置观察时长：这段时间内退出视为启动失败 */
    private static final long SETTLE_MILLIS = 1200;

    /** 优雅停止等待时长 */
    private static final long STOP_WAIT_MILLIS = 8000;

    /** 强杀后等待时长 */
    private static final long KILL_WAIT_MILLIS = 3000;

    /** 每个档案保留的日志文件数 */
    private static final int KEEP_LOG_FILES = 5;

    /** 接口返回的「最近结束」条数 */
    private static final int RECENT_LIMIT = 12;

    /** 读日志尾部时的最大读取量，避免大文件把内存打满 */
    private static final long LOG_READ_LIMIT = 512 * 1024;

    /**
     * 「稳定运行」阈值：进程活过这么久再崩溃，自动重启额度重新给满。
     * 不这样做的话，管理台长期运行时只要历史上用满 5 次额度，之后即使正常跑了几小时，
     * 再崩一次也得不到快速重启（只能等心跳的 5 分钟兼底）。
     */
    private static final long HEALTHY_RUN_MILLIS = 60_000;

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final FrpProcessRepository processRepository;
    private final FrpProfileRepository profileRepository;
    private final SettingService settingService;
    private final WorkspacePaths workspacePaths;
    private final ObjectMapper objectMapper;

    /** 启动前的端口互斥检查（frps 监听端口 + frpc 的 remotePort） */
    private final PortConflictChecker portConflictChecker;

    /** 用户手动停止过的档案登记：自启/心跳据此不自动拉起 */
    private final ManualStopRegistry manualStopRegistry;

    /** 实例 id → 进程句柄（自己启动的有 Process，接管的只有 ProcessHandle） */
    private final Map<Long, Entry> entries = new ConcurrentHashMap<>();

    /** 档案 id → 已自动重启次数（手动启动时清零） */
    private final Map<Long, Integer> restartCounts = new ConcurrentHashMap<>();

    /** 自动重启/启动恢复用的单线程调度器（守护线程，不阻止 JVM 退出） */
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "frp-auto-restart");
        thread.setDaemon(true);
        return thread;
    });

    private final boolean autoRestart;
    private final int maxRestarts;
    private final long restartDelaySeconds;
    private final boolean resumeOnStart;

    public FrpProcessManager(
            FrpProcessRepository processRepository,
            FrpProfileRepository profileRepository,
            SettingService settingService,
            WorkspacePaths workspacePaths,
            ObjectMapper objectMapper,
            PortConflictChecker portConflictChecker,
            ManualStopRegistry manualStopRegistry,
            @Value("${app.runtime.auto-restart:true}") boolean autoRestart,
            @Value("${app.runtime.max-restarts:5}") int maxRestarts,
            @Value("${app.runtime.restart-delay-seconds:5}") long restartDelaySeconds,
            @Value("${app.runtime.resume-on-start:true}") boolean resumeOnStart) {
        this.processRepository = processRepository;
        this.profileRepository = profileRepository;
        this.settingService = settingService;
        this.workspacePaths = workspacePaths;
        this.objectMapper = objectMapper;
        this.portConflictChecker = portConflictChecker;
        this.manualStopRegistry = manualStopRegistry;
        this.autoRestart = autoRestart;
        this.maxRestarts = Math.max(0, maxRestarts);
        this.restartDelaySeconds = Math.max(1, restartDelaySeconds);
        this.resumeOnStart = resumeOnStart;
    }

    // ==================== 查询 ====================

    /**
     * 运行总览：先同步一次真实存活状态（把已退出的记录收尾、把还活着的接管过来），
     * 再组装运行中列表与最近结束列表。
     */
    public RuntimeOverviewDTO overview() {
        syncRunning();
        final List<ProcessDTO> running = processRepository.findRunning().stream()
                .map(record -> toDTO(record, isAlive(record)))
                .collect(Collectors.toList());
        final List<ProcessDTO> recent = processRepository.findRecent(RECENT_LIMIT + running.size()).stream()
                .filter(record -> !ProcessStatus.RUNNING.name().equals(record.getStatus()))
                .limit(RECENT_LIMIT)
                .map(record -> toDTO(record, false))
                .collect(Collectors.toList());

        final Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("runningCount", running.size());
        stats.put("frpsCount", running.stream().filter(item -> ProfileInspector.ROLE_FRPS.equals(item.getRole())).count());
        stats.put("frpcCount", running.stream().filter(item -> ProfileInspector.ROLE_FRPC.equals(item.getRole())).count());
        return RuntimeOverviewDTO.builder()
                .running(running)
                .recent(recent)
                .cards(buildCards())
                .stats(stats)
                .build();
    }

    /**
     * 组装概览页的「配置运行」网格：每套档案一张卡，带上运行态与上次结果。
     * 一次把「在跑 / 能不能跑 / 上次为什么挂」都算好，前端点按钮就行。
     */
    private List<RunCardDTO> buildCards() {
        final Map<Long, FrpProcessRecord> runningByProfile = new LinkedHashMap<>();
        for (FrpProcessRecord record : processRepository.findRunning()) {
            runningByProfile.put(record.getProfileId(), record);
        }
        final Map<Long, FrpProcessRecord> lastByProfile = new LinkedHashMap<>();
        for (FrpProcessRecord record : processRepository.findRecent(RECENT_LIMIT * 4)) {
            lastByProfile.putIfAbsent(record.getProfileId(), record);
        }

        final List<RunCardDTO> cards = new ArrayList<>();
        for (FrpProfile profile : profileRepository.findAll()) {
            cards.add(buildCard(profile, runningByProfile.get(profile.getId()), lastByProfile.get(profile.getId())));
        }
        return cards;
    }

    /** 单个档案 → 卡片（运行态优先，其次上次结果） */
    private RunCardDTO buildCard(FrpProfile profile, FrpProcessRecord running, FrpProcessRecord last) {
        final Path config = profile.getConfigPath() == null || profile.getConfigPath().isEmpty()
                ? null
                : Paths.get(profile.getConfigPath());
        final boolean configExists = config != null && Files.isRegularFile(config);
        final String exePath = settingService.exePath(profile.getRole());
        final boolean exeReady = exePath != null && !exePath.isEmpty() && Files.isRegularFile(Paths.get(exePath));

        String hint = "";
        if (!exeReady) {
            hint = "还没有配置 " + profile.getRole() + " 程序路径";
        } else if (!configExists) {
            hint = "配置文件不存在，可能已被移走";
        }

        final boolean isRunning = running != null;
        final FrpProcessRecord shown = isRunning ? running : last;
        return RunCardDTO.builder()
                .profileId(profile.getId())
                .name(profile.getName())
                .role(profile.getRole())
                .configPath(profile.getConfigPath())
                .configExists(configExists)
                .exeReady(exeReady)
                .runnable(exeReady && configExists && !isRunning)
                .hint(isRunning ? "" : hint)
                .proxyCount(configExists ? countProxies(profile.getConfigPath()) : 0)
                .autoStart(profile.isAutoStart())
                .running(isRunning)
                .instanceId(isRunning ? running.getId() : 0L)
                .pid(isRunning ? running.getPid() : null)
                .uptime(isRunning ? formatUptime(Math.max(0, TimeUtils.nowMillis() - running.getStartedAt())) : "")
                .lastStatus(shown == null ? "" : shown.getStatus())
                .lastStatusLabel(shown == null ? "" : statusLabel(shown.getStatus()))
                .lastMessage(shown == null ? "" : shown.getMessage())
                .lastStartedAt(shown == null ? "" : TimeUtils.format(shown.getStartedAt()))
                .hasLog(shown != null && shown.getLogFile() != null && !shown.getLogFile().isEmpty())
                .logFile(shown == null ? "" : shown.getLogFile())
                .lastInstanceId(shown == null ? 0L : shown.getId())
                .build();
    }

    /** 运行中实例数量（概览统计用） */
    public int runningCount() {
        syncRunning();
        return processRepository.findRunning().size();
    }

    /**
     * 某角色的可运行档案清单：把「程序是否就绪、配置是否存在、是否已在运行」都算好给前端。
     * @param role frps / frpc；为空则返回两个角色
     */
    public List<CandidateDTO> candidates(String role) {
        syncRunning();
        final List<FrpProfile> profiles = role == null || role.trim().isEmpty()
                ? profileRepository.findAll()
                : profileRepository.findByRole(role.trim());
        return profiles.stream().map(this::toCandidate).collect(Collectors.toList());
    }

    /** 读实例日志尾部 */
    public String logTail(long instanceId, int lines) {
        final FrpProcessRecord record = processRepository.findById(instanceId)
                .orElseThrow(() -> BizException.badRequest("运行记录不存在"));
        final int limit = lines <= 0 ? 200 : Math.min(lines, 1000);
        return readTail(record.getLogFile() == null ? null : Paths.get(record.getLogFile()), limit);
    }

    // ==================== 启动 ====================

    /**
     * 启动一个档案。步骤：
     * 1) 校验档案/程序/配置 → 2) 防重复与端口冲突 → 3) 建日志文件并起进程
     * → 4) 落库记录 → 5) 静置观察，立刻退出则标记 FAILED，返回「结论 + 日志」结构体。
     *
     * @param profileId 配置档案 id
     */
    public synchronized StartResultDTO start(long profileId) {
        // 手动启动：清零自动重启计数（用户介入过，重新给满额度），并解除「手动停止」登记
        // （解除了心跳/自启才会重新守护它，否则用户手动跑起来后停掉又不会自动拉起）
        restartCounts.remove(profileId);
        manualStopRegistry.clear(profileId);
        return startInternal(profileId);
    }

    /** 实际启动流程（手动与自动重启共用；调用方需持有本对象锁） */
    private synchronized StartResultDTO startInternal(long profileId) {
        // 0) 先对齐真实存活状态：管理台重启过、或上次进程已死时，库里可能还留着 RUNNING，
        //    不先收尾会把「已经跑过的配置」误判成「正在运行」而拒绝重复运行
        syncRunning();

        // 1) 档案与运行要素
        final FrpProfile profile = profileRepository.findById(profileId)
                .orElseThrow(() -> BizException.badRequest("配置档案不存在"));
        final String role = profile.getRole();
        final String exePath = settingService.exePath(role);
        if (exePath == null || exePath.isEmpty()) {
            throw BizException.badRequest("还没有配置 " + role + " 程序路径，请先到「系统设置」里选择或上传");
        }
        final Path exe = Paths.get(exePath);
        if (!Files.isRegularFile(exe)) {
            throw BizException.badRequest("程序文件不存在：" + exePath);
        }
        final String configPath = profile.getConfigPath();
        if (configPath == null || configPath.isEmpty()) {
            throw BizException.badRequest("这套档案还没有配置文件");
        }
        final Path config = Paths.get(configPath);
        if (!Files.isRegularFile(config)) {
            throw BizException.badRequest("配置文件不存在：" + configPath);
        }

        // 2) 防重复启动 + 端口互斥预检（frps 监听端口 / frpc 的 remotePort）
        processRepository.findRunningByProfile(profileId).ifPresent(record -> {
            throw BizException.conflict("这套配置正在运行（PID " + record.getPid() + "），请先停止后再运行");
        });
        final String conflict = portConflictChecker.check(profile, config);
        if (conflict != null) {
            throw BizException.conflict(conflict);
        }

        // 3) 日志文件 + 起进程（工作目录设为配置文件所在目录，frp 的相对路径才有意义）
        final Path logFile = newLogFile(role, profileId);
        final ProcessBuilder builder = new ProcessBuilder(exe.toString(), "-c", config.toString());
        builder.directory(config.getParent() == null ? workspacePaths.root().toFile() : config.getParent().toFile());
        builder.redirectErrorStream(true);
        builder.redirectOutput(logFile.toFile());

        final FrpProcessRecord record = new FrpProcessRecord();
        record.setProfileId(profile.getId());
        record.setProfileName(profile.getName());
        record.setRole(role);
        record.setExePath(exePath);
        record.setConfigPath(configPath);
        record.setLogFile(logFile.toString());
        record.setStatus(ProcessStatus.RUNNING.name());
        record.setStartedAt(TimeUtils.nowMillis());
        record.setMessage("运行中");

        final Process process;
        final long recordId;
        try {
            process = builder.start();
            record.setPid(process.pid());
            recordId = processRepository.insert(record);
            entries.put(recordId, new Entry(process, process.toHandle()));
        } catch (IOException ex) {
            log.error("启动 {} 失败: {}", role, ex.getMessage(), ex);
            record.setStatus(ProcessStatus.FAILED.name());
            record.setStoppedAt(TimeUtils.nowMillis());
            record.setMessage("启动失败：" + ex.getMessage());
            processRepository.insert(record);
            throw BizException.badRequest(buildStartFailureHint(ex, logFile));
        }
        process.onExit().thenAccept(exited -> onExit(recordId, exited));
        log.info("{} 已启动: 档案={}, pid={}, 配置={}", role, profile.getName(), process.pid(), configPath);

        // 5) 静置观察：配置错/端口占用时 frp 会立即退出
        try {
            if (process.waitFor(SETTLE_MILLIS, TimeUnit.MILLISECONDS)) {
                final int exitCode = process.exitValue();
                entries.remove(recordId);
                final String tail = readTail(logFile, 40);
                final String reason = diagnose(tail);
                final String failed = "启动后立即退出（exit code " + exitCode + "）"
                        + (reason.isEmpty() ? "" : "：" + reason);
                processRepository.updateStatus(recordId, ProcessStatus.FAILED, exitCode,
                        TimeUtils.nowMillis(), failed);
                // 不抛异常：这次失败已经产生了运行记录，前端要靠 instanceId 打开完整日志
                return StartResultDTO.builder()
                        .started(false)
                        .instanceId(recordId)
                        .profileId(profile.getId())
                        .profileName(profile.getName())
                        .role(role)
                        .pid(process.pid())
                        .message(failed)
                        .logTail(tail)
                        .logFile(logFile.toString())
                        .build();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }

        return StartResultDTO.builder()
                .started(true)
                .instanceId(recordId)
                .profileId(profile.getId())
                .profileName(profile.getName())
                .role(role)
                .pid(process.pid())
                .message("已启动：" + profile.getName() + "（PID " + process.pid() + "）")
                .logFile(logFile.toString())
                .build();
    }

    // ==================== 停止 ====================

    /**
     * 停止一个实例：先标记 STOPPED（防止 onExit 把状态改成「退出」），再优雅停止，超时强杀。
     *
     * @param instanceId 实例 id
     * @param force      true = 直接强杀
     */
    public synchronized ProcessDTO stop(long instanceId, boolean force) {
        final FrpProcessRecord record = processRepository.findById(instanceId)
                .orElseThrow(() -> BizException.badRequest("运行记录不存在"));
        if (!ProcessStatus.RUNNING.name().equals(record.getStatus())) {
            return toDTO(record, false);
        }

        // 用户手动停止：登记下来，本次管理台运行期间心跳不再自动拉起（用户手动运行会解除）
        manualStopRegistry.markStopped(record.getProfileId());

        final ProcessHandle handle = resolveHandle(record);
        processRepository.updateStatus(instanceId, ProcessStatus.STOPPED, null,
                TimeUtils.nowMillis(), force ? "已强制停止" : "已手动停止");
        entries.remove(instanceId);

        if (handle == null || !handle.isAlive()) {
            processRepository.updateStatus(instanceId, ProcessStatus.STOPPED, null,
                    TimeUtils.nowMillis(), "进程已不存在，记录已收尾");
            return toDTO(processRepository.findById(instanceId).orElse(record), false);
        }
        if (force) {
            handle.destroyForcibly();
        } else {
            handle.destroy();
            if (!waitDead(handle, STOP_WAIT_MILLIS)) {
                log.warn("优雅停止超时，强制结束 pid={}", record.getPid());
                handle.destroyForcibly();
                waitDead(handle, KILL_WAIT_MILLIS);
            }
        }
        log.info("已停止 {} 实例 {}（档案 {}，pid {}）", record.getRole(), instanceId,
                record.getProfileName(), record.getPid());
        return toDTO(processRepository.findById(instanceId).orElse(record), false);
    }

    /** 停止全部运行中的实例，返回停止数量 */
    public synchronized int stopAll() {
        int count = 0;
        for (FrpProcessRecord record : processRepository.findRunning()) {
            try {
                stop(record.getId(), false);
                count++;
            } catch (RuntimeException ex) {
                log.warn("停止实例 {} 失败: {}", record.getId(), ex.getMessage());
            }
        }
        return count;
    }

    // ==================== 内部：接管与状态同步 ====================

    /**
     * 同步真实存活状态（公开入口）：自启/心跳每轮开始前先调一次，
     * 把库里残留的 RUNNING（进程已死）收尾、把还活着的接管，避免误判「已在运行」。
     */
    public synchronized void syncStatus() {
        syncRunning();
    }

    /**
     * 同步真实存活状态：
     * 1) 库里有 RUNNING 但内存没句柄 = 管理台重启过 → 按 PID 校验，活着就接管，否则收尾为 EXITED；
     * 2) 内存有句柄但进程已死 → 收尾为 EXITED（正常情况 onExit 已处理）。
     */
    private void syncRunning() {
        for (FrpProcessRecord record : processRepository.findRunning()) {
            final Entry entry = entries.get(record.getId());
            if (entry != null) {
                if (!entry.handle().isAlive()) {
                    entries.remove(record.getId());
                    processRepository.updateStatus(record.getId(), ProcessStatus.EXITED, null,
                            TimeUtils.nowMillis(), "进程已退出");
                }
                continue;
            }
            final ProcessHandle adopted = adopt(record);
            if (adopted == null) {
                processRepository.updateStatus(record.getId(), ProcessStatus.EXITED, null,
                        TimeUtils.nowMillis(), "管理台重启后未找到该进程（可能已被停止或已退出）");
            } else {
                entries.put(record.getId(), new Entry(null, adopted));
                log.info("已接管运行中的进程: 档案={}, pid={}", record.getProfileName(), record.getPid());
            }
        }
    }

    /** 按 pid + 程序路径校验进程是否是这条记录对应的 frp 进程 */
    private ProcessHandle adopt(FrpProcessRecord record) {
        if (record.getPid() == null) {
            return null;
        }
        final Optional<ProcessHandle> found = ProcessHandle.of(record.getPid());
        if (!found.isPresent() || !found.get().isAlive()) {
            return null;
        }
        final ProcessHandle handle = found.get();
        final Optional<String> command = handle.info().command();
        if (!command.isPresent() || record.getExePath() == null) {
            return handle;
        }
        return samePath(command.get(), record.getExePath()) ? handle : null;
    }

    /**
     * 进程退出回调：只把仍是 RUNNING 的记录收尾，避免覆盖用户停止的结果。
     * 收尾后按 RestartPolicy 决定是否安排自动重启（用户停止的不会被重启，因为状态已不是 RUNNING）。
     */
    private void onExit(long instanceId, Process process) {
        entries.remove(instanceId);
        try {
            final Optional<FrpProcessRecord> current = processRepository.findById(instanceId);
            if (!current.isPresent() || !ProcessStatus.RUNNING.name().equals(current.get().getStatus())) {
                return;
            }
            final FrpProcessRecord record = current.get();
            // 稳定运行过（超过 HEALTHY_RUN_MILLIS）再崩溃：把重启额度重新给满
            if (TimeUtils.nowMillis() - record.getStartedAt() >= HEALTHY_RUN_MILLIS) {
                restartCounts.remove(record.getProfileId());
            }
            final Integer exitCode = process.isAlive() ? null : process.exitValue();
            final String codeText = exitCode == null ? "未知" : String.valueOf(exitCode);
            final long now = TimeUtils.nowMillis();
            // 先收尾再判定重启：scheduleAutoRestart 会查「该档案是否还有运行中的实例」，
            // 若不先把自己标成 EXITED，就会把自己误判成“已有实例在跑”从而永不重启
            processRepository.updateStatus(instanceId, ProcessStatus.EXITED, exitCode, now,
                    "进程已退出（exit code " + codeText + "）");
            final boolean willRestart = scheduleAutoRestart(record);
            if (willRestart) {
                processRepository.updateStatus(instanceId, ProcessStatus.EXITED, exitCode, now,
                        "进程异常退出（exit code " + codeText + "），" + restartDelaySeconds
                                + " 秒后自动重启（第 " + restartCounts.getOrDefault(record.getProfileId(), 1) + " 次）");
            }
            log.info("实例 {} 已退出，exit code={}，自动重启={}", instanceId, exitCode, willRestart);
        } catch (RuntimeException ex) {
            log.warn("更新实例 {} 退出状态失败: {}", instanceId, ex.getMessage());
        }
    }

    /**
     * 判定并安排自动重启（不阻塞退出回调）。
     * @return 是否已安排重启
     */
    private boolean scheduleAutoRestart(FrpProcessRecord record) {
        final long profileId = record.getProfileId();
        final int used = restartCounts.getOrDefault(profileId, 0);
        final boolean profileExists = profileRepository.findById(profileId).isPresent();
        final boolean alreadyRunning = processRepository.findRunningByProfile(profileId).isPresent();
        if (!RestartPolicy.shouldRestart(autoRestart, used, maxRestarts, false, profileExists, alreadyRunning)) {
            return false;
        }
        restartCounts.put(profileId, used + 1);
        log.warn("{}（档案 {}）异常退出，{} 秒后第 {} 次自动重启",
                record.getRole(), record.getProfileName(), restartDelaySeconds, used + 1);
        scheduler.schedule(() -> startAuto(profileId), restartDelaySeconds, TimeUnit.SECONDS);
        return true;
    }

    /**
     * 自动启动（自启/心跳/崩溃重启共用）：失败只记日志，不抛异常。
     *
     * 为什么不直接调 {@link #start(long)}：那是手动入口，会清零重启计数并解除「手动停止」登记；
     * 自动路径不能改这两份状态，否则崩溃计数与用户停止意愿都会被打乱。
     *
     * @param profileId 档案 id
     * @return 是否启动成功
     */
    public boolean startAuto(long profileId) {
        try {
            final StartResultDTO result = startInternal(profileId);
            if (result.isStarted()) {
                log.info("自动启动成功：{}（PID {}）", result.getProfileName(), result.getPid());
                return true;
            }
            log.warn("自动启动失败：{} — {}", result.getProfileName(), result.getMessage());
            return false;
        } catch (RuntimeException ex) {
            log.warn("自动启动异常（档案 {}）：{}", profileId, ex.getMessage());
            return false;
        }
    }

    /**
     * 启动恢复：管理台重启后，库里仍标着 RUNNING 的记录分两种情况——
     * 1) 进程还活着：接管（后续可正常停止）；
     * 2) 进程已不在：收尾为「已退出」，并按 `app.runtime.resume-on-start` 决定是否重新拉起。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        try {
            final List<FrpProcessRecord> running = processRepository.findRunning();
            if (running.isEmpty()) {
                return;
            }
            for (FrpProcessRecord record : running) {
                final ProcessHandle adopted = adopt(record);
                if (adopted != null) {
                    entries.put(record.getId(), new Entry(null, adopted));
                    log.info("启动接管运行中的进程: 档案={}, pid={}", record.getProfileName(), record.getPid());
                    continue;
                }
                processRepository.updateStatus(record.getId(), ProcessStatus.EXITED, null,
                        TimeUtils.nowMillis(), "管理台启动时未找到该进程");
                if (!resumeOnStart) {
                    continue;
                }
                if (profileRepository.findById(record.getProfileId()).isPresent()) {
                    log.info("启动恢复：重新拉起档案 {}", record.getProfileName());
                    scheduler.schedule(() -> startAuto(record.getProfileId()), 2, TimeUnit.SECONDS);
                }
            }
        } catch (RuntimeException ex) {
            log.warn("启动恢复失败: {}", ex.getMessage());
        }
    }

    /** 应用关闭：只停调度器，不杀 frp 进程（管理台退出不该影响业务隧道） */
    @Override
    public void destroy() {
        scheduler.shutdownNow();
    }

    /** 取实例对应的进程句柄：优先内存，其次按 pid 重新打开 */
    private ProcessHandle resolveHandle(FrpProcessRecord record) {
        final Entry entry = entries.get(record.getId());
        if (entry != null) {
            return entry.handle();
        }
        if (record.getPid() == null) {
            return null;
        }
        return ProcessHandle.of(record.getPid()).filter(ProcessHandle::isAlive).orElse(null);
    }

    // ==================== 内部：校验与工具 ====================

    // 端口互斥预检已抽到 PortConflictChecker（frps 监听端口 + frpc 的 remotePort），
    // 这里只负责「防重复启动」这类与进程直接相关的检查。

    /**
     * 数一套配置里有多少个代理（frpc 才有意义）。
     * 多套 frpc 并行后「当前代理」不再是全局概念，所以条数挂在每张配置卡上。
     */
    private int countProxies(String path) {
        if (path == null || path.isEmpty()) {
            return 0;
        }
        try {
            final Path config = Paths.get(path);
            if (!Files.isRegularFile(config)) {
                return 0;
            }
            final String text = new String(Files.readAllBytes(config), StandardCharsets.UTF_8);
            final String fileName = config.getFileName().toString().toLowerCase();
            if (fileName.endsWith(".json")) {
                final Map<String, Object> parsed = objectMapper.readValue(
                        text, new TypeReference<LinkedHashMap<String, Object>>() {});
                final Object proxies = parsed.get("proxies");
                return proxies instanceof List ? ((List<?>) proxies).size() : 0;
            }
            return TomlLite.parse(text).arrayTables("proxies").size();
        } catch (IOException | RuntimeException ex) {
            return 0;
        }
    }

    /** 生成日志文件路径，并清理该档案过旧的日志 */
    private Path newLogFile(String role, long profileId) {
        final Path logsDir = workspacePaths.logsDir();
        try {
            Files.createDirectories(logsDir);
        } catch (IOException ex) {
            throw BizException.badRequest("无法创建日志目录：" + ex.getMessage());
        }
        final String prefix = role + "-" + profileId + "-";
        trimLogs(logsDir, prefix);
        return logsDir.resolve(prefix + LocalDateTime.now().format(STAMP) + ".log");
    }

    /** 只保留最近 KEEP_LOG_FILES 份同档案日志 */
    private void trimLogs(Path logsDir, String prefix) {
        try (Stream<Path> stream = Files.list(logsDir)) {
            final List<Path> files = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(prefix))
                    .sorted(Comparator.comparingLong(this::lastModified).reversed())
                    .collect(Collectors.toList());
            for (int i = KEEP_LOG_FILES; i < files.size(); i++) {
                Files.deleteIfExists(files.get(i));
            }
        } catch (IOException ex) {
            log.warn("清理旧日志失败: {}", ex.getMessage());
        }
    }

    /** 文件修改时间，取不到按 0 */
    private long lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    /** 读日志尾部若干行（超过上限时只读后半段；已去掉 ANSI 颜色码） */
    private String readTail(Path file, int lines) {
        if (file == null || !Files.isRegularFile(file)) {
            return "";
        }
        try {
            if (Files.size(file) > LOG_READ_LIMIT) {
                return "（日志文件较大，请直接用编辑器打开：" + file + "）";
            }
            final List<String> all = Files.readAllLines(file, StandardCharsets.UTF_8);
            final int from = Math.max(0, all.size() - lines);
            return stripAnsi(String.join(System.lineSeparator(), all.subList(from, all.size()))).trim();
        } catch (IOException ex) {
            return "（读取日志失败：" + ex.getMessage() + "）";
        }
    }

    /**
     * frp 日志带终端颜色码（\u001b[1;34m 等），在网页里会变成乱码，所以读取时统一去掉。
     * 只处理读取，磁盘上的日志保持原样（用终端看仍然有色）。
     */
    private String stripAnsi(String text) {
        return text == null ? "" : text.replaceAll("\u001B\\[[0-9;?]*[A-Za-z]", "");
    }

    /** 把常见 frp 启动错误翻译成「该改什么」，识别不出返回空串 */
    private String diagnose(String tail) {
        if (tail == null || tail.isEmpty()) {
            return "";
        }
        final String text = tail.toLowerCase();
        if (text.contains("unknown field \"remark\"") || text.contains("unknown field 'remark'")) {
            // 管理台早期版本会把代理备注写进配置文件，frp 严格解析直接报未知字段
            return "配置里有 frp 不认识的代理备注字段 remark：在档案里点「编辑」再保存一次会自动清理；"
                    + "本地文件来源的请手动删掉 proxies / visitors 里的 remark 行";
        }
        if (text.contains("token in login doesn't match")) {
            return "客户端与服务端的鉴权 token 不一致：请把这份 frpc 配置的 auth.token 改成与 frps 配置里的一致";
        }
        if (text.contains("permission denied")) {
            return "权限不足：Linux/macOS 上需要 chmod +x 程序文件；绑定 1024 以下端口需要管理员权限";
        }
        if (text.contains("address already in use") || text.contains("only one usage of each socket")
                || text.contains("bind: ")) {
            return "端口已被占用：换一个端口，或先停掉占用该端口的程序";
        }
        if (text.contains("connection refused")) {
            return "连不上服务端：确认 frps 已启动、serverAddr/serverPort 正确、防火墙已放行";
        }
        if (text.contains("no such host") || text.contains("server misbehaving")
                || text.contains("name resolution")) {
            return "域名解析失败：检查 serverAddr 是否写错";
        }
        if (text.contains("i/o timeout") || text.contains("deadline exceeded")) {
            return "连接超时：网络不通，或服务端没有响应";
        }
        if (text.contains("no such file") || text.contains("cannot find")) {
            return "文件找不到：检查配置里引用的证书/文件路径是否存在";
        }
        return "";
    }

    /** 启动失败时的可执行建议：Unix 上最常见的是缺少执行位 */
    private String buildStartFailureHint(IOException ex, Path logFile) {
        final String message = ex.getMessage() == null ? "" : ex.getMessage();
        final String hint = message.contains("Permission denied") || message.contains("error=13")
                ? "；在 Linux/macOS 上需要用 chmod +x 给程序加执行权限"
                : "；请确认程序文件完整、没有被安全软件拦截";
        return "启动 " + logFile.getFileName() + " 失败：" + message + hint;
    }

    /** 路径比较：Windows 忽略大小写 */
    private boolean samePath(String left, String right) {
        try {
            final String a = Paths.get(left).toAbsolutePath().normalize().toString();
            final String b = Paths.get(right).toAbsolutePath().normalize().toString();
            return PlatformSupport.isCaseInsensitivePath() ? a.equalsIgnoreCase(b) : a.equals(b);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** 等待进程消失 */
    private boolean waitDead(ProcessHandle handle, long millis) {
        final long deadline = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < deadline) {
            if (!handle.isAlive()) {
                return true;
            }
            try {
                Thread.sleep(120);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return !handle.isAlive();
            }
        }
        return !handle.isAlive();
    }

    /** 记录是否真的还在跑 */
    private boolean isAlive(FrpProcessRecord record) {
        final Entry entry = entries.get(record.getId());
        if (entry != null) {
            return entry.handle().isAlive();
        }
        return adopt(record) != null;
    }

    // ==================== 内部：DTO 组装 ====================

    /** 档案 → 候选（含可运行判定） */    private CandidateDTO toCandidate(FrpProfile profile) {
        final Path config = profile.getConfigPath() == null ? null : Paths.get(profile.getConfigPath());
        final boolean configExists = config != null && Files.isRegularFile(config);
        final String exePath = settingService.exePath(profile.getRole());
        final boolean exeReady = exePath != null && !exePath.isEmpty() && Files.isRegularFile(Paths.get(exePath));
        final Optional<FrpProcessRecord> running = processRepository.findRunningByProfile(profile.getId());

        String hint = "";
        boolean runnable = true;
        if (!exeReady) {
            hint = "还没有配置 " + profile.getRole() + " 程序路径";
            runnable = false;
        } else if (!configExists) {
            hint = "配置文件不存在，可能已被移走";
            runnable = false;
        } else if (running.isPresent()) {
            hint = "已在运行（PID " + running.get().getPid() + "）";
            runnable = false;
        }

        return CandidateDTO.builder()
                .profileId(profile.getId())
                .name(profile.getName())
                .role(profile.getRole())
                .configPath(profile.getConfigPath())
                .configExists(configExists)
                .exeReady(exeReady)
                .running(running.isPresent())
                .instanceId(running.map(FrpProcessRecord::getId).orElse(0L))
                .pid(running.map(FrpProcessRecord::getPid).orElse(null))
                .runnable(runnable)
                .hint(hint)
                .build();
    }

    /** 记录 → 前端视图 */
    private ProcessDTO toDTO(FrpProcessRecord record, boolean alive) {
        final long endAt = record.getStoppedAt() == null ? TimeUtils.nowMillis() : record.getStoppedAt();
        return ProcessDTO.builder()
                .id(record.getId())
                .profileId(record.getProfileId())
                .profileName(record.getProfileName())
                .role(record.getRole())
                .exePath(record.getExePath())
                .configPath(record.getConfigPath())
                .pid(record.getPid())
                .status(record.getStatus())
                .statusLabel(statusLabel(record.getStatus()))
                .exitCode(record.getExitCode())
                .logFile(record.getLogFile())
                .startedAt(TimeUtils.format(record.getStartedAt()))
                .stoppedAt(record.getStoppedAt() == null ? "" : TimeUtils.format(record.getStoppedAt()))
                .uptime(formatUptime(Math.max(0, endAt - record.getStartedAt())))
                .message(record.getMessage())
                .alive(alive)
                .build();
    }

    /** 状态中文名 */
    private String statusLabel(String status) {
        if (ProcessStatus.RUNNING.name().equals(status)) {
            return "运行中";
        }
        if (ProcessStatus.STOPPED.name().equals(status)) {
            return "已停止";
        }
        if (ProcessStatus.EXITED.name().equals(status)) {
            return "已退出";
        }
        return "启动失败";
    }

    /** 毫秒 → 「1 小时 12 分钟」这种可读时长 */
    private String formatUptime(long millis) {
        final long totalSeconds = millis / 1000;
        final long days = totalSeconds / 86400;
        final long hours = (totalSeconds % 86400) / 3600;
        final long minutes = (totalSeconds % 3600) / 60;
        final long seconds = totalSeconds % 60;
        if (days > 0) {
            return days + " 天 " + hours + " 小时";
        }
        if (hours > 0) {
            return hours + " 小时 " + minutes + " 分钟";
        }
        if (minutes > 0) {
            return minutes + " 分钟 " + seconds + " 秒";
        }
        return seconds + " 秒";
    }

    /** 内存里的进程句柄条目；接管的进程没有 Process 对象 */
    private static final class Entry {

        private final Process process;

        private final ProcessHandle handle;

        Entry(Process process, ProcessHandle handle) {
            this.process = process;
            this.handle = handle;
        }

        ProcessHandle handle() {
            return process != null && process.isAlive() ? process.toHandle() : handle;
        }
    }
}
