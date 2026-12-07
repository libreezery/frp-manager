package zephyr.app.frp.manager.server.frp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 表单生成配置的语义校验：JSON 结构合法≠FRP 能用，这里补上业务规则。
 * 校验只返回错误列表（空表示通过），不修改入参；落盘由 ManagedConfigStore 直接写 JSON。
 *
 * frps 必填：bindPort(1-65535)；可选：vhostHTTPPort / webServer.port / auth.token
 * frpc 必填：serverAddr、serverPort(1-65535)；proxies 每项：name(唯一)、type、localPort，
 *             tcp/udp 还需 remotePort，http/https 还需 customDomains。
 *
 * @author BREEZE
 */
@Component
public class ManagedConfigValidator {

    private static final Set<String> PROXY_TYPES = new LinkedHashSet<>(
            Arrays.asList("tcp", "udp", "http", "https", "stcp", "xtcp", "sudp", "tcpmux"));

    /** 需要远端端口的协议 */
    private static final Set<String> PORT_BASED_TYPES = new LinkedHashSet<>(Arrays.asList("tcp", "udp", "sudp"));

    /** 需要域名的协议 */
    private static final Set<String> DOMAIN_BASED_TYPES = new LinkedHashSet<>(Arrays.asList("http", "https", "tcpmux"));

    /** 校验配置；返回错误列表（空 = 通过） */
    public List<String> validate(String role, Map<String, Object> config) {
        final List<String> errors = new ArrayList<>();
        if (config == null || config.isEmpty()) {
            errors.add("配置内容不能为空");
            return errors;
        }
        if (ProfileInspector.ROLE_FRPS.equals(role)) {
            validateFrps(config, errors);
        } else {
            validateFrpc(config, errors);
        }
        return errors;
    }

    /** 新建档案时填入的默认 JSON 模板，降低上手成本 */
    public Map<String, Object> template(String role) {
        final Map<String, Object> config = new LinkedHashMap<>();
        if (ProfileInspector.ROLE_FRPS.equals(role)) {
            config.put("bindPort", 7000);
            final Map<String, Object> webServer = new LinkedHashMap<>();
            webServer.put("port", 7500);
            config.put("webServer", webServer);
            return config;
        }
        config.put("serverAddr", "127.0.0.1");
        config.put("serverPort", 7000);
        final Map<String, Object> proxy = new LinkedHashMap<>();
        proxy.put("name", "example-tcp");
        proxy.put("type", "tcp");
        proxy.put("localIP", "127.0.0.1");
        proxy.put("localPort", 22);
        proxy.put("remotePort", 6000);
        config.put("proxies", new ArrayList<>(Arrays.asList(proxy)));
        return config;
    }

    /** frps：端口必填且合法，webServer 若存在必须是对象 */
    private void validateFrps(Map<String, Object> config, List<String> errors) {
        checkPort(config.get("bindPort"), "bindPort", true, errors);
        checkPort(config.get("vhostHTTPPort"), "vhostHTTPPort", false, errors);
        checkPort(config.get("kcpBindPort"), "kcpBindPort", false, errors);
        final Object webServer = config.get("webServer");
        if (webServer != null && !(webServer instanceof Map)) {
            errors.add("webServer 必须是对象，如 {\"port\": 7500}");
        } else if (webServer instanceof Map) {
            @SuppressWarnings("unchecked")
            final Map<String, Object> section = (Map<String, Object>) webServer;
            checkPort(section.get("port"), "webServer.port", false, errors);
            checkPanelAuth(section, errors);
        }
        checkToken(config, errors);
    }

    /**
     * 面板鉴权字段校验：user / password 可以都不填（frp 允许匿名面板，运行时会告警），
     * 但不能只填一半——那样 frp 起得来，监控却鉴权失败，用户很难定位。
     */
    private void checkPanelAuth(Map<String, Object> section, List<String> errors) {
        final Object user = section.get("user");
        final Object password = section.get("password");
        if (user != null && !(user instanceof String)) {
            errors.add("webServer.user 必须是字符串");
        }
        if (password != null && !(password instanceof String)) {
            errors.add("webServer.password 必须是字符串");
        }
        final boolean hasUser = user instanceof String && !((String) user).trim().isEmpty();
        final boolean hasPassword = password instanceof String && !((String) password).trim().isEmpty();
        if (hasUser != hasPassword) {
            errors.add("webServer.user 与 webServer.password 需同时填写（面板监控要用）");
        }
    }

    /** frpc：服务器地址/端口必填，代理数组逐项校验 */
    private void validateFrpc(Map<String, Object> config, List<String> errors) {
        final Object serverAddr = config.get("serverAddr");
        if (!(serverAddr instanceof String) || ((String) serverAddr).trim().isEmpty()) {
            errors.add("serverAddr 必填（frps 的地址，可填域名或 IP）");
        }
        checkPort(config.get("serverPort"), "serverPort", true, errors);
        checkToken(config, errors);

        final Object proxies = config.get("proxies");
        if (proxies == null) {
            return;
        }
        if (!(proxies instanceof List)) {
            errors.add("proxies 必须是数组");
            return;
        }
        final List<?> list = (List<?>) proxies;
        final Set<String> names = new LinkedHashSet<>();
        for (int index = 0; index < list.size(); index++) {
            final Object element = list.get(index);
            final String prefix = "第 " + (index + 1) + " 个代理：";
            if (!(element instanceof Map)) {
                errors.add(prefix + "必须是对象");
                continue;
            }
            @SuppressWarnings("unchecked")
            final Map<String, Object> proxy = (Map<String, Object>) element;
            validateProxy(proxy, prefix, names, errors);
        }
    }

    /** 单个代理的规则校验 */
    private void validateProxy(
            Map<String, Object> proxy, String prefix, Set<String> names, List<String> errors) {
        final Object name = proxy.get("name");
        if (!(name instanceof String) || ((String) name).trim().isEmpty()) {
            errors.add(prefix + "name 必填");
        } else if (!names.add((String) name)) {
            errors.add(prefix + "name 与其它代理重复：" + name);
        }

        final Object type = proxy.get("type");
        final String typeText = type instanceof String ? ((String) type).toLowerCase() : "";
        if (!PROXY_TYPES.contains(typeText)) {
            errors.add(prefix + "type 必须是 " + String.join("/", PROXY_TYPES));
        }
        checkPort(proxy.get("localPort"), prefix + "localPort", true, errors);
        if (PORT_BASED_TYPES.contains(typeText)) {
            checkPort(proxy.get("remotePort"), prefix + "remotePort", true, errors);
        }
        if (DOMAIN_BASED_TYPES.contains(typeText)) {
            final Object domains = proxy.get("customDomains");
            if (!(domains instanceof List) || ((List<?>) domains).isEmpty()) {
                errors.add(prefix + "type 为 " + typeText + " 时必须配置 customDomains");
            }
        }
    }

    /** 端口校验：required=false 时允许缺省，但给了就必须是 1-65535 的整数 */
    private void checkPort(Object value, String field, boolean required, List<String> errors) {
        if (value == null) {
            if (required) {
                errors.add(field + " 必填");
            }
            return;
        }
        final Integer port = asPort(value);
        if (port == null) {
            errors.add(field + " 必须是 1-65535 之间的整数");
        }
    }

    /** token 只做类型提示：非字符串会被渲染成奇怪的值 */
    private void checkToken(Map<String, Object> config, List<String> errors) {
        final Object auth = config.get("auth");
        if (auth == null) {
            return;
        }
        if (!(auth instanceof Map)) {
            errors.add("auth 必须是对象，如 {\"token\": \"xxxx\"}");
            return;
        }
        @SuppressWarnings("unchecked")
        final Map<String, Object> section = (Map<String, Object>) auth;
        final Object token = section.get("token");
        if (token != null && !(token instanceof String)) {
            errors.add("auth.token 必须是字符串");
        }
    }

    /** 任意数值/字符串转端口号；非法返回 null */
    private Integer asPort(Object value) {
        int port;
        if (value instanceof Number) {
            final double raw = ((Number) value).doubleValue();
            if (raw != Math.rint(raw)) {
                return null;
            }
            port = (int) raw;
        } else if (value instanceof String) {
            try {
                port = Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        } else {
            return null;
        }
        return port >= 1 && port <= 65535 ? port : null;
    }
}
