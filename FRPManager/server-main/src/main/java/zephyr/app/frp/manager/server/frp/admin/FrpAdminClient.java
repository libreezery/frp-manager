package zephyr.app.frp.manager.server.frp.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.server.dto.monitor.ProxyStatDTO;
import zephyr.app.frp.manager.server.dto.monitor.TrafficTrendDTO;

/**
 * frps 内置面板（webServer）的只读客户端。
 *
 * 为什么用 HttpURLConnection 而不是 RestTemplate：这里只要几个 GET + Basic Auth，
 * 且必须能精确控制超时（面板就在本机，2~3 秒没回应就当挂了一律不阻塞页面）。
 * 不引入额外依赖，也不改动全局 HTTP 配置。
 *
 * 用到的面板接口（frp 各版本稳定）：
 * - GET /api/serverinfo      服务端信息（版本、端口）
 * - GET /api/proxy/{type}    某类型代理的运行状态（在线/连接数/今日流量）
 * - GET /api/traffic/{name}  单个代理按天的流量数组
 *
 * 面板如果配了 TLS（[webServer.tls]），自动改用 https；面板证书基本是自签的，
 * 所以走一个只用于该场景的宽松 SSL 上下文——它只连用户自己配置的本机/内网面板，
 * 不用于任何外部通信。
 *
 * 失败统一抛 {@link AdminApiException}，由调用方翻译成页面提示。
 *
 * @author BREEZE
 */
@Component
public class FrpAdminClient {

    private static final Logger log = LoggerFactory.getLogger(FrpAdminClient.class);

    /** 面板支持的代理类型（frp 每种类型一个列表接口） */
    public static final List<String> PROXY_TYPES = List.of(
            "tcp", "udp", "http", "https", "stcp", "xtcp", "sudp", "tcpmux");

    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("MM-dd");

    /** 面板 TLS 用的宽松 SSL 上下文（自签证书场景，见类注释）；构建失败则为 null，走默认校验 */
    private static final SSLContext PANEL_TLS = buildLooseTls();

    private final ObjectMapper objectMapper;

    /** 面板请求超时（毫秒）：本机通信，超过这个数基本就是没开或卡住 */
    private final int timeoutMs;

    public FrpAdminClient(
            ObjectMapper objectMapper,
            @Value("${app.monitor.timeout-ms:2500}") int timeoutMs) {
        this.objectMapper = objectMapper;
        this.timeoutMs = timeoutMs;
    }

    /** 服务端信息（版本、各监听端口），原样返回面板字段 */
    public Map<String, Object> serverInfo(AdminEndpoint endpoint) {
        return getJson(endpoint, "/api/serverinfo");
    }

    /** 某类型下的全部代理运行状态 */
    public List<ProxyStatDTO> listProxies(AdminEndpoint endpoint, String type) {
        final Map<String, Object> body = getJson(endpoint, "/api/proxy/" + type);
        final List<ProxyStatDTO> rows = new ArrayList<>();
        final Object raw = body.get("proxies");
        if (!(raw instanceof List)) {
            return rows;
        }
        for (Object element : (List<?>) raw) {
            if (element instanceof Map) {
                rows.add(toStat(type, (Map<?, ?>) element));
            }
        }
        return rows;
    }

    /** 单个代理按天的流量（面板只给数字，日期标签按「末尾是今天」补齐） */
    public TrafficTrendDTO traffic(AdminEndpoint endpoint, String name) {
        final Map<String, Object> body = getJson(endpoint, "/api/traffic/" + encode(name));
        final List<Long> in = longList(body.get("trafficIn"));
        final List<Long> out = longList(body.get("trafficOut"));
        final int size = Math.max(in.size(), out.size());
        final LocalDate today = LocalDate.now();
        final List<String> labels = new ArrayList<>();
        for (int i = size - 1; i >= 0; i--) {
            labels.add(today.minusDays(i).format(DAY_LABEL));
        }
        return TrafficTrendDTO.builder()
                .name(name)
                .labels(labels)
                .trafficIn(in)
                .trafficOut(out)
                .totalIn(in.stream().mapToLong(Long::longValue).sum())
                .totalOut(out.stream().mapToLong(Long::longValue).sum())
                .build();
    }

    /** 面板原始 JSON → 一行代理状态 */
    private ProxyStatDTO toStat(String type, Map<?, ?> item) {
        final String status = text(item.get("status"));
        final Map<?, ?> conf = item.get("conf") instanceof Map ? (Map<?, ?>) item.get("conf") : Map.of();
        return ProxyStatDTO.builder()
                .name(text(item.get("name")))
                .type(type)
                .status(status)
                .online("online".equalsIgnoreCase(status == null ? "" : status))
                .curConns(longValue(item.get("curConns")))
                .todayTrafficIn(longValue(item.get("todayTrafficIn")))
                .todayTrafficOut(longValue(item.get("todayTrafficOut")))
                .lastStartTime(text(item.get("lastStartTime")))
                .lastCloseTime(text(item.get("lastCloseTime")))
                .clientVersion(text(item.get("clientVersion")))
                .remotePort(conf.get("remotePort"))
                .customDomains(joined(conf.get("customDomains")))
                .build();
    }

    /** 发一个带 Basic Auth 的 GET，返回解析后的 JSON 对象 */
    private Map<String, Object> getJson(AdminEndpoint endpoint, String path) {
        final String url = endpoint.baseUrl() + path;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setRequestProperty("Accept", "application/json");
            applyLooseTls(connection);
            if (endpoint.hasAuth()) {
                connection.setRequestProperty("Authorization", "Basic " + credentials(endpoint));
            }
            final int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_UNAUTHORIZED || status == HttpURLConnection.HTTP_FORBIDDEN) {
                throw new AdminApiException(
                        "面板拒绝访问（HTTP " + status + "），检查 webServer.user / webServer.password 是否与配置一致",
                        status);
            }
            if (status != HttpURLConnection.HTTP_OK) {
                throw new AdminApiException("面板接口 " + path + " 返回 HTTP " + status, status);
            }
            return objectMapper.readValue(readBody(connection), new TypeReference<Map<String, Object>>() {});
        } catch (SocketTimeoutException ex) {
            throw new AdminApiException("面板响应超时（" + endpoint.displayUrl() + "），可能 frps 正忙或面板未开启", 0, ex);
        } catch (ConnectException ex) {
            throw new AdminApiException(
                    "连不上面板 " + endpoint.displayUrl() + "：确认 frps 正在运行、webServer.port 未被占用", 0, ex);
        } catch (IOException ex) {
            log.warn("调用 frps 面板失败: {}", url, ex);
            throw new AdminApiException("读取面板数据失败：" + ex.getMessage(), 0, ex);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** 读响应体（UTF-8） */
    private String readBody(HttpURLConnection connection) throws IOException {
        try (InputStream in = connection.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** 面板走 https 时套上宽松 SSL（自签证书）：只影响面板请求，不改全局 HTTPS */
    private void applyLooseTls(HttpURLConnection connection) {
        if (!(connection instanceof HttpsURLConnection) || PANEL_TLS == null) {
            return;
        }
        final HttpsURLConnection https = (HttpsURLConnection) connection;
        https.setSSLSocketFactory(PANEL_TLS.getSocketFactory());
        https.setHostnameVerifier((host, session) -> true);
    }

    /** 构建「信任所有证书」的 TLS 上下文：面板多为自签证书，且只连自己配置的面板 */
    private static SSLContext buildLooseTls() {
        try {
            final TrustManager[] managers = new TrustManager[] {new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                    // 只作为客户端发起请求，不做客户端证书校验
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                    // 面板证书是自签的，无法用默认信任链校验
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            final SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, managers, new SecureRandom());
            return context;
        } catch (Exception ex) {
            log.warn("初始化面板 TLS 上下文失败，https 面板将走默认证书校验", ex);
            return null;
        }
    }

    /** Basic Auth 凭据值 */
    private String credentials(AdminEndpoint endpoint) {
        final String raw = endpoint.getUser() + ":" + endpoint.getPassword();
        return Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /** 代理名可能含中文/空格，需 URL 编码（+ 在路径里要换成 %20） */
    private String encode(String name) {
        return URLEncoder.encode(name == null ? "" : name, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** JSON 数组 → long 列表（非数字按 0 处理） */
    private List<Long> longList(Object value) {
        final List<Long> values = new ArrayList<>();
        if (value instanceof List) {
            for (Object element : (List<?>) value) {
                values.add(longValue(element));
            }
        }
        return values;
    }

    /** 任意值转 long（取不到按 0） */
    private long longValue(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    /** 任意值转字符串（null → null） */
    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** 字符串数组拼成逗号分隔文本 */
    private String joined(Object value) {
        if (value instanceof List) {
            final List<?> list = (List<?>) value;
            return list.isEmpty()
                    ? null
                    : String.join(", ", list.stream().map(String::valueOf).toArray(String[]::new));
        }
        return text(value);
    }
}
