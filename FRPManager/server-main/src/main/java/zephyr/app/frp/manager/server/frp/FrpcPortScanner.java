package zephyr.app.frp.manager.server.frp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 扫描一份 frpc 配置里「会占用端口」的信息：它连哪台 frps（serverAddr:serverPort），
 * 以及每个代理申请了哪个 remotePort。
 *
 * 为什么要它：remotePort 不是 frpc 自己监听，而是**frps 在它所在的机器上监听**。
 * 因此同一个 frps 上 remotePort 只能分配一次；而 frps 就在本机时，这些端口还会和
 * frps 的其它监听端口、以及别的本机 frpc 的 remotePort 抢同一个端口。
 * 两种情况都要能提前发现，所以必须先按「归属哪台 frps」把信息读出来。
 *
 * 解析失败一律返回空结果（不误拦启动，交给 frp 自己报错）。
 *
 * @author BREEZE
 */
@Component
public class FrpcPortScanner {

    private static final Logger log = LoggerFactory.getLogger(FrpcPortScanner.class);

    /** 视作「本机」的 serverAddr 写法（大小写与 IPv6 方括号都归一） */
    private static final List<String> LOOPBACK = List.of(
            "127.0.0.1", "localhost", "::1", "0.0.0.0", "::", "[::1]", "", "::ffff:127.0.0.1");

    /** 需要 frps 分配 remotePort 的代理类型（其余类型靠域名或 P2P，不占固定端口） */
    private static final List<String> REMOTE_PORT_TYPES = List.of("tcp", "udp", "sudp");

    private final ObjectMapper objectMapper;

    public FrpcPortScanner(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 读一份 frpc 配置。
     * 1) 路径为空/文件不存在 → 空结果；
     * 2) .json（表单生成）与 .toml（用户自带）都支持；
     * 3) 代理只收需要 remotePort 的类型，端口非正数的忽略。
     */
    public FrpcConfigPorts scan(String configPath) {
        final Path config = normalizePath(configPath);
        if (config == null || !Files.isRegularFile(config)) {
            return FrpcConfigPorts.empty();
        }
        try {
            final String text = Files.readString(config, StandardCharsets.UTF_8);
            final String fileName = config.getFileName().toString().toLowerCase(Locale.ROOT);
            if (fileName.endsWith(".json")) {
                return fromJson(text);
            }
            if (fileName.endsWith(".toml")) {
                return fromToml(text);
            }
        } catch (IOException | RuntimeException ex) {
            log.debug("读取 frpc 配置端口失败（忽略预检）: {}", config, ex);
        }
        return FrpcConfigPorts.empty();
    }

    /** JSON 配置：顶层 serverAddr/serverPort + proxies[] */
    private FrpcConfigPorts fromJson(String text) throws IOException {
        final Map<String, Object> parsed = objectMapper.readValue(
                text, new TypeReference<LinkedHashMap<String, Object>>() {});
        final String serverAddr = text(parsed.get("serverAddr"));
        final int serverPort = asInt(parsed.get("serverPort"));
        final List<ProxyPort> proxies = new ArrayList<>();
        final Object raw = parsed.get("proxies");
        if (raw instanceof List) {
            for (Object element : (List<?>) raw) {
                if (element instanceof Map) {
                    final Map<?, ?> item = (Map<?, ?>) element;
                    addProxy(proxies, text(item.get("name")), text(item.get("type")), item.get("remotePort"));
                }
            }
        }
        return new FrpcConfigPorts(serverAddr, serverPort, proxies);
    }

    /** TOML 配置：根键 serverAddr/serverPort + [[proxies]] 数组表 */
    private FrpcConfigPorts fromToml(String text) {
        final TomlLite.TomlDocument document = TomlLite.parse(text);
        final Long serverPort = document.rootNumber("serverPort");
        final List<ProxyPort> proxies = new ArrayList<>();
        for (Map<String, Object> table : document.arrayTables("proxies")) {
            addProxy(proxies, text(table.get("name")), text(table.get("type")), table.get("remotePort"));
        }
        return new FrpcConfigPorts(
                document.rootString("serverAddr"),
                serverPort == null ? 0 : serverPort.intValue(),
                proxies);
    }

    /** 只收需要 remotePort 的代理；type 缺省按 tcp 处理（frp 的默认值） */
    private void addProxy(List<ProxyPort> target, String name, String type, Object remotePort) {
        final String normalizedType = type == null || type.trim().isEmpty()
                ? "tcp"
                : type.trim().toLowerCase(Locale.ROOT);
        if (!REMOTE_PORT_TYPES.contains(normalizedType)) {
            return;
        }
        final int port = asInt(remotePort);
        if (port <= 0 || port > 65535) {
            return;
        }
        target.add(new ProxyPort(name == null || name.trim().isEmpty() ? "未命名代理" : name.trim(),
                normalizedType, port));
    }

    /** serverAddr 是否指向本机（只有这些写法能确定 remotePort 占的就是本机端口） */
    public static boolean isLoopback(String serverAddr) {
        final String value = serverAddr == null ? "" : serverAddr.trim().toLowerCase(Locale.ROOT);
        return LOOPBACK.contains(value);
    }

    /** 任意值转 int（取不到为 0） */
    private int asInt(Object value) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ex) {
                return 0;
            }
        }
        return 0;
    }

    /** 任意值转字符串（null → null） */
    private String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** 路径规范化：空返回 null */
    private Path normalizePath(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        return Paths.get(raw.trim()).toAbsolutePath().normalize();
    }

    /** 一个申请了 remotePort 的代理（不可变） */
    public static final class ProxyPort {

        private final String name;
        private final String type;
        private final int port;

        ProxyPort(String name, String type, int port) {
            this.name = name;
            this.type = type;
            this.port = port;
        }

        public String getName() {
            return name;
        }

        public String getType() {
            return type;
        }

        public int getPort() {
            return port;
        }
    }

    /** 一份 frpc 配置的端口画像（不可变） */
    public static final class FrpcConfigPorts {

        private final String serverAddr;
        private final int serverPort;
        private final boolean loopback;
        private final List<ProxyPort> proxies;

        FrpcConfigPorts(String serverAddr, int serverPort, List<ProxyPort> proxies) {
            this.serverAddr = serverAddr == null ? "" : serverAddr.trim();
            this.serverPort = serverPort;
            // 显式限定外部类的静态方法，避免与实例方法同名时被遮蔽
            this.loopback = FrpcPortScanner.isLoopback(this.serverAddr);
            this.proxies = proxies == null ? new ArrayList<>() : proxies;
        }

        /** 读不到配置时的空结果 */
        public static FrpcConfigPorts empty() {
            return new FrpcConfigPorts("", 0, new ArrayList<>());
        }

        public String getServerAddr() {
            return serverAddr;
        }

        public int getServerPort() {
            return serverPort;
        }

        /** remotePort 是否落在本机（serverAddr 指向本机） */
        /** remotePort 是否落在本机（serverAddr 指向本机）；名字刻意与静态方法 isLoopback(String) 区分，避免遮蔽 */
        public boolean isLocalTarget() {
            return loopback;
        }

        public List<ProxyPort> getProxies() {
            return proxies;
        }

        /**
         * 归属哪台 frps 的标识：本机地址只按端口区分
         * （127.0.0.1 与 localhost 是同一台机器，不该算两个目标）。
         */
        public String targetKey() {
            return (loopback ? "loopback" : serverAddr.toLowerCase(Locale.ROOT)) + ":" + serverPort;
        }

        /** 展示用目标：serverAddr:serverPort */
        public String targetText() {
            final String host = serverAddr.isEmpty() ? "127.0.0.1" : serverAddr;
            return host + ":" + serverPort;
        }
    }
}
