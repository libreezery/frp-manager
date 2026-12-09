package zephyr.app.frp.manager.server.frp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 写盘前配置清洗单测：只删管理台自用的代理 remark，其它字段一律原样保留。
 * 由用户执行 mvn test 运行。
 *
 * @author BREEZE
 */
class ConfigSanitizerTest {

    @Test
    @DisplayName("proxies 里的 remark 被剔除，其它字段与顺序保持")
    void stripsRemarkFromProxies() {
        final Map<String, Object> proxy = new LinkedHashMap<>();
        proxy.put("name", "ssh");
        proxy.put("type", "tcp");
        proxy.put("localPort", 22);
        proxy.put("remark", "家里的 NAS");

        final Map<String, Object> config = new LinkedHashMap<>();
        config.put("serverAddr", "1.2.3.4");
        config.put("proxies", new ArrayList<>(Arrays.asList(proxy)));

        final Map<String, Object> cleaned = ConfigSanitizer.forFrp(config);

        @SuppressWarnings("unchecked")
        final Map<String, Object> cleanedProxy = (Map<String, Object>) ((List<?>) cleaned.get("proxies")).get(0);
        assertFalse(cleanedProxy.containsKey("remark"), "remark 必须被剔除，否则 frp 严格解析报未知字段");
        assertEquals("ssh", cleanedProxy.get("name"));
        assertEquals("tcp", cleanedProxy.get("type"));
        assertEquals(22, cleanedProxy.get("localPort"));
        assertEquals(Arrays.asList("name", "type", "localPort"), new ArrayList<>(cleanedProxy.keySet()));
        assertEquals("1.2.3.4", cleaned.get("serverAddr"));
    }

    @Test
    @DisplayName("visitors 条目里的 remark 同样剔除")
    void stripsRemarkFromVisitors() {
        final Map<String, Object> visitor = new LinkedHashMap<>();
        visitor.put("name", "mysql");
        visitor.put("type", "stcp");
        visitor.put("remark", "远程库");

        final Map<String, Object> config = new LinkedHashMap<>();
        config.put("visitors", new ArrayList<>(Arrays.asList(visitor)));

        @SuppressWarnings("unchecked")
        final Map<String, Object> cleanedVisitor =
                (Map<String, Object>) ((List<?>) ConfigSanitizer.forFrp(config).get("visitors")).get(0);
        assertFalse(cleanedVisitor.containsKey("remark"));
        assertEquals("mysql", cleanedVisitor.get("name"));
    }

    @Test
    @DisplayName("不修改入参（库里 config_json 还要保留 remark 给表单回填）")
    void doesNotMutateInput() {
        final Map<String, Object> proxy = new LinkedHashMap<>();
        proxy.put("name", "ssh");
        proxy.put("remark", "备注");
        final List<Object> proxies = new ArrayList<>(Arrays.asList(proxy));
        final Map<String, Object> config = new LinkedHashMap<>();
        config.put("proxies", proxies);

        final Map<String, Object> cleaned = ConfigSanitizer.forFrp(config);

        assertTrue(proxy.containsKey("remark"), "原对象应保持原样");
        assertTrue(config.get("proxies") == proxies, "原列表应保持原样");
        assertSame(proxy, proxies.get(0));
        assertFalse(((Map<?, ?>) ((List<?>) cleaned.get("proxies")).get(0)).containsKey("remark"));
    }

    @Test
    @DisplayName("proxies 不是数组时原样保留；空入参返回空 Map")
    void tolerantInputs() {
        final Map<String, Object> config = new LinkedHashMap<>();
        config.put("proxies", "weird");
        assertSame("weird", ConfigSanitizer.forFrp(config).get("proxies"));

        final Map<String, Object> empty = ConfigSanitizer.forFrp(null);
        assertTrue(empty.isEmpty());
        assertNull(empty.get("proxies"));
    }
}
