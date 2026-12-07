package zephyr.app.frp.manager.server.frp.admin;

/**
 * frps 内置面板（webServer 段）的访问端点。
 *
 * 为什么单独一个类：面板地址/端口/账号/密码要从「档案的配置内容」里解析出来，
 * 解析结果被 {@link FrpAdminClient} 使用。凭据只在这里流转，**任何 DTO 都不回传前端**。
 *
 * @author BREEZE
 */
public class AdminEndpoint {

    /** 面板只监听本机通配地址时，实际连接用回环地址 */
    private static final String LOOPBACK = "127.0.0.1";

    private final String host;
    private final int port;
    private final String user;
    private final String password;
    /** 面板是否配了 TLS（[webServer.tls]）：配了就用 https 访问，否则 http */
    private final boolean tls;

    public AdminEndpoint(String host, int port, String user, String password) {
        this(host, port, user, password, false);
    }

    public AdminEndpoint(String host, int port, String user, String password, boolean tls) {
        this.host = normalizeHost(host);
        this.port = port;
        this.user = user == null ? "" : user;
        this.password = password == null ? "" : password;
        this.tls = tls;
    }

    /** 面板监听地址归一化：空 / 0.0.0.0 / :: / ::0 都当本机（管理台与 frps 同机运行） */
    public static String normalizeHost(String raw) {
        if (raw == null) {
            return LOOPBACK;
        }
        final String value = raw.trim();
        if (value.isEmpty() || "0.0.0.0".equals(value) || "::".equals(value) || "::0".equals(value)) {
            return LOOPBACK;
        }
        // IPv6 字面量要带方括号才能放进 URL
        return value.contains(":") && !value.startsWith("[") ? "[" + value + "]" : value;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getUser() {
        return user;
    }

    public String getPassword() {
        return password;
    }

    public boolean isTls() {
        return tls;
    }

    /** 是否配置了面板账号（frp 允许匿名面板，此时不带 Authorization 头） */
    public boolean hasAuth() {
        return !user.isEmpty();
    }

    /** 面板根地址，如 http://127.0.0.1:7500；配了 TLS 则是 https */
    public String baseUrl() {
        return (tls ? "https://" : "http://") + host + ":" + port;
    }

    /** 展示用地址（不含凭据，可以给前端看） */
    public String displayUrl() {
        return baseUrl();
    }
}
