package zephyr.app.frp.manager.server.frp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 极简 TOML 读取器：只覆盖 FRP 配置用到的语法子集
 * （key = value、[section]、[[array.of.tables]]、字符串/数字/布尔/字符串数组、# 注释）。
 *
 * 为什么自己写：引入完整 TOML 库会为「读几个字段」增加依赖与维护面，
 * 而 FRP 配置结构稳定、字段固定。若后续需要写回完整 TOML，再换成成熟解析器。
 *
 * 已知限制：不支持多行数组、内联表、日期类型；遇到无法识别的行直接跳过，不抛异常。
 *
 * @author BREEZE
 */
public final class TomlLite {

    private TomlLite() {
    }

    /** 解析文本，返回可直接按「段 + 键」取值的文档对象 */
    public static TomlDocument parse(String text) {
        final TomlDocument document = new TomlDocument();
        if (text == null || text.isEmpty()) {
            return document;
        }
        Map<String, Object> current = document.rootSection();
        String currentArrayTable = null;
        for (String rawLine : text.split("\\R")) {
            final String line = stripComment(rawLine).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[[") && line.endsWith("]]")) {
                currentArrayTable = line.substring(2, line.length() - 2).trim();
                current = document.startArrayTable(currentArrayTable);
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                currentArrayTable = null;
                current = document.startSection(line.substring(1, line.length() - 1).trim());
                continue;
            }
            final int eq = indexOfUnquotedEquals(line);
            if (eq <= 0) {
                continue;
            }
            final String key = line.substring(0, eq).trim();
            final String valueText = line.substring(eq + 1).trim();
            if (!key.isEmpty()) {
                current.put(key, parseValue(valueText));
                if (currentArrayTable != null) {
                    document.markLastArrayTableName(currentArrayTable);
                }
            }
        }
        return document;
    }

    /** 去掉行尾注释：只把引号外的 # 当注释起点 */
    private static String stripComment(String line) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < line.length(); i++) {
            final char c = line.charAt(i);
            if (c == '\\' && inDouble) {
                i++;
                continue;
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (c == '#' && !inSingle && !inDouble) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    /** 找引号外的第一个 '='，避免把字符串里的等号当分隔符 */
    private static int indexOfUnquotedEquals(String line) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < line.length(); i++) {
            final char c = line.charAt(i);
            if (c == '\\' && inDouble) {
                i++;
                continue;
            }
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (c == '=' && !inSingle && !inDouble) {
                return i;
            }
        }
        return -1;
    }

    /** 值解析：字符串 / 布尔 / 数字 / 字符串数组；无法识别时按原文本字符串返回 */
    private static Object parseValue(String text) {
        if (text.isEmpty()) {
            return "";
        }
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
            return unescape(text.substring(1, text.length() - 1));
        }
        if (text.length() >= 2 && text.startsWith("'") && text.endsWith("'")) {
            return text.substring(1, text.length() - 1);
        }
        if (text.startsWith("[") && text.endsWith("]")) {
            return parseStringArray(text.substring(1, text.length() - 1));
        }
        if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) {
            return Boolean.parseBoolean(text);
        }
        try {
            if (text.contains(".")) {
                return Double.parseDouble(text);
            }
            return Long.parseLong(text);
        } catch (NumberFormatException ex) {
            return text;
        }
    }

    /** 解析 [ "a", "b" ] 形式的字符串数组（不支持嵌套） */
    private static List<String> parseStringArray(String body) {
        final List<String> values = new ArrayList<>();
        boolean inDouble = false;
        StringBuilder buffer = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            final char c = body.charAt(i);
            if (c == '"') {
                inDouble = !inDouble;
                continue;
            }
            if (c == ',' && !inDouble) {
                addIfNotBlank(values, buffer);
                buffer = new StringBuilder();
                continue;
            }
            buffer.append(c);
        }
        addIfNotBlank(values, buffer);
        return values;
    }

    /** 数组元素去空白与引号后入列 */
    private static void addIfNotBlank(List<String> values, StringBuilder buffer) {
        final String value = buffer.toString().trim().replaceAll("^['\"]|['\"]$", "");
        if (!value.isEmpty()) {
            values.add(value);
        }
    }

    /** 反转义 TOML 双引号字符串里的常见转义 */
    private static String unescape(String text) {
        return text.replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n").replace("\\t", "\t");
    }

    /** 解析结果：根段、命名段、数组表 */
    public static final class TomlDocument {

        private final Map<String, Object> rootSection = new LinkedHashMap<>();
        private final Map<String, Map<String, Object>> sections = new LinkedHashMap<>();
        private final Map<String, List<Map<String, Object>>> arrayTables = new LinkedHashMap<>();
        private String lastArrayTableName;

        /** 根段（section 之外的最外层键值） */
        public Map<String, Object> rootSection() {
            return rootSection;
        }

        /** 进入普通段 [name]，重复出现时复用同一个 Map */
        public Map<String, Object> startSection(String name) {
            return sections.computeIfAbsent(name, key -> new LinkedHashMap<>());
        }

        /** 进入数组表 [[name]]，返回一个新的元素 Map */
        public Map<String, Object> startArrayTable(String name) {
            final Map<String, Object> element = new LinkedHashMap<>();
            arrayTables.computeIfAbsent(name, key -> new ArrayList<>()).add(element);
            return element;
        }

        /** 记录最近一次数组表名，用于后续字段归属判断 */
        void markLastArrayTableName(String name) {
            this.lastArrayTableName = name;
        }

        /** 最近一次数组表名（无则为 null） */
        public String lastArrayTableName() {
            return lastArrayTableName;
        }

        /**
         * 整个文档 → 嵌套 Map（供「用表单编辑」把一份 toml 接管到表单）。
         * 1) 根段直接平铺；
         * 2) 普通分节按点号展开：[webServer.tls] → {webServer: {tls: {...}}}；
         * 3) 数组表 → List<Map>：[[proxies]] → proxies: [ {...}, {...} ]。
         * 返回深拷贝，调用方改结果不会影响文档对象。
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> result = new LinkedHashMap<>(rootSection);
            for (Map.Entry<String, Map<String, Object>> entry : sections.entrySet()) {
                putNested(result, entry.getKey(), new LinkedHashMap<>(entry.getValue()));
            }
            for (Map.Entry<String, List<Map<String, Object>>> entry : arrayTables.entrySet()) {
                final List<Map<String, Object>> copies = new ArrayList<>();
                for (Map<String, Object> item : entry.getValue()) {
                    copies.add(new LinkedHashMap<>(item));
                }
                putNested(result, entry.getKey(), copies);
            }
            return result;
        }

        /** 按点号路径写入嵌套 Map，中间层不存在就新建（同名且已是 Map 则复用） */
        @SuppressWarnings("unchecked")
        private void putNested(Map<String, Object> target, String path, Object value) {
            final String[] parts = path.split("\\.");
            Map<String, Object> cursor = target;
            for (int i = 0; i < parts.length - 1; i++) {
                final Object existing = cursor.get(parts[i]);
                if (existing instanceof Map) {
                    cursor = (Map<String, Object>) existing;
                } else {
                    final Map<String, Object> created = new LinkedHashMap<>();
                    cursor.put(parts[i], created);
                    cursor = created;
                }
            }
            cursor.put(parts[parts.length - 1], value);
        }

        /** 取根段字符串值 */
        public String rootString(String key) {
            return asString(rootSection.get(key));
        }

        /** 取根段数字值 */
        public Long rootNumber(String key) {
            return asLong(rootSection.get(key));
        }

        /** 取命名段字符串值 */
        public String sectionString(String section, String key) {
            final Map<String, Object> values = sections.get(section);
            return values == null ? null : asString(values.get(key));
        }

        /** 取命名段数字值 */
        public Long sectionNumber(String section, String key) {
            final Map<String, Object> values = sections.get(section);
            return values == null ? null : asLong(values.get(key));
        }

        /** 取命名段字符串数组 */
        @SuppressWarnings("unchecked")
        public List<String> sectionStringList(String section, String key) {
            final Map<String, Object> values = sections.get(section);
            if (values == null || !(values.get(key) instanceof List)) {
                return new ArrayList<>();
            }
            return (List<String>) values.get(key);
        }

        /** 取数组表全部元素 */
        public List<Map<String, Object>> arrayTables(String name) {
            return Optional.ofNullable(arrayTables.get(name)).orElse(new ArrayList<>());
        }

        /** 任意值转字符串；null → null */
        private static String asString(Object value) {
            if (value == null) {
                return null;
            }
            return value instanceof String ? (String) value : String.valueOf(value);
        }

        /** 任意数字值转 Long；非数字 → null */
        private static Long asLong(Object value) {
            if (value instanceof Number) {
                return ((Number) value).longValue();
            }
            if (value instanceof String) {
                try {
                    return Long.parseLong((String) value);
                } catch (NumberFormatException ex) {
                    return null;
                }
            }
            return null;
        }
    }
}
