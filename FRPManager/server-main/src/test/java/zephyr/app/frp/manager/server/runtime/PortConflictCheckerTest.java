package zephyr.app.frp.manager.server.runtime;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import zephyr.app.frp.manager.server.frp.FrpcPortScanner;
import zephyr.app.frp.manager.server.frp.FrpsPortScanner;

/**
 * PortConflictChecker 的纯逻辑分支测试（不访问数据库，运行时仓储传 null）。
 *
 * 覆盖两类语义：
 * 1) frps 的监听端口是全机唯一资源，跨字段、跨角色（frpc 的 remotePort）都要拦；
 * 2) frpc 的 remotePort 归 frps 所有——同一台 frps 上不能重复分配，
 *    而 frps 在本机时还要与其它本机端口互斥。
 *
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class PortConflictCheckerTest {

    private final PortConflictChecker checker = new PortConflictChecker(
            null, new FrpsPortScanner(new ObjectMapper()), new FrpcPortScanner(new ObjectMapper()));

    @Test
    @DisplayName("frps 待启动：vhostHTTPPort 与运行中 frps 的 bindPort 撞了也要拦")
    void frpsCrossFieldConflict(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("a.toml"), "bindPort = 7000\nvhostHTTPPort = 8080\n");
        final Path running = write(dir.resolve("b.toml"), "bindPort = 8080\n");

        final String conflict = checker.check("frps", mine, List.of(ref("生产 frps", "frps", running)));

        assertTrue(conflict != null && conflict.contains("端口 8080"));
        assertTrue(conflict.contains("生产 frps"));
    }

    @Test
    @DisplayName("frps 待启动：同一份配置里两个字段用同一端口")
    void frpsSelfConflict(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("a.toml"), "bindPort = 7000\n\n[webServer]\nport = 7000\n");

        final String conflict = checker.check("frps", mine, List.of());

        assertTrue(conflict != null && conflict.contains("同一个端口 7000"));
    }

    @Test
    @DisplayName("frps 待启动：与运行中本机 frpc 的 remotePort 撞了")
    void frpsVsLocalFrpcRemotePort(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("frps.toml"), "bindPort = 6000\n");
        final Path frpc = write(dir.resolve("frpc.toml"),
                "serverAddr = \"127.0.0.1\"\n"
                        + "serverPort = 7000\n\n"
                        + "[[proxies]]\n"
                        + "name = \"ssh\"\n"
                        + "type = \"tcp\"\n"
                        + "localPort = 22\n"
                        + "remotePort = 6000\n");

        final String conflict = checker.check("frps", mine, List.of(ref("本机 frpc", "frpc", frpc)));

        assertTrue(conflict != null && conflict.contains("remotePort"));
        assertTrue(conflict.contains("ssh"));
    }

    @Test
    @DisplayName("frpc 待启动：同一台 frps（远端）上 remotePort 已被占用")
    void frpcSameRemoteFrps(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("mine.toml"), frpcConfig("10.0.0.5", 7000, "ssh", 6000));
        final Path running = write(dir.resolve("other.toml"), frpcConfig("10.0.0.5", 7000, "db", 6000));

        final String conflict = checker.check("frpc", mine, List.of(ref("远端 frpc", "frpc", running)));

        assertTrue(conflict != null && conflict.contains("remotePort 6000"));
        assertTrue(conflict.contains("同一台 frps"));
    }

    @Test
    @DisplayName("frpc 待启动：两套都连本机 frps，端口不同也算撞（都占本机端口）")
    void frpcBothLocalDifferentPort(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("mine.toml"), frpcConfig("127.0.0.1", 7000, "ssh", 6000));
        final Path running = write(dir.resolve("other.toml"), frpcConfig("localhost", 7001, "db", 6000));

        final String conflict = checker.check("frpc", mine, List.of(ref("本机 frpc 2", "frpc", running)));

        assertTrue(conflict != null && conflict.contains("本机端口"));
    }

    @Test
    @DisplayName("frpc 待启动：连的是不同远端 frps，同 remotePort 互不影响")
    void frpcDifferentRemoteFrps(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("mine.toml"), frpcConfig("10.0.0.5", 7000, "ssh", 6000));
        final Path running = write(dir.resolve("other.toml"), frpcConfig("10.0.0.6", 7000, "db", 6000));

        assertNull(checker.check("frpc", mine, List.of(ref("别的 frpc", "frpc", running))));
    }

    @Test
    @DisplayName("frpc 待启动：remotePort 撞上本机 frps 的监听端口")
    void frpcVsLocalFrpsListen(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("mine.toml"), frpcConfig("127.0.0.1", 7000, "web", 8080));
        final Path frps = write(dir.resolve("frps.toml"), "bindPort = 7000\nvhostHTTPPort = 8080\n");

        final String conflict = checker.check("frpc", mine, List.of(ref("本机 frps", "frps", frps)));

        assertTrue(conflict != null && conflict.contains("remotePort 8080"));
        assertTrue(conflict.contains("vhostHTTPPort"));
    }

    @Test
    @DisplayName("frpc 待启动：同一份配置里两个代理用同一 remotePort")
    void frpcSelfConflict(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("mine.toml"),
                "serverAddr = \"127.0.0.1\"\n"
                        + "serverPort = 7000\n\n"
                        + "[[proxies]]\n"
                        + "name = \"ssh\"\n"
                        + "type = \"tcp\"\n"
                        + "localPort = 22\n"
                        + "remotePort = 6000\n\n"
                        + "[[proxies]]\n"
                        + "name = \"rdp\"\n"
                        + "type = \"tcp\"\n"
                        + "localPort = 3389\n"
                        + "remotePort = 6000\n");

        final String conflict = checker.check("frpc", mine, List.of());

        assertTrue(conflict != null && conflict.contains("ssh") && conflict.contains("rdp"));
    }

    @Test
    @DisplayName("没有任何冲突时放行")
    void noConflict(@TempDir Path dir) throws IOException {
        final Path mine = write(dir.resolve("frps.toml"), "bindPort = 7000\n");
        final Path other = write(dir.resolve("frps2.toml"), "bindPort = 7100\n");

        assertNull(checker.check("frps", mine, List.of(ref("另一套 frps", "frps", other))));
    }

    /** 写一个临时配置文件 */
    private Path write(Path path, String content) throws IOException {
        return Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    /** 一份最小 frpc 配置（一个 tcp 代理） */
    private String frpcConfig(String serverAddr, int serverPort, String proxyName, int remotePort) {
        return "serverAddr = \"" + serverAddr + "\"\nserverPort = " + serverPort
                + "\n\n[[proxies]]\nname = \"" + proxyName + "\"\ntype = \"tcp\"\nlocalPort = 22\nremotePort = "
                + remotePort + "\n";
    }

    /** 模拟一个运行中的档案 */
    private PortConflictChecker.RunningProfileRef ref(String name, String role, Path config) {
        return new PortConflictChecker.RunningProfileRef(name, role, config.toString());
    }
}
