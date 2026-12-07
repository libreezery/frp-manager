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
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.common.exception.BizException;
import zephyr.app.frp.manager.server.dto.profile.ProfileValidateResult;

/**
 * 配置文件检查器：只管「一份配置文件」能不能用、里面写了什么。
 * 程序路径已移到系统设置，因此这里不再涉及 exe。
 *
 * 检查项：
 * 1) 文件是否存在（不存在只给 warning，仍允许保存，支持「先建档案、后放文件」）；
 * 2) `.toml` 与 `.json` 都解析关键字段（bindPort / serverAddr / 代理列表）；
 *    表单生成的配置现在是 `.json`，摘要不能因为格式换了就丢；
 * 3) 安全与规范提示（未配置 auth.token、其它格式无法摘要）。
 *
 * @author BREEZE
 */
@Component
public class ProfileInspector {

    private static final Logger log = LoggerFactory.getLogger(ProfileInspector.class);

    public static final String ROLE_FRPS = "frps";
    public static final String ROLE_FRPC = "frpc";

    private final ObjectMapper objectMapper;

    public ProfileInspector(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 检查一份配置文件，返回存在性、配置摘要与非阻断提示 */
    public ProfileValidateResult inspectConfig(String role, String configPath) {
        final String normalizedRole = normalizeRole(role);
        final ProfileValidateResult result = new ProfileValidateResult();
        result.setRole(normalizedRole);

        final Path config = normalizePath(configPath);
        result.setConfigPath(config == null ? null : config.toString());

        final List<String> warnings = new ArrayList<>();
        if (config == null) {
            warnings.add("未填写配置文件路径");
        } else if (!Files.isRegularFile(config)) {
            warnings.add("配置文件不存在：" + config);
        } else {
            result.setConfigExists(true);
            final String fileName = config.getFileName().toString().toLowerCase();
            if (fileName.endsWith(".toml")) {
                fillSummary(normalizedRole, config, result, warnings);
            } else if (fileName.endsWith(".json")) {
                fillJsonSummary(normalizedRole, config, result, warnings);
            } else {
                // 用户指定 yaml 等格式：frp 自己认，只是我们暂不做摘要
                warnings.add("该格式暂不做内容摘要（不影响 frp 读取）");
            }
        }

        result.setWarnings(warnings);
        return result;
    }

    /** 读取配置文件并填充摘要（读失败降级为 warning，不影响保存） */
    private void fillSummary(
            String role, Path config, ProfileValidateResult result, List<String> warnings) {
        try {
            final TomlLite.TomlDocument document =
                    TomlLite.parse(Files.readString(config, StandardCharsets.UTF_8));
            result.setSummary(buildSummary(role, document));
            if (!isTokenConfigured(document)) {
                warnings.add("配置中未设置 auth.token，公网环境下建议开启鉴权");
            }
        } catch (IOException ex) {
            log.warn("读取配置文件失败: {}", config, ex);
            warnings.add("配置文件读取失败，请确认编码为 UTF-8 且有读取权限");
        }
    }

    /** 读取 JSON 配置并填充摘要（表单生成的配置走这里；读失败降级为 warning） */
    private void fillJsonSummary(
            String role, Path config, ProfileValidateResult result, List<String> warnings) {
        try {
            final Map<String, Object> parsed = objectMapper.readValue(
                    Files.readString(config, StandardCharsets.UTF_8),
                    new TypeReference<LinkedHashMap<String, Object>>() {});
            result.setSummary(buildSummaryFromMap(role, parsed));
            if (!tokenConfigured(parsed)) {
                warnings.add("配置中未设置 auth.token，公网环境下建议开启鉴权");
            }
        } catch (IOException ex) {
            log.warn("读取 JSON 配置失败: {}", config, ex);
            warnings.add("配置文件读取失败或不是合法 JSON");
        }
    }

    /** JSON 结构的摘要（与 TOML 摘要字段保持一致，前端表格不用区分格式） */
    private Map<String, Object> buildSummaryFromMap(String role, Map<String, Object> config) {
        final Map<String, Object> summary = new LinkedHashMap<>();
        if (ROLE_FRPS.equals(role)) {
            putIfPresent(summary, "bindPort", asNumber(config.get("bindPort")));
            putIfPresent(summary, "dashboardPort", asNumber(nestedValue(config, "webServer", "port")));
            // 面板是否配了账号（监控需要）；只告诉前端「有没有」，绝不回传凭据
            summary.put("dashboardAuthConfigured", notBlank(nestedValue(config, "webServer", "user")));
            putIfPresent(summary, "vhostHTTPPort", asNumber(config.get("vhostHTTPPort")));
            putIfPresent(summary, "vhostHTTPSPort", asNumber(config.get("vhostHTTPSPort")));
            putIfPresent(summary, "subDomainHost", asText(config.get("subDomainHost")));
            summary.put("tokenConfigured", tokenConfigured(config));
            summary.put("proxies", 0);
        } else {
            putIfPresent(summary, "serverAddr", asText(config.get("serverAddr")));
            putIfPresent(summary, "serverPort", asNumber(config.get("serverPort")));
            summary.put("tokenConfigured", tokenConfigured(config));
            summary.put("proxies", buildProxiesFromList(config.get("proxies")));
        }
        return summary;
    }

    /** JSON 里的 proxies 数组 → 前端表格结构 */
    private List<Map<String, Object>> buildProxiesFromList(Object value) {
        final List<Map<String, Object>> proxies = new ArrayList<>();
        if (!(value instanceof List)) {
            return proxies;
        }
        for (Object element : (List<?>) value) {
            if (!(element instanceof Map)) {
                continue;
            }
            final Map<?, ?> table = (Map<?, ?>) element;
            final Map<String, Object> proxy = new LinkedHashMap<>();
            proxy.put("name", asText(table.get("name")));
            proxy.put("type", asText(table.get("type")));
            proxy.put("localIP", asText(table.get("localIP")));
            proxy.put("localPort", table.get("localPort"));
            proxy.put("remotePort", table.get("remotePort"));
            proxy.put("customDomains", asJoinedText(table.get("customDomains")));
            proxy.put("remark", asText(table.get("remark")));
            proxies.add(proxy);
        }
        return proxies;
    }

    /** JSON 里是否配置了 auth.token */
    private boolean tokenConfigured(Map<String, Object> config) {
        final Object token = nestedValue(config, "auth", "token");
        return token != null && !String.valueOf(token).trim().isEmpty();
    }

    /** 取嵌套字段（如 webServer.port），任一层不是对象就返回 null */
    private Object nestedValue(Map<String, Object> config, String section, String key) {
        final Object value = config == null ? null : config.get(section);
        return value instanceof Map ? ((Map<?, ?>) value).get(key) : null;
    }

    /** 数字字段：非数字或空返回 null */
    private Long asNumber(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : null;
    }

    /** 按角色生成摘要：frps 取监听端口，frpc 取服务器地址与代理列表 */
    public Map<String, Object> buildSummary(String role, TomlLite.TomlDocument document) {
        final Map<String, Object> summary = new LinkedHashMap<>();
        if (ROLE_FRPS.equals(role)) {
            putIfPresent(summary, "bindPort", document.rootNumber("bindPort"));
            putIfPresent(summary, "dashboardPort", document.sectionNumber("webServer", "port"));
            summary.put("dashboardAuthConfigured", notBlank(document.sectionString("webServer", "user")));
            putIfPresent(summary, "vhostHTTPPort", document.rootNumber("vhostHTTPPort"));
            putIfPresent(summary, "vhostHTTPSPort", document.rootNumber("vhostHTTPSPort"));
            putIfPresent(summary, "subDomainHost", document.rootString("subDomainHost"));
            summary.put("tokenConfigured", isTokenConfigured(document));
            summary.put("proxies", 0);
        } else {
            putIfPresent(summary, "serverAddr", document.rootString("serverAddr"));
            putIfPresent(summary, "serverPort", document.rootNumber("serverPort"));
            summary.put("tokenConfigured", isTokenConfigured(document));
            summary.put("proxies", buildProxies(document));
        }
        return summary;
    }

    /** 把 [[proxies]] 数组表整理成前端表格可直接渲染的结构 */
    private List<Map<String, Object>> buildProxies(TomlLite.TomlDocument document) {
        final List<Map<String, Object>> proxies = new ArrayList<>();
        for (Map<String, Object> table : document.arrayTables("proxies")) {
            final Map<String, Object> proxy = new LinkedHashMap<>();
            proxy.put("name", asText(table.get("name")));
            proxy.put("type", asText(table.get("type")));
            proxy.put("localIP", asText(table.get("localIP")));
            proxy.put("localPort", table.get("localPort"));
            proxy.put("remotePort", table.get("remotePort"));
            proxy.put("customDomains", asJoinedText(table.get("customDomains")));
            proxy.put("remark", asText(table.get("remark")));
            proxies.add(proxy);
        }
        return proxies;
    }

    /** 是否配置了 auth.token（决定是否给出公网风险提示） */
    private boolean isTokenConfigured(TomlLite.TomlDocument document) {
        final String token = document.sectionString("auth", "token");
        return token != null && !token.trim().isEmpty();
    }

    /** 角色规范化：只接受 frps / frpc */
    public String normalizeRole(String role) {
        final String value = role == null ? "" : role.trim().toLowerCase();
        if (!ROLE_FRPS.equals(value) && !ROLE_FRPC.equals(value)) {
            throw BizException.badRequest("角色只能是 frps 或 frpc");
        }
        return value;
    }

    /** 路径规范化：空返回 null；相对路径按工作目录解析为绝对路径 */
    private Path normalizePath(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        return Paths.get(raw.trim()).toAbsolutePath().normalize();
    }

    /** 仅在值非空时写入摘要 */
    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    /** 字符串非空判定（给「是否配置了 xxx」类的布尔摘要用） */
    private boolean notBlank(Object value) {
        return value != null && !String.valueOf(value).trim().isEmpty();
    }

    /** 任意值转字符串（空 → null） */
    private String asText(Object value) {        if (value == null) {
            return null;
        }
        final String text = String.valueOf(value);
        return text.isEmpty() ? null : text;
    }

    /** 字符串数组拼成逗号分隔文本 */
    private String asJoinedText(Object value) {        if (value instanceof List) {
            final List<?> list = (List<?>) value;
            return list.isEmpty()
                    ? null
                    : String.join(", ", list.stream().map(String::valueOf).toArray(String[]::new));
        }
        return asText(value);
    }
}
