package zephyr.app.frp.manager.server.frp.admin;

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
import zephyr.app.frp.manager.server.entity.FrpProfile;

/**
 * AdminEndpointResolver 单元测试：监控能不能连上面板，全看这里解析得对不对。
 *
 * 重点覆盖三类真实配置：
 * 1) 用户自带的 toml（服务器上最常见）——必须能从 [webServer] 段拿到端口与账号；
 * 2) 面板开了 TLS（[webServer.tls] 是独立分节，不在 webServer 里）——要识别成 https；
 * 3) 表单生成的 json——tls 是 webServer 里的子对象。
 *
 * 只测「本地文件」来源，所以 ManagedConfigStore 传 null（MANAGED 分支不走）。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class AdminEndpointResolverTest {

    private final AdminEndpointResolver resolver =
            new AdminEndpointResolver(new ObjectMapper(), null);

    @Test
    @DisplayName("TOML：从 [webServer] 段读出端口与账号")
    void resolveTomlPanel(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frps.toml"),
                "bindPort = 7000\n\n[webServer]\nport = 7500\nuser = \"admin\"\npassword = \"secret\"\n",
                StandardCharsets.UTF_8);

        final AdminEndpointProbe probe = resolver.resolve(externalProfile(config));

        assertTrue(probe.isAvailable());
        final AdminEndpoint endpoint = probe.getEndpoint();
        assertEquals(7500, endpoint.getPort());
        assertEquals("admin", endpoint.getUser());
        assertEquals("secret", endpoint.getPassword());
        assertEquals("http://127.0.0.1:7500", endpoint.baseUrl());
        assertFalse(endpoint.isTls());
    }

    @Test
    @DisplayName("TOML：[webServer.tls] 是独立分节，要识别成 https")
    void resolveTomlPanelTls(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frps.toml"),
                "bindPort = 7000\n\n[webServer]\nport = 7500\nuser = \"admin\"\npassword = \"secret\"\n\n"
                        + "[webServer.tls]\ncertFile = \"admin.crt\"\nkeyFile = \"admin.key\"\n",
                StandardCharsets.UTF_8);

        final AdminEndpointProbe probe = resolver.resolve(externalProfile(config));

        assertTrue(probe.isAvailable());
        assertTrue(probe.getEndpoint().isTls());
        assertEquals("https://127.0.0.1:7500", probe.getEndpoint().baseUrl());
    }

    @Test
    @DisplayName("JSON：webServer.tls 子对象存在即按 https")
    void resolveJsonPanelTls(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frps-1.json"),
                "{\"bindPort\":7000,\"webServer\":{\"port\":7500,\"user\":\"a\",\"password\":\"b\","
                        + "\"tls\":{\"certFile\":\"a.crt\"}}}",
                StandardCharsets.UTF_8);

        final AdminEndpointProbe probe = resolver.resolve(externalProfile(config));

        assertTrue(probe.isAvailable());
        assertTrue(probe.getEndpoint().isTls());
    }

    @Test
    @DisplayName("面板监听 0.0.0.0 时按回环地址连（同机场景）")
    void normalizeWildcardAddr(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frps.toml"),
                "bindPort = 7000\n\n[webServer]\naddr = \"0.0.0.0\"\nport = 7500\n",
                StandardCharsets.UTF_8);

        final AdminEndpointProbe probe = resolver.resolve(externalProfile(config));

        assertEquals("http://127.0.0.1:7500", probe.getEndpoint().baseUrl());
    }

    @Test
    @DisplayName("没开面板：给出可执行的提示而不是空结果")
    void missingWebServer(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frps.toml"),
                "bindPort = 7000\n", StandardCharsets.UTF_8);

        final AdminEndpointProbe probe = resolver.resolve(externalProfile(config));

        assertFalse(probe.isAvailable());
        assertTrue(probe.getReason().contains("webServer"));
    }

    @Test
    @DisplayName("不支持的文件格式：明确说只支持 toml / json")
    void unsupportedFormat(@TempDir Path dir) throws IOException {
        final Path config = Files.writeString(dir.resolve("frps.yaml"),
                "bindPort: 7000\n", StandardCharsets.UTF_8);

        final AdminEndpointProbe probe = resolver.resolve(externalProfile(config));

        assertFalse(probe.isAvailable());
        assertTrue(probe.getReason().contains("toml"));
    }

    /** 构造一个「本地文件」来源的档案 */
    private FrpProfile externalProfile(Path config) {
        return FrpProfile.builder()
                .role("frps")
                .name("测试")
                .configMode(FrpProfile.MODE_EXTERNAL)
                .configPath(config.toString())
                .build();
    }
}
