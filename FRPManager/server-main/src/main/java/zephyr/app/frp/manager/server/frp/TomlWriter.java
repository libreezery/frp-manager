package zephyr.app.frp.manager.server.frp;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * TOML 渲染器：把「库里的 JSON 结构」写成 frp 可直接读取的 TOML 文本。
 *
 * 为什么需要它：表单接管一份用户自己的 `.toml` 配置后，保存时要**写回原文件**（用户可能用 docker 启动 frp，
 * 根本不经过管理台）。而 frp 按扩展名识别格式，往 `.toml` 里塞 JSON 会直接被当成 TOML 解析而报错，
 * 所以写盘前必须把 JSON 结构重新渲染成 TOML。
 *
 * 渲染规则（与 {@link TomlLite#parse} + {@code TomlDocument.toMap()} 的产物互逆）：
 * 1) 同一层里先写标量键，再写子表——TOML 要求段内的键紧跟段头，顺序不能乱；
 * 2) 元素全是对象的数组 → {@code [[a.b]]} 数组表（frp 的 proxies 就是这种）；
 * 3) 其它数组 → 内联数组 {@code ["a", "b"]}；
 * 4) null 视为「没填」，整条跳过（TOML 没有 null）；
 * 5) 数组表元素里的嵌套对象退化成内联表 {@code { k = v }}——frp 的 proxies 都是扁平键，够用。
 *
 * 局限：注释与原始排版无法保留（JSON 结构里本来就没有注释），因此写回前必须备份原文件。
 *
 * @author BREEZE
 */
public final class TomlWriter {

    /**
     * 可以裸写的键：普通键或点号路径（frp 配置里常见 `transport.tcpMux = true` 这种点号键，
     * 裸写才能被 TOML 解析器和本项目的 TomlLite 同样读回）；含空格、中文等则加引号。
     */
    private static final Pattern BARE_KEY = Pattern.compile("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*");

    private TomlWriter() {
    }

    /** 整个文档 → TOML 文本（行尾统一 \n，末尾带换行；空配置返回空串） */
    public static String render(Map<String, Object> root) {
        final StringBuilder out = new StringBuilder();
        appendTable(out, root == null ? new LinkedHashMap<String, Object>() : root, "", true);
        return out.toString();
    }

    /**
     * 写一个表：根表不写表头，其它表先空一行再写 {@code [path]}。
     * 步骤：1) 先输出本层标量键；2) 再递归输出子表；3) 最后输出数组表。
     */
    private static void appendTable(StringBuilder out, Map<String, Object> table, String path, boolean isRoot) {
        if (!isRoot) {
            appendBlankLine(out);
            out.append('[').append(path).append("]\n");
        }
        for (Map.Entry<String, Object> entry : table.entrySet()) {
            if (entry.getValue() == null || entry.getValue() instanceof Map || isTableArray(entry.getValue())) {
                continue;
            }
            out.append(renderKey(entry.getKey())).append(" = ")
                    .append(renderValue(entry.getValue())).append('\n');
        }
        for (Map.Entry<String, Object> entry : table.entrySet()) {
            final String childPath = join(path, entry.getKey());
            if (entry.getValue() instanceof Map) {
                @SuppressWarnings("unchecked")
                final Map<String, Object> child = (Map<String, Object>) entry.getValue();
                appendTable(out, child, childPath, false);
            } else if (isTableArray(entry.getValue())) {
                for (Object element : (List<?>) entry.getValue()) {
                    @SuppressWarnings("unchecked")
                    final Map<String, Object> item = (Map<String, Object>) element;
                    appendArrayTable(out, item, childPath);
                }
            }
        }
    }

    /** 写一个数组表元素 {@code [[path]]}；其嵌套对象走 {@link #renderValue} 的内联表 */
    private static void appendArrayTable(StringBuilder out, Map<String, Object> element, String path) {
        appendBlankLine(out);
        out.append("[[").append(path).append("]]\n");
        for (Map.Entry<String, Object> entry : element.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            out.append(renderKey(entry.getKey())).append(" = ")
                    .append(renderValue(entry.getValue())).append('\n');
        }
    }

    /** 值 → TOML 字面量：字符串加引号、布尔原样、数字去科学计数法、Map 变内联表、数组变内联数组 */
    private static String renderValue(Object value) {
        if (value == null) {
            return "\"\"";
        }
        if (value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof Number) {
            return renderNumber((Number) value);
        }
        if (value instanceof Map) {
            return renderInlineTable((Map<?, ?>) value);
        }
        if (value instanceof Collection) {
            final StringBuilder array = new StringBuilder("[");
            boolean first = true;
            for (Object item : (Collection<?>) value) {
                if (!first) {
                    array.append(", ");
                }
                array.append(renderValue(item));
                first = false;
            }
            return array.append(']').toString();
        }
        return quote(String.valueOf(value));
    }

    /** 单行内联表：{ k = v, k2 = v2 }（不换行，避免出现在数组表元素里时破坏归属） */
    private static String renderInlineTable(Map<?, ?> table) {
        final StringBuilder inline = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<?, ?> entry : table.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            if (!first) {
                inline.append(", ");
            }
            inline.append(renderKey(String.valueOf(entry.getKey())))
                    .append(" = ").append(renderValue(entry.getValue()));
            first = false;
        }
        return inline.append('}').toString();
    }

    /** 数字：整型原样；浮点去掉 1.0E7 这类写法，NaN/Infinity 退化成字符串（TOML 无此字面量） */
    private static String renderNumber(Number value) {
        if (value instanceof Double || value instanceof Float) {
            final double number = value.doubleValue();
            if (Double.isNaN(number) || Double.isInfinite(number)) {
                return quote(String.valueOf(value));
            }
            return BigDecimal.valueOf(number).toPlainString();
        }
        return value.toString();
    }

    /** 双引号字符串 + 必要转义（控制字符降级成空格，避免写坏文件） */
    private static String quote(String text) {
        final StringBuilder quoted = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            switch (c) {
                case '"':
                    quoted.append("\\\"");
                    break;
                case '\\':
                    quoted.append("\\\\");
                    break;
                case '\n':
                    quoted.append("\\n");
                    break;
                case '\r':
                    quoted.append("\\r");
                    break;
                case '\t':
                    quoted.append("\\t");
                    break;
                default:
                    quoted.append(c < 0x20 ? ' ' : c);
            }
        }
        return quoted.append('"').toString();
    }

    /** 键：形如 [A-Za-z0-9_-]+ 直接写，否则加引号（frp 配置里一般用不到，防手填脏键） */
    private static String renderKey(String key) {
        if (key != null && BARE_KEY.matcher(key).matches()) {
            return key;
        }
        return quote(key == null ? "" : key);
    }

    /** 拼点号路径；父路径为空表示根层 */
    private static String join(String path, String key) {
        final String rendered = renderKey(key);
        return path == null || path.isEmpty() ? rendered : path + "." + rendered;
    }

    /** 子表之间空一行，纯为了可读性 */
    private static void appendBlankLine(StringBuilder out) {
        if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
            out.append('\n');
        }
        if (out.length() > 0) {
            out.append('\n');
        }
    }

    /** 元素全为对象的数组才算数组表；空数组按普通数组写 */
    private static boolean isTableArray(Object value) {
        if (!(value instanceof List) || ((List<?>) value).isEmpty()) {
            return false;
        }
        for (Object element : (List<?>) value) {
            if (!(element instanceof Map)) {
                return false;
            }
        }
        return true;
    }
}
