package zephyr.app.frp.manager.server.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.server.dto.monitor.FrpsInstanceDTO;
import zephyr.app.frp.manager.server.dto.monitor.MonitorOverviewDTO;
import zephyr.app.frp.manager.server.dto.monitor.ProxyStatDTO;
import zephyr.app.frp.manager.server.dto.monitor.TrafficTrendDTO;
import zephyr.app.frp.manager.server.entity.FrpProcessRecord;
import zephyr.app.frp.manager.server.entity.FrpProfile;
import zephyr.app.frp.manager.server.entity.FrpRemotePanel;
import zephyr.app.frp.manager.server.frp.ProfileInspector;
import zephyr.app.frp.manager.server.frp.admin.AdminApiException;
import zephyr.app.frp.manager.server.frp.admin.AdminEndpoint;
import zephyr.app.frp.manager.server.frp.admin.AdminEndpointProbe;
import zephyr.app.frp.manager.server.frp.admin.AdminEndpointResolver;
import zephyr.app.frp.manager.server.frp.admin.FrpAdminClient;
import zephyr.app.frp.manager.server.repository.FrpProcessRepository;
import zephyr.app.frp.manager.server.repository.FrpProfileRepository;

/**
 * 运行监控：把 frps 面板（webServer）的数据读出来给页面用（只读）。
 *
 * 为什么不落库、不做采样：frp 面板本身只提供「今日累计流量 + 当前连接数」，
 * 日流量历史由 /api/traffic/{name} 提供，已经够画趋势；自己采样要额外维护表、
 * 定时任务和清理策略，收益不成比例。真需要历史曲线时再加（见 ARCHITECTURE 的未来项）。
 *
 * 监控目标有两种（frps 不一定跑在管理台这台机器上）：
 * 1) LOCAL  —— 本机正在运行的 frps 实例：frp_process → 档案配置（webServer 段）→ 面板 API；
 * 2) REMOTE —— 用户配置的远程端（服务器 / docker 里的 frps）：直接用配置好的地址+账号打面板 API。
 *
 * 任一步断掉都返回 available=false + 一句可执行的原因，不让页面白屏。
 *
 * @author BREEZE
 */
@Service
public class MonitorService {

    private static final Logger log = LoggerFactory.getLogger(MonitorService.class);

    /** 监控目标：本机运行中的 frps 实例 */
    private static final String KIND_LOCAL = "LOCAL";

    /** 监控目标：已配置的远程 frps 面板 */
    private static final String KIND_REMOTE = "REMOTE";

    private final FrpProcessRepository processRepository;
    private final FrpProfileRepository profileRepository;
    private final AdminEndpointResolver endpointResolver;
    private final FrpAdminClient adminClient;
    private final RemotePanelService remotePanelService;

    public MonitorService(
            FrpProcessRepository processRepository,
            FrpProfileRepository profileRepository,
            AdminEndpointResolver endpointResolver,
            FrpAdminClient adminClient,
            RemotePanelService remotePanelService) {
        this.processRepository = processRepository;
        this.profileRepository = profileRepository;
        this.endpointResolver = endpointResolver;
        this.adminClient = adminClient;
        this.remotePanelService = remotePanelService;
    }

    /**
     * 监控总览。
     * 1) 列出可选目标（本机运行中的 frps 实例 + 已配置的远程端）供前端切换；
     * 2) 按 remoteId / profileId 选中目标（都不传则优先本机实例，其次第一个远程端）；
     * 3) 解析面板端点 → 拉 serverinfo + 各类型代理状态 → 组装统计。
     */
    public MonitorOverviewDTO overview(Long profileId, Long remoteId) {
        final List<FrpsInstanceDTO> instances = instances();
        final Target target = resolveTarget(instances, profileId, remoteId);

        if (target == null) {
            return unavailable(instances, instances.isEmpty()
                    ? "当前没有运行中的 frps 实例，也没有配置远程端。"
                            + "可以启动一套服务端配置，或在「远程端」里填上服务器上的 frps 面板地址。"
                    : "未找到指定的监控目标，可能已停止或被删除。");
        }
        if (target.endpoint == null) {
            return unavailableFor(instances, target, target.reason);
        }

        final Map<String, Object> server;
        try {
            server = adminClient.serverInfo(target.endpoint);
        } catch (AdminApiException ex) {
            log.debug("读取 frps 面板信息失败: {}", ex.getMessage());
            return unavailableFor(instances, target, ex.getMessage());
        }

        final List<ProxyStatDTO> proxies = collectProxies(target.endpoint);
        return MonitorOverviewDTO.builder()
                .available(true)
                .hint("")
                .kind(target.kind)
                .profileId(target.profileId)
                .remoteId(target.remoteId)
                .profileName(target.name)
                .panelUrl(target.endpoint.displayUrl())
                .instances(instances)
                .server(server)
                .proxies(proxies)
                .stats(buildStats(proxies))
                .build();
    }

    /**
     * 单个代理的日流量趋势（前端点某一行时再取，避免总览一次打十几次面板）。
     * 必须带上目标：远程端与本地实例的面板不是同一个，取错了会拿不到数据。
     */
    public TrafficTrendDTO traffic(String name, Long profileId, Long remoteId) {
        if (name == null || name.trim().isEmpty()) {
            throw BizException.badRequest("缺少代理名称");
        }
        final Target target = resolveTarget(instances(), profileId, remoteId);
        if (target == null) {
            throw BizException.badRequest("未找到监控目标（可能已停止或被删除）");
        }
        if (target.endpoint == null) {
            throw BizException.badRequest(target.reason);
        }
        try {
            return adminClient.traffic(target.endpoint, name.trim());
        } catch (AdminApiException ex) {
            throw BizException.badRequest(ex.getMessage());
        }
    }

    /* ==================== 目标解析 ==================== */

    /**
     * 选中监控目标：
     * 1) 指定 remoteId → 远程端（地址来自远程端配置，不看本地档案）；
     * 2) 指定 profileId → 本机运行实例；
     * 3) 都没指定 → 优先第一个本机实例，其次第一个远程端。
     * 返回 null 表示目标已经不存在（实例停了 / 远程端被删）。
     */
    private Target resolveTarget(List<FrpsInstanceDTO> instances, Long profileId, Long remoteId) {
        if (remoteId != null) {
            return remoteTarget(remoteId);
        }
        if (profileId != null) {
            return localTarget(profileId);
        }
        for (FrpsInstanceDTO instance : instances) {
            final Target target = KIND_REMOTE.equals(instance.getKind())
                    ? remoteTarget(instance.getRemoteId())
                    : localTarget(instance.getProfileId());
            if (target != null) {
                return target;
            }
        }
        return null;
    }

    /** 本机运行实例：面板端点在它的档案配置里（webServer 段） */
    private Target localTarget(Long profileId) {
        if (profileId == null) {
            return null;
        }
        final FrpProfile profile = profileRepository.findById(profileId).orElse(null);
        if (profile == null) {
            return null;
        }
        final Target target = new Target(KIND_LOCAL, profile.getId(), null, profile.getName());
        final AdminEndpointProbe probe = endpointResolver.resolve(profile);
        if (!probe.isAvailable()) {
            target.reason = probe.getReason();
        } else {
            target.endpoint = probe.getEndpoint();
        }
        return target;
    }

    /** 远程端：面板端点直接用远程端里配置的地址与账号 */
    private Target remoteTarget(Long remoteId) {
        final FrpRemotePanel panel = remotePanelService.find(remoteId).orElse(null);
        if (panel == null) {
            return null;
        }
        final Target target = new Target(KIND_REMOTE, null, panel.getId(), panel.getName());
        target.endpoint = remotePanelService.endpointOf(panel);
        return target;
    }

    /** 切换下拉的选项：本机运行中的实例在前，远程端在后 */
    private List<FrpsInstanceDTO> instances() {
        final List<FrpsInstanceDTO> instances = new ArrayList<>(runningFrpsInstances());
        instances.addAll(remoteInstances());
        return instances;
    }

    /** 运行中的 frps 实例列表（按启动时间倒序，最近的在前） */
    private List<FrpsInstanceDTO> runningFrpsInstances() {
        return processRepository.findRunning().stream()
                .filter(record -> ProfileInspector.ROLE_FRPS.equals(record.getRole()))
                .sorted(Comparator.comparingLong(FrpProcessRecord::getStartedAt).reversed())
                .map(record -> FrpsInstanceDTO.builder()
                        .kind(KIND_LOCAL)
                        .profileId(record.getProfileId())
                        .profileName(record.getProfileName())
                        .instanceId(record.getId())
                        .pid(record.getPid())
                        .build())
                .collect(Collectors.toList());
    }

    /** 已配置的远程端（名称 + 面板地址，供下拉与引导展示） */
    private List<FrpsInstanceDTO> remoteInstances() {
        return remotePanelService.list().stream()
                .map(panel -> FrpsInstanceDTO.builder()
                        .kind(KIND_REMOTE)
                        .remoteId(panel.getId())
                        .profileName(panel.getName())
                        .panelUrl(panel.getPanelUrl())
                        .build())
                .collect(Collectors.toList());
    }

    /* ==================== 面板数据 ==================== */

    /** 逐个类型拉代理状态；某类型不支持/报错只跳过（老版本面板没有 xtcp 等列表） */
    private List<ProxyStatDTO> collectProxies(AdminEndpoint endpoint) {
        final List<ProxyStatDTO> proxies = new ArrayList<>();
        for (String type : FrpAdminClient.PROXY_TYPES) {
            try {
                proxies.addAll(adminClient.listProxies(endpoint, type));
            } catch (AdminApiException ex) {
                log.debug("面板类型 {} 读取失败（可忽略）: {}", type, ex.getMessage());
            }
        }
        // 在线的排前面，其次按今日流量总量降序——用户最关心正在跑且流量大的
        proxies.sort(Comparator
                .comparing(ProxyStatDTO::isOnline).reversed()
                .thenComparing(Comparator.comparingLong(
                        (ProxyStatDTO item) -> item.getTodayTrafficIn() + item.getTodayTrafficOut()).reversed()));
        return proxies;
    }

    /** 顶部统计 + 类型分布（前端饼图直接用） */
    private Map<String, Object> buildStats(List<ProxyStatDTO> proxies) {
        long online = proxies.stream().filter(ProxyStatDTO::isOnline).count();
        long curConns = proxies.stream().mapToLong(ProxyStatDTO::getCurConns).sum();
        long trafficIn = proxies.stream().mapToLong(ProxyStatDTO::getTodayTrafficIn).sum();
        long trafficOut = proxies.stream().mapToLong(ProxyStatDTO::getTodayTrafficOut).sum();

        final Map<String, Object> byType = new LinkedHashMap<>();
        for (String type : FrpAdminClient.PROXY_TYPES) {
            final long count = proxies.stream().filter(item -> type.equals(item.getType())).count();
            if (count > 0) {
                byType.put(type, count);
            }
        }

        final Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("proxyCount", proxies.size());
        stats.put("onlineCount", online);
        stats.put("offlineCount", proxies.size() - online);
        stats.put("curConns", curConns);
        stats.put("todayTrafficIn", trafficIn);
        stats.put("todayTrafficOut", trafficOut);
        stats.put("byType", byType);
        return stats;
    }

    /* ==================== 不可用响应 ==================== */

    /** 没有任何目标可选：只带实例列表与原因 */
    private MonitorOverviewDTO unavailable(List<FrpsInstanceDTO> instances, String hint) {
        return MonitorOverviewDTO.builder()
                .available(false)
                .hint(hint == null ? "无法读取面板数据" : hint)
                .instances(instances)
                .build();
    }

    /** 有目标但读不到数据：保留目标信息，前端据此显示「编辑配置 / 检查远程端」 */
    private MonitorOverviewDTO unavailableFor(List<FrpsInstanceDTO> instances, Target target, String hint) {
        return MonitorOverviewDTO.builder()
                .available(false)
                .hint(hint == null ? "无法读取面板数据" : hint)
                .kind(target.kind)
                .profileId(target.profileId)
                .remoteId(target.remoteId)
                .profileName(target.name)
                .panelUrl(target.endpoint == null ? null : target.endpoint.displayUrl())
                .instances(instances)
                .build();
    }

    /**
     * 选中的监控目标。
     * endpoint 为空时 reason 说明为什么解析不出来（如「这套配置没开 webServer」「配置文件不存在」）。
     */
    private static final class Target {

        private final String kind;
        private final Long profileId;
        private final Long remoteId;
        private final String name;
        private AdminEndpoint endpoint;
        private String reason;

        private Target(String kind, Long profileId, Long remoteId, String name) {
            this.kind = kind;
            this.profileId = profileId;
            this.remoteId = remoteId;
            this.name = name;
        }
    }
}
