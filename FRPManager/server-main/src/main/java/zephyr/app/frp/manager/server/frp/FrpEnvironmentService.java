package zephyr.app.frp.manager.server.frp;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import zephyr.app.frp.manager.common.util.TimeUtils;
import zephyr.app.frp.manager.common.util.WorkspacePaths;
import zephyr.app.frp.manager.server.dto.dashboard.ComponentStatusDTO;
import zephyr.app.frp.manager.server.dto.dashboard.DashboardOverviewDTO;
import zephyr.app.frp.manager.server.dto.runtime.RunCardDTO;
import zephyr.app.frp.manager.server.dto.runtime.RuntimeOverviewDTO;
import zephyr.app.frp.manager.server.runtime.FrpProcessManager;
import zephyr.app.frp.manager.server.service.SettingService;

/**
 * 概览数据装配：程序（系统设置）+ 配置运行卡片（FrpProcessManager）+ 统计 + 系统信息。
 *
 * 为什么不再有「当前启用档案」：
 * 早期设计是「一套管理台只跟一份配置」，所以有 active 的概念。现在同一角色可以并行跑多套配置，
 * 概览展示的是**所有配置的运行情况**（runtime.cards），因此：
 * 1) 组件状态只保留「程序是否就绪 + 是否有实例在跑」；
 * 2) 统计口径改为「配置套数 / 运行中实例数 / 代理条目合计」。
 *
 * @author BREEZE
 */
@Service
public class FrpEnvironmentService {

    private static final String APP_VERSION = "0.1.0";

    private final SettingService settingService;
    private final FrpProcessManager processManager;
    private final WorkspacePaths workspacePaths;

    public FrpEnvironmentService(
            SettingService settingService,
            FrpProcessManager processManager,
            WorkspacePaths workspacePaths) {
        this.settingService = settingService;
        this.processManager = processManager;
        this.workspacePaths = workspacePaths;
    }

    /** 汇总概览数据（前端主页一次性取全，含多进程运行实例） */
    public DashboardOverviewDTO overview() {
        final RuntimeOverviewDTO runtime = processManager.overview();
        final List<RunCardDTO> cards = runtime.getCards();
        return DashboardOverviewDTO.builder()
                .frpDir(workspacePaths.root().toString())
                .frps(buildComponent(ProfileInspector.ROLE_FRPS, cards))
                .frpc(buildComponent(ProfileInspector.ROLE_FRPC, cards))
                .stats(buildStats(cards, runtime))
                .runtime(runtime)
                .system(buildSystem())
                .build();
    }

    /**
     * 单角色组件状态：只描述「程序是否就绪 + 该角色有没有实例在跑」，
     * 具体哪套配置在跑由 runtime.cards 表达（可能同时有多套）。
     */
    private ComponentStatusDTO buildComponent(String role, List<RunCardDTO> cards) {
        final String exePath = settingService.exePath(role);
        final boolean exeExists = !exePath.isEmpty() && Files.isRegularFile(Paths.get(exePath));
        final List<RunCardDTO> roleCards = cards.stream()
                .filter(card -> role.equals(card.getRole()))
                .collect(Collectors.toList());
        final RunCardDTO running = roleCards.stream()
                .filter(RunCardDTO::isRunning)
                .findFirst()
                .orElse(null);

        final Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("profileCount", roleCards.size());
        detail.put("runningCount", roleCards.stream().filter(RunCardDTO::isRunning).count());

        return ComponentStatusDTO.builder()
                .role(role)
                .exePath(exePath.isEmpty() ? null : exePath)
                .exeExists(exeExists)
                .running(running != null)
                .pid(running == null ? null : running.getPid())
                .detail(detail)
                .warnings(java.util.Collections.emptyList())
                .build();
    }

    /** 统计数字：两端配置套数、代理条目合计、运行中实例数（多进程合计） */
    private Map<String, Object> buildStats(List<RunCardDTO> cards, RuntimeOverviewDTO runtime) {
        final long frpsCount = countByRole(cards, ProfileInspector.ROLE_FRPS);
        final long frpcCount = countByRole(cards, ProfileInspector.ROLE_FRPC);
        final long frpsRunning = countRunning(cards, ProfileInspector.ROLE_FRPS);
        final long frpcRunning = countRunning(cards, ProfileInspector.ROLE_FRPC);

        final Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("serverCount", frpsCount);
        stats.put("clientCount", frpcCount);
        stats.put("proxyCount", sumProxies(cards));
        stats.put("runningCount", runtime == null ? 0 : runtime.getRunning().size());
        stats.put("profileCount", cards.size());
        // 供概览横幅按角色展示配置总数/运行数
        stats.put("frpsProfileCount", frpsCount);
        stats.put("frpcProfileCount", frpcCount);
        stats.put("frpsRunning", frpsRunning);
        stats.put("frpcRunning", frpcRunning);
        return stats;
    }

    private long countByRole(List<RunCardDTO> cards, String role) {
        return cards.stream().filter(card -> role.equals(card.getRole())).count();
    }

    private long countRunning(List<RunCardDTO> cards, String role) {
        return cards.stream().filter(card -> role.equals(card.getRole()) && card.isRunning()).count();
    }

    /** 代理条目合计：所有 frpc 卡片的代理数之和 */
    private int sumProxies(List<RunCardDTO> cards) {
        return cards.stream()
                .filter(card -> ProfileInspector.ROLE_FRPC.equals(card.getRole()))
                .mapToInt(RunCardDTO::getProxyCount)
                .sum();
    }

    /** 系统信息：部署环境排障时常用 */
    private Map<String, Object> buildSystem() {
        final Map<String, Object> system = new LinkedHashMap<>();
        system.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " (" + System.getProperty("os.arch") + ")");
        system.put("javaVersion", System.getProperty("java.version"));
        system.put("appVersion", APP_VERSION);
        system.put("serverTime", TimeUtils.format(TimeUtils.nowMillis()));
        return system;
    }
}
