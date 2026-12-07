package zephyr.app.frp.manager.server.runtime;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.server.entity.FrpProfile;
import zephyr.app.frp.manager.server.frp.FrpcPortScanner;
import zephyr.app.frp.manager.server.frp.FrpsPortScanner;
import zephyr.app.frp.manager.server.frp.ProfileInspector;
import zephyr.app.frp.manager.server.repository.FrpProcessRepository;

/**
 * 启动前的端口互斥检查（只读预检，不碰进程）。
 *
 * 为什么要单独一个类：FrpProcessManager 已经承担了启动/停止/日志/接管/自动重启，
 * 端口规则却随着 frps 监听端口 + frpc 的 remotePort 变得有分支，混进去只会让那个类更难读。
 *
 * 端口归属是理解这套规则的关键：
 * 1) frps 的 bindPort / vhostHTTPPort / vhostHTTPSPort / kcpBindPort / quicBindPort / webServer.port
 *    都是**本机监听端口**，全机唯一 —— 任何两个占同一端口的东西都起不来；
 * 2) frpc 的 remotePort 不是 frpc 监听，而是**frps 在它所在的机器上监听**：
 *    - 同一个 frps 上，remotePort 只能分配一次（哪怕 frps 在远端服务器上，frpc 自己也拦得住这种错）；
 *    - 若 frps 就在本机（serverAddr 是回环地址），这些 remotePort 还会与 frps 的其它监听端口、
 *      以及别的本机 frpc 的 remotePort 抢同一台机器的端口。
 * 所以下面按「待启动的是 frps 还是 frpc」分成两条路径，都是在比对这两类端口。
 *
 * 读不到配置/解析失败一律放行（返回 null）：预检是锦上添花，不能让解析问题拦住启动。
 *
 * @author BREEZE
 */
@Component
public class PortConflictChecker {

    private final FrpProcessRepository processRepository;
    private final FrpsPortScanner frpsPortScanner;
    private final FrpcPortScanner frpcPortScanner;

    public PortConflictChecker(
            FrpProcessRepository processRepository,
            FrpsPortScanner frpsPortScanner,
            FrpcPortScanner frpcPortScanner) {
        this.processRepository = processRepository;
        this.frpsPortScanner = frpsPortScanner;
        this.frpcPortScanner = frpcPortScanner;
    }

    /** 入口：取运行中的其它档案，交给纯逻辑判断（数据库访问只在这一层） */
    public String check(FrpProfile profile, Path config) {
        final List<RunningProfileRef> others = processRepository.findRunning().stream()
                .filter(record -> !Objects.equals(record.getProfileId(), profile.getId()))
                .map(record -> new RunningProfileRef(
                        record.getProfileName(), record.getRole(), record.getConfigPath()))
                .collect(Collectors.toList());
        return check(profile.getRole(), config, others);
    }

    /**
     * 纯逻辑版本（不访问数据库，便于单测）。
     * 返回 null 表示通过，否则返回一句可直接展示给用户的冲突说明。
     */
    String check(String role, Path config, List<RunningProfileRef> others) {
        final String configPath = config == null ? null : config.toString();
        if (ProfileInspector.ROLE_FRPS.equals(role)) {
            return checkFrps(configPath, others);
        }
        if (ProfileInspector.ROLE_FRPC.equals(role)) {
            return checkFrpc(configPath, others);
        }
        return null;
    }

    // ==================== frps：本机监听端口互斥 ====================

    /**
     * frps 待启动：它的每个监听端口都不能与本机已有占用重复。
     * 1) 这份配置内部两个字段撞了；
     * 2) 与运行中的其它 frps 的监听端口撞了；
     * 3) 与运行中「连本机 frps」的 frpc 的 remotePort 撞了（那些端口正被本机 frps 监听着）。
     */
    private String checkFrps(String configPath, List<RunningProfileRef> others) {
        final Map<String, Integer> wanted = frpsPortScanner.scan(configPath);
        if (wanted.isEmpty()) {
            return null;
        }

        final String selfConflict = findSelfFrpsConflict(wanted);
        if (selfConflict != null) {
            return selfConflict;
        }

        for (RunningProfileRef other : others) {
            if (ProfileInspector.ROLE_FRPS.equals(other.getRole())) {
                final String conflict = compareFrpsPorts(wanted, other);
                if (conflict != null) {
                    return conflict;
                }
            } else if (ProfileInspector.ROLE_FRPC.equals(other.getRole())) {
                final String conflict = compareWithFrpcRemotePorts(wanted, other);
                if (conflict != null) {
                    return conflict;
                }
            }
        }
        return null;
    }

    /** 与另一套运行中的 frps 逐端口比对（按端口值，不按字段名：端口才是唯一资源） */
    private String compareFrpsPorts(Map<String, Integer> wanted, RunningProfileRef other) {
        final Map<String, Integer> used = frpsPortScanner.scan(other.getConfigPath());
        for (Map.Entry<String, Integer> mine : wanted.entrySet()) {
            for (Map.Entry<String, Integer> theirs : used.entrySet()) {
                if (mine.getValue().equals(theirs.getValue())) {
                    return "端口 " + mine.getValue() + " 与运行中的「" + other.getProfileName() + "」冲突（"
                            + FrpsPortScanner.label(mine.getKey()) + " ↔ "
                            + FrpsPortScanner.label(theirs.getKey())
                            + "），先停掉其中一个或改端口";
                }
            }
        }
        return null;
    }

    /** 与运行中的本机 frpc 的 remotePort 比对（远端 frps 的代理不占本机端口，跳过） */
    private String compareWithFrpcRemotePorts(Map<String, Integer> wanted, RunningProfileRef other) {
        final FrpcPortScanner.FrpcConfigPorts ports = frpcPortScanner.scan(other.getConfigPath());
        if (!ports.isLocalTarget()) {
            return null;
        }
        for (FrpcPortScanner.ProxyPort proxy : ports.getProxies()) {
            for (Map.Entry<String, Integer> mine : wanted.entrySet()) {
                if (proxy.getPort() == mine.getValue()) {
                    return "端口 " + mine.getValue() + "（" + FrpsPortScanner.label(mine.getKey())
                            + "）已被运行中的「" + other.getProfileName() + "」的代理「" + proxy.getName()
                            + "」用作 remotePort，先停掉那套 frpc 或改端口";
                }
            }
        }
        return null;
    }

    /** 同一份 frps 配置里两个字段用了同一端口 */
    private String findSelfFrpsConflict(Map<String, Integer> ports) {
        final List<Map.Entry<String, Integer>> items = new ArrayList<>(ports.entrySet());
        for (int i = 0; i < items.size(); i++) {
            for (int j = i + 1; j < items.size(); j++) {
                if (items.get(i).getValue().equals(items.get(j).getValue())) {
                    return "这份配置里 " + FrpsPortScanner.label(items.get(i).getKey()) + " 与 "
                            + FrpsPortScanner.label(items.get(j).getKey()) + " 用了同一个端口 "
                            + items.get(i).getValue() + "，请改成不同端口";
                }
            }
        }
        return null;
    }

    // ==================== frpc：remotePort 归属检查 ====================

    /**
     * frpc 待启动：它的 remotePort 不能与已有分配重复。
     * 1) 这份配置里两个代理用了同一个 remotePort；
     * 2) 与运行中「同一台 frps」的其它 frpc 撞了（frps 上同一端口只能分配一次）；
     * 3) 两边都连本机 frps 时，即使不是同一套配置，remotePort 也是同一台机器的端口；
     * 4) 连本机 frps 时，remotePort 不能是运行中 frps 正在监听的端口。
     */
    private String checkFrpc(String configPath, List<RunningProfileRef> others) {
        final FrpcPortScanner.FrpcConfigPorts mine = frpcPortScanner.scan(configPath);
        if (mine.getProxies().isEmpty()) {
            return null;
        }

        final String selfConflict = findSelfProxyConflict(mine);
        if (selfConflict != null) {
            return selfConflict;
        }

        for (RunningProfileRef other : others) {
            if (ProfileInspector.ROLE_FRPC.equals(other.getRole())) {
                final String conflict = compareFrpcRemotePorts(mine, other);
                if (conflict != null) {
                    return conflict;
                }
            }
        }

        if (mine.isLocalTarget()) {
            for (RunningProfileRef other : others) {
                if (ProfileInspector.ROLE_FRPS.equals(other.getRole())) {
                    final String conflict = compareWithLocalFrpsListen(mine, other);
                    if (conflict != null) {
                        return conflict;
                    }
                }
            }
        }
        return null;
    }

    /** 两份 frpc 配置之间：目标 frps 相同则一定冲突；都连本机则同样占本机端口 */
    private String compareFrpcRemotePorts(
            FrpcPortScanner.FrpcConfigPorts mine, RunningProfileRef other) {
        final FrpcPortScanner.FrpcConfigPorts theirs = frpcPortScanner.scan(other.getConfigPath());
        if (theirs.getProxies().isEmpty()) {
            return null;
        }
        final boolean sameFrps = mine.targetKey().equals(theirs.targetKey());
        final boolean bothLocal = mine.isLocalTarget() && theirs.isLocalTarget();
        if (!sameFrps && !bothLocal) {
            return null;
        }
        for (FrpcPortScanner.ProxyPort a : mine.getProxies()) {
            for (FrpcPortScanner.ProxyPort b : theirs.getProxies()) {
                if (a.getPort() != b.getPort()) {
                    continue;
                }
                if (sameFrps) {
                    return "代理「" + a.getName() + "」的 remotePort " + a.getPort()
                            + " 已被运行中的「" + other.getProfileName() + "」的代理「" + b.getName()
                            + "」占用（同一台 frps " + mine.targetText() + "），同一端口只能分配一次";
                }
                return "代理「" + a.getName() + "」的 remotePort " + a.getPort()
                        + " 与运行中的「" + other.getProfileName() + "」的代理「" + b.getName()
                        + "」冲突（两套都连本机 frps，占用的是本机端口）";
            }
        }
        return null;
    }

    /** 连本机 frps 时：remotePort 不能是 frps 正在监听的端口 */
    private String compareWithLocalFrpsListen(
            FrpcPortScanner.FrpcConfigPorts mine, RunningProfileRef frps) {
        final Map<String, Integer> used = frpsPortScanner.scan(frps.getConfigPath());
        for (FrpcPortScanner.ProxyPort proxy : mine.getProxies()) {
            for (Map.Entry<String, Integer> entry : used.entrySet()) {
                if (proxy.getPort() == entry.getValue()) {
                    return "代理「" + proxy.getName() + "」要用的 remotePort " + proxy.getPort()
                            + " 已被运行中的 frps「" + frps.getProfileName() + "」占用（"
                            + FrpsPortScanner.label(entry.getKey()) + "），换一个端口";
                }
            }
        }
        return null;
    }

    /** 同一份 frpc 配置里两个代理用了同一个 remotePort */
    private String findSelfProxyConflict(FrpcPortScanner.FrpcConfigPorts ports) {
        final List<FrpcPortScanner.ProxyPort> items = ports.getProxies();
        for (int i = 0; i < items.size(); i++) {
            for (int j = i + 1; j < items.size(); j++) {
                if (items.get(i).getPort() == items.get(j).getPort()) {
                    return "这份配置里代理「" + items.get(i).getName() + "」与「" + items.get(j).getName()
                            + "」都用了 remotePort " + items.get(i).getPort() + "，请改成不同端口";
                }
            }
        }
        return null;
    }

    /** 运行中的档案（只保留端口预检需要的字段，不绑实体） */
    static final class RunningProfileRef {

        private final String profileName;
        private final String role;
        private final String configPath;

        RunningProfileRef(String profileName, String role, String configPath) {
            this.profileName = profileName;
            this.role = role;
            this.configPath = configPath;
        }

        String getProfileName() {
            return profileName;
        }

        String getRole() {
            return role;
        }

        String getConfigPath() {
            return configPath;
        }
    }
}
