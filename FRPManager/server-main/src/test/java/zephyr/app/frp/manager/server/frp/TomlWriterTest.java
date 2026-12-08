package zephyr.app.frp.manager.server.frp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * TomlWriter 单元测试：验证「JSON 结构 → TOML 文本」能覆盖 frp 配置用到的语法，
 * 且与 TomlLite 解析出的结构互逆（写回原文件的前提）。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class TomlWriterTest {

    @Test
    @DisplayName("frpc 真实配置：解析 → 渲染 → 再解析，结构一致")
    void roundTripFrpcSample() {
        final String text = "serverAddr = \"127.0.0.1\"\n"
                + "serverPort = 7000\n"
                + "\n"
                + "[[proxies]]\n"
                + "name = \"test-tcp\"\n"
                + "type = \"tcp\"\n"
                + "localIP = \"127.0.0.1\"\n"
                + "localPort = 22\n"
                + "remotePort = 6000\n";

        final Map<String, Object> first = TomlLite.parse(text).toMap();
        final Map<String, Object> second = TomlLite.parse(TomlWriter.render(first)).toMap();

        assertEquals(first, second);
    }

    @Test
    @DisplayName("多级分节 + 布尔 + 浮点 + 字符串数组都能往返")
    void roundTripNestedSections() {
        final String text = "bindPort = 7000\n"
                + "transport.tcpMux = true\n"
                + "[webServer]\n"
                + "addr = \"0.0.0.0\"\n"
                + "port = 7500\n"
                + "[webServer.tls]\n"
                + "certFile = \"/etc/frp/server.crt\"\n"
                + "[auth]\n"
                + "token = \"secret\"\n"
                + "allowPorts = [\"80\", \"443\"]\n"
                + "[log]\n"
                + "level = \"info\"\n"
                + "ratio = 0.5\n";

        final Map<String, Object> first = TomlLite.parse(text).toMap();
        final String rendered = TomlWriter.render(first);
        final Map<String, Object> second = TomlLite.parse(rendered).toMap();

        assertEquals(first, second);
        assertTrue(rendered.contains("[webServer.tls]"), "嵌套分节应写成点号表头：\n" + rendered);
    }

    @Test
    @DisplayName("多个 [[proxies]] 元素逐个写出，段头不重复合并")
    void renderMultipleArrayTables() {
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("serverPort", 7000L);
        final List<Map<String, Object>> proxies = new ArrayList<>();
        proxies.add(proxy("tcp-1", "tcp"));
        proxies.add(proxy("http-1", "http"));
        root.put("proxies", proxies);

        final String rendered = TomlWriter.render(root);

        assertEquals(2, occurrences(rendered, "[[proxies]]"));
        assertEquals(2, TomlLite.parse(rendered).toMap().size());
        assertEquals(2, TomlLite.parse(rendered).arrayTables("proxies").size());
    }

    @Test
    @DisplayName("标量写在段头之前，子表排在后面（TOML 的键归属要求）")
    void scalarsComeBeforeTables() {
        final Map<String, Object> root = new LinkedHashMap<>();
        final Map<String, Object> section = new LinkedHashMap<>();
        section.put("port", 7500L);
        root.put("webServer", section);
        root.put("bindPort", 7000L);

        final String rendered = TomlWriter.render(root);

        assertTrue(rendered.indexOf("bindPort") < rendered.indexOf("[webServer]"), rendered);
    }

    @Test
    @DisplayName("null 视为未填写直接跳过；需要引号的键会加引号")
    void skipNullAndQuoteDirtyKeys() {
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("serverAddr", "1.2.3.4");
        root.put("emptyValue", null);
        root.put("dirty key", "x");

        final String rendered = TomlWriter.render(root);

        assertFalse(rendered.contains("emptyValue"), rendered);
        assertTrue(rendered.contains("\"dirty key\" = \"x\""), rendered);
        assertEquals(2, TomlLite.parse(rendered).toMap().size());
    }

    @Test
    @DisplayName("空配置渲染为空串，不写坏文件")
    void renderEmptyConfig() {
        assertEquals("", TomlWriter.render(new LinkedHashMap<>()));
        assertEquals("", TomlWriter.render(null));
    }

    /** 造一个代理元素 */
    private static Map<String, Object> proxy(String name, String type) {
        final Map<String, Object> proxy = new LinkedHashMap<>();
        proxy.put("name", name);
        proxy.put("type", type);
        proxy.put("localPort", 22L);
        return proxy;
    }

    /** 统计子串出现次数 */
    private static int occurrences(String text, String token) {
        int count = 0;
        int index = text.indexOf(token);
        while (index >= 0) {
            count++;
            index = text.indexOf(token, index + token.length());
        }
        return count;
    }
}
