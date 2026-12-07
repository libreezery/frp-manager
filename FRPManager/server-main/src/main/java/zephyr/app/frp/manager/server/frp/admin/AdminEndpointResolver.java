package zephyr.app.frp.manager.server.frp.admin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import zephyr.app.frp.manager.server.entity.FrpProfile;
import zephyr.app.frp.manager.server.frp.ManagedConfigStore;
import zephyr.app.frp.manager.server.frp.TomlLite;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 从档案的配置内容里解析出 frps 内置面板的访问端点（webServer 段的 addr/port/user/password）。
 *
 * 为什么要覆盖两种来源：档案可能是「表单生成」（JSON 存在库里，也落盘为 .json）
 * 或者「本地文件」（用户自己写的 toml，后端只读不改）。两种都要能拿到面板信息，
 * 否则监控页对一半的档案是瞎的。
 *
 * 解析失败不抛异常：返回带原因的 {@link AdminEndpointProbe}，由前端原样提示
 * （改去哪里、缺什么字段），比统一报「采集失败」有用。
 *
 * @author BREEZE
 */
@Component
public class AdminEndpointResolver {

    private static final Logger log = LoggerFactory.getLogger(AdminEndpointResolver.class);

    /** frp 现行配置节名 */
    private static final String SECTION = "webServer";

    /** 老版本 ini/toml 里出现过的下划线写法，顺手兼容 */
    private static final String LEGACY_SECTION = "web_server";

    private final ObjectMapper objectMapper;
    private final ManagedConfigStore managedConfigStore;

    public AdminEndpointResolver(ObjectMapper objectMapper, ManagedConfigStore managedConfigStore) {
        this.objectMapper = objectMapper;
        this.managedConfigStore = managedConfigStore;
    }

    /**
     * 解析面板端点。
     * 1) 表单生成的档案：直接读库里的 config_json（磁盘 .json 与它同源，读库更快更稳）；
     * 2) 本地文件档案：按扩展名分派到 JSON / TOML 解析；
     * 3) 其它格式（yaml 等）明确说不支持，避免用户以为是自己配置写错。
     */
    public AdminEndpointProbe resolve(FrpProfile profile) {
        if (profile == null) {
            return AdminEndpointProbe.missing("档案不存在");
        }
        if (FrpProfile.MODE_MANAGED.equals(profile.getConfigMode())) {
            return fromConfigMap(managedConfigStore.readJson(profile.getConfigJson()));
        }
        final Path config = normalizePath(profile.getConfigPath());
        if (config == null) {
            return AdminEndpointProbe.missing("档案没有填写配置文件路径");
        }
        if (!Files.isRegularFile(config)) {
            return AdminEndpointProbe.missing("配置文件不存在：" + config);
        }
        final String fileName = config.getFileName().toString().toLowerCase();
        try {
            if (fileName.endsWith(".json")) {
                final Map<String, Object> parsed = objectMapper.readValue(
                        Files.readString(config, StandardCharsets.UTF_8),
                        new TypeReference<Map<String, Object>>() {});
                return fromConfigMap(parsed);
            }
            if (fileName.endsWith(".toml")) {
                final TomlLite.TomlDocument document =
                        TomlLite.parse(Files.readString(config, StandardCharsets.UTF_8));
                // TOML 的 [webServer.tls] 是独立分节，不会嵌在 webServer 里，得单独看
                final boolean tls = !document.startSection(SECTION + ".tls").isEmpty()
                        || !document.startSection(LEGACY_SECTION + ".tls").isEmpty();
                return fromWebServerSection(sectionOf(document), tls);
            }
        } catch (IOException ex) {
            log.warn("读取配置文件失败（面板信息）: {}", config, ex);
            return AdminEndpointProbe.missing("配置文件读取失败，请确认编码为 UTF-8 且有读取权限");
        }
        return AdminEndpointProbe.missing("该配置格式暂不支持读取面板信息（支持 toml / json）");
    }

    /** TOML：取 webServer 段（不存在时再试 web_server） */
    private Map<String, Object> sectionOf(TomlLite.TomlDocument document) {
        Map<String, Object> section = document.startSection(SECTION);
        if (section.isEmpty()) {
            final Map<String, Object> legacy = document.startSection(LEGACY_SECTION);
            if (!legacy.isEmpty()) {
                section = legacy;
            }
        }
        return section;
    }

    /** 整份配置（JSON / 库里的 config_json）→ 取出 webServer 段再组装端点 */
    private AdminEndpointProbe fromConfigMap(Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return AdminEndpointProbe.missing("配置内容为空，无法获取面板信息");
        }
        final Object raw = config.containsKey(SECTION) ? config.get(SECTION) : config.get(LEGACY_SECTION);
        if (!(raw instanceof Map)) {
            return fromWebServerSection(null, false);
        }
        final Map<?, ?> section = (Map<?, ?>) raw;
        return fromWebServerSection(section, tlsConfigured(section));
    }

    /**
     * webServer 段 → 面板端点。
     * tls 由调用方判断：JSON 看段内的 tls 子对象，TOML 看独立的 [webServer.tls] 分节。
     */
    private AdminEndpointProbe fromWebServerSection(Map<?, ?> section, boolean tls) {
        if (section == null || section.isEmpty()) {
            return AdminEndpointProbe.missing(
                    "配置里没有 webServer 段，监控需要 frps 开启内置面板（webServer.port，建议同时设置 user/password）");
        }
        final int port = asInt(section.get("port"));
        if (port <= 0 || port > 65535) {
            return AdminEndpointProbe.missing("配置里的 webServer.port 未填写或非法，无法连接 frps 面板");
        }
        return AdminEndpointProbe.of(new AdminEndpoint(
                asText(section.get("addr")),
                port,
                asText(section.get("user")),
                asText(section.get("password")),
                tls));
    }

    /**
     * 面板是否启用了 TLS。
     * frp 的规则是「只要 [webServer.tls] 节存在就算开启」，因此这里判断的是
     * tls 是不是一个非空对象（JSON: {"tls":{...}}；TOML: [webServer.tls]）。
     */
    private boolean tlsConfigured(Map<?, ?> section) {
        final Object tls = section.get("tls");
        return tls instanceof Map && !((Map<?, ?>) tls).isEmpty();
    }

    /** 路径规范化：空返回 null；相对路径按工作目录解析 */
    private Path normalizePath(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        return Paths.get(raw.trim()).toAbsolutePath().normalize();
    }

    /** 任意值转 int（取不到或非数字 → 0） */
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
    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
