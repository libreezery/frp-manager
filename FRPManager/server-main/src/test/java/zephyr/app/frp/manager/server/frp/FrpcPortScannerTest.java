package zephyr.app.frp.manager.server.frp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * FrpcPortScanner 单元测试：remotePort 的归属判断依赖它。
 * 重点覆盖「哪些代理占端口」「哪些地址算本机」两处容易出错的判断。
 *
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class FrpcPortScannerTest {

    private final FrpcPortScanner scanner = new FrpcPortScanner(new ObjectMapper());

    @Test
    @DisplayName("只收需要 remotePort 的类型（http 等靠域名，不算端口）")
    void onlyRemotePortTypes(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frpc.toml"),
                "serverAddr = \"127.0.0.1\"\nserverPort = 7000\n\n"
                        + "[[proxies]]\nname = \"web\"\ntype = \"http\"\nlocalPort = 8080\nremotePort = 6000\n\n"
                        + "[[proxies]]\nname = \"ssh\"\ntype = \"tcp\"\nlocalPort = 22\nremotePort = 6001\n",
                StandardCharsets.UTF_8);

        final FrpcPortScanner.FrpcConfigPorts ports = scanner.scan(config.toString());

        assertEquals(1, ports.getProxies().size());
        assertEquals("ssh", ports.getProxies().get(0).getName());
        assertEquals(6001, ports.getProxies().get(0).getPort());
    }

    @Test
    @DisplayName("type 缺省按 tcp 处理（frp 的默认值）")
    void defaultTypeIsTcp(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frpc.toml"),
                "serverAddr = \"127.0.0.1\"\nserverPort = 7000\n\n"
                        + "[[proxies]]\nname = \"legacy\"\nlocalPort = 22\nremotePort = 6002\n",
                StandardCharsets.UTF_8);

        final FrpcPortScanner.FrpcConfigPorts ports = scanner.scan(config.toString());

        assertEquals(1, ports.getProxies().size());
        assertEquals("tcp", ports.getProxies().get(0).getType());
    }

    @Test
    @DisplayName("本机地址判定：localhost / 127.0.0.1 / ::1 算本机，远端 IP 不算")
    void loopbackDetection(@TempDir Path dir) throws IOException {
        assertTrue(FrpcPortScanner.isLoopback("localhost"));
        assertTrue(FrpcPortScanner.isLoopback("127.0.0.1"));
        assertTrue(FrpcPortScanner.isLoopback(" ::1 "));
        assertFalse(FrpcPortScanner.isLoopback("10.0.0.5"));
        assertFalse(FrpcPortScanner.isLoopback("frp.example.com"));

        final Path config = Files.writeString(dir.resolve("frpc.toml"),
                "serverAddr = \"127.0.0.1\"\nserverPort = 7000\n",
                StandardCharsets.UTF_8);
        assertTrue(scanner.scan(config.toString()).isLocalTarget());
    }

    @Test
    @DisplayName("JSON 配置（表单生成）同样能读出目标 frps 与 remotePort")
    void scanJson(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frpc-1.json"),
                "{\"serverAddr\":\"10.0.0.5\",\"serverPort\":7000,\"proxies\":["
                        + "{\"name\":\"db\",\"type\":\"tcp\",\"localPort\":3306,\"remotePort\":13306}]}",
                StandardCharsets.UTF_8);

        final FrpcPortScanner.FrpcConfigPorts ports = scanner.scan(config.toString());

        assertEquals("10.0.0.5:7000", ports.targetText());
        assertFalse(ports.isLocalTarget());
        assertEquals(1, ports.getProxies().size());
        assertEquals(13306, ports.getProxies().get(0).getPort());
    }

    @Test
    @DisplayName("路径为空或文件不存在：空结果，不影响启动")
    void missingFile(@TempDir Path dir) {
        assertTrue(scanner.scan(null).getProxies().isEmpty());
        assertTrue(scanner.scan(dir.resolve("nope.toml").toString()).getProxies().isEmpty());
    }
}
