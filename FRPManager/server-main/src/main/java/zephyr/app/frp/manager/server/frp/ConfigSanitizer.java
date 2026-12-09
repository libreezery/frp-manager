package zephyr.app.frp.manager.server.frp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 写盘前的配置清洗：剔掉「管理台自用、frp 不认识」的字段。
 *
 * 为什么需要：frp 从 v0.52 起读 JSON/TOML 配置是**严格解析**的，代理条目里出现未知字段会直接
 * 报 `unmarshal ProxyConfig error: json: unknown field "remark"` 并退出；而管理台为了在
 * 代理清单里给用户写备注，把 `remark` 存在配置 JSON 里（`frp_profile.config_json`）。
 * 备注只属于管理台：**入库保留**（表单回填要用），**写盘时剔除**（frp 才读得下去）。
 *
 * 清洗范围：只处理 `proxies` / `visitors` 两个数组里的每一项，其余字段原样保留
 * （表单没建模的 log / transport 等不能被误删）。返回副本，不改入参。
 *
 * @author BREEZE
 */
public final class ConfigSanitizer {

    /** 代理/访问者条目里由管理台维护的字段（frp 的严格解析会拒绝未知字段） */
    private static final Set<String> MANAGER_ONLY_ENTRY_FIELDS = Set.of("remark");

    /** 条目数组所在的配置键 */
    private static final String[] ENTRY_LIST_KEYS = {"proxies", "visitors"};

    private ConfigSanitizer() {
    }

    /**
     * 返回可直接交给 frp 的配置副本：去掉条目级的 `remark`，其余内容与顺序保持不变。
     *
     * @param config 档案里的配置对象（库里 config_json 解析结果）
     * @return 清洗后的副本；入参为 null 时返回空 Map
     */
    public static Map<String, Object> forFrp(Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return new LinkedHashMap<>();
        }
        final Map<String, Object> copy = new LinkedHashMap<>(config);
        for (String key : ENTRY_LIST_KEYS) {
            if (copy.containsKey(key)) {
                copy.put(key, stripEntries(copy.get(key)));
            }
        }
        return copy;
    }

    /** 清洗一个「条目数组」：非数组原样返回，数组里的对象逐字段过滤 */
    private static Object stripEntries(Object value) {
        if (!(value instanceof List)) {
            return value;
        }
        final List<Object> cleaned = new ArrayList<>();
        for (Object item : (List<?>) value) {
            if (!(item instanceof Map)) {
                cleaned.add(item);
                continue;
            }
            final Map<String, Object> entry = new LinkedHashMap<>();
            for (Map.Entry<?, ?> field : ((Map<?, ?>) item).entrySet()) {
                final String name = String.valueOf(field.getKey());
                if (!MANAGER_ONLY_ENTRY_FIELDS.contains(name)) {
                    entry.put(name, field.getValue());
                }
            }
            cleaned.add(entry);
        }
        return cleaned;
    }
}
