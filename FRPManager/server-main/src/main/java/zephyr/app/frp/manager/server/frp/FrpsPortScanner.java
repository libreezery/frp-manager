package zephyr.app.frp.manager.server.frp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 扫描一份 frps 配置里所有会占用本机端口的字段。
 *
 * 为什么需要：同一台机器可以跑多个 frps（本项目支持多档案并行），
 * 但端口是全机唯一资源——只要有一个字段撞上，第二个进程就起不来。
 * 启动前把每个字段都比一遍，比等 frp 自己报「bind: address already in use」好定位得多。
 *
 * 覆盖的字段（frp 里全部监听端口的项）：
 * bindPort / vhostHTTPPort / vhostHTTPSPort / kcpBindPort / quicBindPort / webServer.port
 *
 * 解析失败或值为 0（frp 里 0 表示不启用/随机）时不放进结果，交给 frp 自己判断，不误拦启动。
 *
 * @author BREEZE
 */
@Component
public class FrpsPortScanner {

    private static final Logger log = LoggerFactory.getLogger(FrpsPortScanner.class);

    /** 会占用本机端口的字段，顺序即提示里的展示顺序 */
    public static final List<String> FIELDS = List.of(
            "bindPort", "vhostHTTPPort", "vhostHTTPSPort", "kcpBindPort", "quicBindPort", "webServer.port");

    /** 字段 → 中文名（提示里要让人一眼看出是哪个配置项） */
    private static final Map<String, String> LABELS = Map.of(
            "bindPort", "服务监听端口 bindPort",
            "vhostHTTPPort", "HTTP 端口 vhostHTTPPort",
            "vhostHTTPSPort", "HTTPS 端口 vhostHTTPSPort",
            "kcpBindPort", "KCP 端口 kcpBindPort",
            "quicBindPort", "QUIC 端口 quicBindPort",
            "webServer.port", "面板端口 webServer.port");

    private final ObjectMapper objectMapper;

    public FrpsPortScanner(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 读一份配置的监听端口，返回「字段 → 端口」。
     * 1) 路径为空/文件不存在 → 空 Map；
     * 2) .json（表单生成）与 .toml（用户自带）都支持，其它格式返回空（不误拦）；
     * 3) 任何解析异常都吞掉：预检只是锦上添花，不能因为读不到配置就不让启动。
     */
    public Map<String, Integer> scan(String configPath) {
        final Map<String, Integer> ports = new LinkedHashMap<>();
        final Path config = normalizePath(configPath);
        if (config == null || !Files.isRegularFile(config)) {
            return ports;
        }
        try {
            final String text = Files.readString(config, StandardCharsets.UTF_8);
            if (config.getFileName().toString().toLowerCase().endsWith(".json")) {
                fillFromJson(ports, text);
            } else if (config.getFileName().toString().toLowerCase().endsWith(".toml")) {
                fillFromToml(ports, text);
            }
        } catch (IOException | RuntimeException ex) {
            log.debug("读取配置端口失败（忽略预检）: {}", config, ex);
        }
        return ports;
    }

    /** JSON 配置：顶层字段 + webServer.port */
    private void fillFromJson(Map<String, Integer> ports, String text) throws IOException {
        final Map<String, Object> parsed = objectMapper.readValue(
                text, new TypeReference<LinkedHashMap<String, Object>>() {});
        for (String field : FIELDS) {
            if ("webServer.port".equals(field)) {
                final Object section = parsed.get("webServer");
                putPort(ports, field, section instanceof Map ? ((Map<?, ?>) section).get("port") : null);
            } else {
                putPort(ports, field, parsed.get(field));
            }
        }
    }

    /** TOML 配置：根级字段 + [webServer] 段 */
    private void fillFromToml(Map<String, Integer> ports, String text) {
        final TomlLite.TomlDocument document = TomlLite.parse(text);
        for (String field : FIELDS) {
            if ("webServer.port".equals(field)) {
                putPort(ports, field, document.sectionNumber("webServer", "port"));
            } else {
                putPort(ports, field, document.rootNumber(field));
            }
        }
    }

    /** 字段中文名（未知字段原样返回） */
    public static String label(String field) {
        return LABELS.getOrDefault(field, field);
    }

    /** 只有合法正数端口才记录（0/负/null 视为未启用） */
    private void putPort(Map<String, Integer> ports, String field, Object value) {
        final int port = asInt(value);
        if (port > 0 && port <= 65535) {
            ports.put(field, port);
        }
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

    /** 路径规范化：空返回 null */
    private Path normalizePath(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        return Paths.get(raw.trim()).toAbsolutePath().normalize();
    }
}
