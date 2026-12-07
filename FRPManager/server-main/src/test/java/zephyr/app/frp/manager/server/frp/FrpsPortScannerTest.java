package zephyr.app.frp.manager.server.frp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * FrpsPortScanner 单元测试：多实例并行时「端口互斥预检」依赖它把每个监听端口读全。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class FrpsPortScannerTest {

    private final FrpsPortScanner scanner = new FrpsPortScanner(new ObjectMapper());

    @Test
    @DisplayName("TOML：读出根级端口与 webServer.port")
    void scanToml(@TempDir Path dir) throws IOException {
        final Path config = dir.resolve("frps.toml");
        Files.writeString(config,
                "bindPort = 7000\nvhostHTTPPort = 8080\nvhostHTTPSPort = 8443\n\n[webServer]\nport = 7500\n",
                StandardCharsets.UTF_8);

        final Map<String, Integer> ports = scanner.scan(config.toString());

        assertEquals(7000, ports.get("bindPort").intValue());
        assertEquals(8080, ports.get("vhostHTTPPort").intValue());
        assertEquals(8443, ports.get("vhostHTTPSPort").intValue());
        assertEquals(7500, ports.get("webServer.port").intValue());
        assertFalse(ports.containsKey("kcpBindPort"));
    }

    @Test
    @DisplayName("JSON：表单生成的配置同样能读出全部端口")
    void scanJson(@TempDir Path dir) throws IOException {
        final Path config = dir.resolve("frps-1.json");
        Files.writeString(config,
                "{\"bindPort\":7000,\"kcpBindPort\":7001,\"quicBindPort\":7002,"
                        + "\"webServer\":{\"port\":7500,\"user\":\"admin\"}}",
                StandardCharsets.UTF_8);

        final Map<String, Integer> ports = scanner.scan(config.toString());

        assertEquals(7000, ports.get("bindPort").intValue());
        assertEquals(7001, ports.get("kcpBindPort").intValue());
        assertEquals(7002, ports.get("quicBindPort").intValue());
        assertEquals(7500, ports.get("webServer.port").intValue());
    }

    @Test
    @DisplayName("端口为 0（frp 里表示不启用/随机）不参与预检")
    void ignoreZeroPort(@TempDir Path dir) throws IOException {
        final Path config = dir.resolve("frps.toml");
        Files.writeString(config, "bindPort = 7000\nkcpBindPort = 0\n", StandardCharsets.UTF_8);

        final Map<String, Integer> ports = scanner.scan(config.toString());

        assertEquals(7000, ports.get("bindPort").intValue());
        assertFalse(ports.containsKey("kcpBindPort"));
    }

    @Test
    @DisplayName("路径为空或文件不存在：返回空结果，不阻断启动")
    void missingFile(@TempDir Path dir) {
        assertTrue(scanner.scan(null).isEmpty());
        assertTrue(scanner.scan("").isEmpty());
        assertTrue(scanner.scan(dir.resolve("nope.toml").toString()).isEmpty());
    }

    @Test
    @DisplayName("不支持的格式（yaml 等）：交给 frp 自己判断")
    void unsupportedFormat(@TempDir Path dir) throws IOException {
        final Path config = dir.resolve("frps.yaml");
        Files.writeString(config, "bindPort: 7000\n", StandardCharsets.UTF_8);

        assertTrue(scanner.scan(config.toString()).isEmpty());
    }

    @Test
    @DisplayName("字段中文名用于冲突提示")
    void labels() {
        assertEquals("服务监听端口 bindPort", FrpsPortScanner.label("bindPort"));
        assertEquals("面板端口 webServer.port", FrpsPortScanner.label("webServer.port"));
        assertEquals("unknown", FrpsPortScanner.label("unknown"));
    }
}
