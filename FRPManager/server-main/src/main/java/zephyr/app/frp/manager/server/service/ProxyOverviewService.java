package zephyr.app.frp.manager.server.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import zephyr.app.frp.manager.server.dto.profile.ProfileValidateResult;
import zephyr.app.frp.manager.server.dto.proxy.ProxyGroupDTO;
import zephyr.app.frp.manager.server.dto.proxy.ProxyOverviewDTO;
import zephyr.app.frp.manager.server.dto.proxy.ProxyRowDTO;
import zephyr.app.frp.manager.server.entity.FrpProcessRecord;
import zephyr.app.frp.manager.server.entity.FrpProfile;
import zephyr.app.frp.manager.server.frp.ProfileInspector;
import zephyr.app.frp.manager.server.repository.FrpProcessRepository;
import zephyr.app.frp.manager.server.repository.FrpProfileRepository;

/**
 * 代理总览：把所有 frpc 配置里的 proxies 聚合起来，按配置分组返回（只读）。
 *
 * 为什么是「只读聚合」而不是「在这里增删改」：
 * 1) 代理属于某一份 frpc 配置，不是独立实体；真正的写入必须走配置档案（校验 → JSON 落盘），
 *    在这里改等于绕开那套校验，容易出现跑不起来的配置；
 * 2) 多套 frpc 并行后，用户需要的是「全局看一眼谁暴露了什么」，改动仍然回到对应配置去改；
 * 3) 前端每行给一个「编辑配置」入口，一跳就到档案表单，不牺牲可编辑性。
 *
 * 数据来源：档案表（哪些 frpc 配置）+ ProfileInspector（解析 TOML/JSON 得到 proxies）
 * + frp_process（这套配置当前是否在跑）。
 *
 * @author BREEZE
 */
@Service
public class ProxyOverviewService {

    private final FrpProfileRepository profileRepository;
    private final FrpProcessRepository processRepository;
    private final ProfileInspector profileInspector;

    public ProxyOverviewService(
            FrpProfileRepository profileRepository,
            FrpProcessRepository processRepository,
            ProfileInspector profileInspector) {
        this.profileRepository = profileRepository;
        this.processRepository = processRepository;
        this.profileInspector = profileInspector;
    }

    /** 聚合所有 frpc 配置里的代理（按配置分组） */
    public ProxyOverviewDTO overview() {
        final List<ProxyGroupDTO> groups = new ArrayList<>();
        int proxyTotal = 0;
        int runningCount = 0;

        for (FrpProfile profile : profileRepository.findByRole(ProfileInspector.ROLE_FRPC)) {
            final ProfileValidateResult inspected =
                    profileInspector.inspectConfig(ProfileInspector.ROLE_FRPC, profile.getConfigPath());
            final List<ProxyRowDTO> rows = extractProxies(inspected.getSummary());
            final Optional<FrpProcessRecord> running = processRepository.findRunningByProfile(profile.getId());

            proxyTotal += rows.size();
            if (running.isPresent()) {
                runningCount++;
            }
            groups.add(ProxyGroupDTO.builder()
                    .profileId(profile.getId())
                    .profileName(profile.getName())
                    .running(running.isPresent())
                    .pid(running.map(FrpProcessRecord::getPid).orElse(null))
                    .configPath(profile.getConfigPath())
                    .configExists(inspected.isConfigExists())
                    .proxies(rows)
                    .proxyCount(rows.size())
                    .hint(buildHint(inspected, rows))
                    .build());
        }

        final Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("profileCount", groups.size());
        stats.put("proxyCount", proxyTotal);
        stats.put("runningCount", runningCount);
        return ProxyOverviewDTO.builder().groups(groups).stats(stats).build();
    }

    /**
     * 从检查器的摘要里取 proxies。
     * ProfileInspector 对 .toml 与 .json 都会给出同结构的 proxies 列表，
     * 所以这里不需要区分配置格式。
     */
    private List<ProxyRowDTO> extractProxies(Map<String, Object> summary) {
        final List<ProxyRowDTO> rows = new ArrayList<>();
        if (summary == null) {
            return rows;
        }
        final Object proxies = summary.get("proxies");
        if (!(proxies instanceof List)) {
            return rows;
        }
        for (Object element : (List<?>) proxies) {
            if (!(element instanceof Map)) {
                continue;
            }
            final Map<?, ?> item = (Map<?, ?>) element;
            rows.add(ProxyRowDTO.builder()
                    .name(text(item.get("name")))
                    .type(text(item.get("type")))
                    .localIP(text(item.get("localIP")))
                    .localPort(item.get("localPort"))
                    .remotePort(item.get("remotePort"))
                    .customDomains(text(item.get("customDomains")))
                    .remark(text(item.get("remark")))
                    .build());
        }
        return rows;
    }

    /** 读不到代理时给一句可执行提示 */
    private String buildHint(ProfileValidateResult inspected, List<ProxyRowDTO> rows) {
        if (!inspected.isConfigExists()) {
            return "配置文件不存在，可能已被移走或还没保存";
        }
        if (rows.isEmpty()) {
            final List<String> warnings = inspected.getWarnings();
            return warnings == null || warnings.isEmpty()
                    ? "这套配置里还没有代理规则"
                    : warnings.get(0);
        }
        return "";
    }

    /** 任意值转字符串（null → null，避免前端显示 "null"） */
    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
