package zephyr.app.frp.manager.server.frp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * TomlLite 单元测试：覆盖 frps / frpc 真实配置会用到的语法子集。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class TomlLiteTest {

    @Test
    @DisplayName("解析根键值与注释")
    void parseRootValues() {
        final String text = "# 服务端\nbindPort = 7000  # 监听端口\nvhostHTTPPort = 8080\n";
        final TomlLite.TomlDocument document = TomlLite.parse(text);

        assertEquals(Long.valueOf(7000), document.rootNumber("bindPort"));
        assertEquals(Long.valueOf(8080), document.rootNumber("vhostHTTPPort"));
    }

    @Test
    @DisplayName("解析 [section] 段内键值")
    void parseSection() {
        final String text = "bindPort = 7000\n[webServer]\naddr = \"0.0.0.0\"\nport = 7500\n"
                + "[auth]\ntoken = \"secret-token\"\n";
        final TomlLite.TomlDocument document = TomlLite.parse(text);

        assertEquals(Long.valueOf(7500), document.sectionNumber("webServer", "port"));
        assertEquals("0.0.0.0", document.sectionString("webServer", "addr"));
        assertEquals("secret-token", document.sectionString("auth", "token"));
    }

    @Test
    @DisplayName("解析 [[proxies]] 数组表与字符串数组")
    void parseProxies() {
        final String text = "serverAddr = \"127.0.0.1\"\nserverPort = 7000\n\n"
                + "[[proxies]]\nname = \"test-tcp\"\ntype = \"tcp\"\nlocalIP = \"127.0.0.1\"\n"
                + "localPort = 22\nremotePort = 6000\n\n"
                + "[[proxies]]\nname = \"web\"\ntype = \"http\"\nlocalPort = 8080\n"
                + "customDomains = [\"a.example.com\", \"b.example.com\"]\n";

        final TomlLite.TomlDocument document = TomlLite.parse(text);
        final List<Map<String, Object>> proxies = document.arrayTables("proxies");

        assertEquals(2, proxies.size());
        assertEquals("test-tcp", proxies.get(0).get("name"));
        assertEquals(Long.valueOf(6000), proxies.get(0).get("remotePort"));
        assertEquals("http", proxies.get(1).get("type"));
        assertTrue(proxies.get(1).get("customDomains") instanceof List);
        assertEquals(2, ((List<?>) proxies.get(1).get("customDomains")).size());
    }

    @Test
    @DisplayName("空文本与非法行不抛异常")
    void tolerateInvalidInput() {
        assertNotNull(TomlLite.parse(null).rootSection());
        assertTrue(TomlLite.parse("").rootSection().isEmpty());
        final TomlLite.TomlDocument document = TomlLite.parse("这不是 toml 行\nbindPort = 1\n");
        assertEquals(Long.valueOf(1), document.rootNumber("bindPort"));
        assertFalse(document.rootSection().containsKey("这不是 toml 行"));
    }

    @Test
    @DisplayName("toMap：嵌套分节按点号展开，数组表转 List（供用表单编辑）")
    void toMapNestedSectionsAndArrayTables() {
        final String text = "bindPort = 7000\n"
                + "vhostHTTPPort = 8080\n\n"
                + "[webServer]\nport = 7500\nuser = \"admin\"\n\n"
                + "[webServer.tls]\ncertFile = \"admin.crt\"\nkeyFile = \"admin.key\"\n\n"
                + "[[proxies]]\nname = \"ssh\"\ntype = \"tcp\"\nlocalPort = 22\nremotePort = 6000\n\n"
                + "[[proxies]]\nname = \"web\"\ntype = \"http\"\ncustomDomains = [\"a.com\", \"b.com\"]\n";

        final Map<String, Object> map = TomlLite.parse(text).toMap();

        // 根级标量
        assertEquals(Long.valueOf(7000), map.get("bindPort"));
        assertEquals(Long.valueOf(8080), map.get("vhostHTTPPort"));

        // [webServer] 与 [webServer.tls] 级联成嵌套 Map
        assertTrue(map.get("webServer") instanceof Map);
        final Map<?, ?> webServer = (Map<?, ?>) map.get("webServer");
        assertEquals(Long.valueOf(7500), webServer.get("port"));
        assertEquals("admin", webServer.get("user"));
        assertTrue(webServer.get("tls") instanceof Map);
        assertEquals("admin.crt", ((Map<?, ?>) webServer.get("tls")).get("certFile"));

        // [[proxies]] 转 List<Map>，字段与数组值保持原样
        assertTrue(map.get("proxies") instanceof List);
        final List<?> proxies = (List<?>) map.get("proxies");
        assertEquals(2, proxies.size());
        assertEquals("ssh", ((Map<?, ?>) proxies.get(0)).get("name"));
        assertEquals(Long.valueOf(6000), ((Map<?, ?>) proxies.get(0)).get("remotePort"));
        assertTrue(((Map<?, ?>) proxies.get(1)).get("customDomains") instanceof List);
    }
}
