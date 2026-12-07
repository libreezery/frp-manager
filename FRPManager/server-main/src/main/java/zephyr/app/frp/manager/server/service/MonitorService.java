package zephyr.app.frp.manager.server.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
 * 数据链路：frp_process（哪个 frps 在跑）→ 档案配置（webServer 段）→ 面板 API。
 * 任一步断掉都返回 available=false + 一句可执行的原因，不让页面白屏。
 *
 * @author BREEZE
 */
@Service
public class MonitorService {

    private static final Logger log = LoggerFactory.getLogger(MonitorService.class);

    private final FrpProcessRepository processRepository;
    private final FrpProfileRepository profileRepository;
    private final AdminEndpointResolver endpointResolver;
    private final FrpAdminClient adminClient;

    public MonitorService(
            FrpProcessRepository processRepository,
            FrpProfileRepository profileRepository,
            AdminEndpointResolver endpointResolver,
            FrpAdminClient adminClient) {
        this.processRepository = processRepository;
        this.profileRepository = profileRepository;
        this.endpointResolver = endpointResolver;
        this.adminClient = adminClient;
    }

    /**
     * 监控总览。
     * 1) 列出运行中的 frps 实例（供前端切换）；
     * 2) 选中目标（指定 profileId 或第一个），解析面板端点；
     * 3) 拉 serverinfo + 各类型代理状态，组装统计。
     */
    public MonitorOverviewDTO overview(Long profileId) {
        final List<FrpsInstanceDTO> instances = runningFrpsInstances();
        final FrpProcessRecord target = pickInstance(instances, profileId);

        if (target == null) {
            return unavailable(instances, profileId, null, null,
                    instances.isEmpty()
                            ? "当前没有运行中的 frps 实例。先启动一套服务端配置，再回来看监控。"
                            : "未找到指定的 frps 运行实例，可能已停止。");
        }

        final FrpProfile profile = profileRepository.findById(target.getProfileId()).orElse(null);
        if (profile == null) {
            return unavailable(instances, target.getProfileId(), null, null, "该 frps 档案已被删除");
        }

        final AdminEndpointProbe probe = endpointResolver.resolve(profile);
        if (!probe.isAvailable()) {
            return unavailable(instances, profile.getId(), profile.getName(), null, probe.getReason());
        }

        final AdminEndpoint endpoint = probe.getEndpoint();
        final Map<String, Object> server;
        try {
            server = adminClient.serverInfo(endpoint);
        } catch (AdminApiException ex) {
            log.debug("读取 frps 面板信息失败: {}", ex.getMessage());
            return unavailable(instances, profile.getId(), profile.getName(), endpoint.displayUrl(), ex.getMessage());
        }

        final List<ProxyStatDTO> proxies = collectProxies(endpoint);
        return MonitorOverviewDTO.builder()
                .available(true)
                .hint("")
                .profileId(profile.getId())
                .profileName(profile.getName())
                .panelUrl(endpoint.displayUrl())
                .instances(instances)
                .server(server)
                .proxies(proxies)
                .stats(buildStats(proxies))
                .build();
    }

    /** 单个代理的日流量趋势（前端点某一行时再取，避免总览一次打十几次面板） */
    public TrafficTrendDTO traffic(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw BizException.badRequest("缺少代理名称");
        }
        final FrpProcessRecord target = pickInstance(runningFrpsInstances(), null);
        if (target == null) {
            throw BizException.badRequest("当前没有运行中的 frps 实例");
        }
        final FrpProfile profile = profileRepository.findById(target.getProfileId())
                .orElseThrow(() -> BizException.badRequest("该 frps 档案已被删除"));
        final AdminEndpointProbe probe = endpointResolver.resolve(profile);
        if (!probe.isAvailable()) {
            throw BizException.badRequest(probe.getReason());
        }
        try {
            return adminClient.traffic(probe.getEndpoint(), name.trim());
        } catch (AdminApiException ex) {
            throw BizException.badRequest(ex.getMessage());
        }
    }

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

    /** 运行中的 frps 实例列表（按启动时间倒序，最近的在前） */
    private List<FrpsInstanceDTO> runningFrpsInstances() {
        return processRepository.findRunning().stream()
                .filter(record -> ProfileInspector.ROLE_FRPS.equals(record.getRole()))
                .sorted(Comparator.comparingLong(FrpProcessRecord::getStartedAt).reversed())
                .map(record -> FrpsInstanceDTO.builder()
                        .profileId(record.getProfileId())
                        .profileName(record.getProfileName())
                        .instanceId(record.getId())
                        .pid(record.getPid())
                        .build())
                .collect(Collectors.toList());
    }

    /** 选中要查看的实例：指定 profileId 优先，否则取列表第一个 */
    private FrpProcessRecord pickInstance(List<FrpsInstanceDTO> instances, Long profileId) {
        if (instances.isEmpty()) {
            return null;
        }
        final Optional<FrpsInstanceDTO> chosen = profileId == null
                ? Optional.of(instances.get(0))
                : instances.stream().filter(item -> item.getProfileId() == profileId).findFirst();
        return chosen
                .flatMap(item -> Optional.ofNullable(instanceRecord(item.getInstanceId())))
                .orElse(null);
    }

    /** 取运行记录（复用仓储的 findById，避免另外再查一次列表） */
    private FrpProcessRecord instanceRecord(long instanceId) {
        return processRepository.findById(instanceId).orElse(null);
    }

    /** 拼一个「不可用」的响应：保留实例列表与前缀信息，前端据此显示引导 */
    private MonitorOverviewDTO unavailable(
            List<FrpsInstanceDTO> instances, Long profileId, String profileName, String panelUrl, String hint) {
        return MonitorOverviewDTO.builder()
                .available(false)
                .hint(hint == null ? "无法读取面板数据" : hint)
                .profileId(profileId)
                .profileName(profileName)
                .panelUrl(panelUrl)
                .instances(instances)
                .build();
    }
}
