package com.lifting.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 JSON 解析/序列化（零外部依赖，JDK17）。
 * 解析结果：对象 -> LinkedHashMap&lt;String,Object&gt;，数组 -> List&lt;Object&gt;，
 * 数字 -> Long/Double，字符串 -> String，true/false/null。
 */
public final class Json {

    private Json() {
    }

    public static String stringify(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, 0, false);
        return sb.toString();
    }

    public static String pretty(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, 0, true);
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String text) {
        Object v = parse(text);
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                out.put(String.valueOf(e.getKey()), e.getValue());
            }
            return out;
        }
        return new LinkedHashMap<>();
    }

    public static Object parse(String text) {
        if (text == null) {
            return null;
        }
        Parser p = new Parser(text);
        Object v = p.parseValue();
        p.skipWs();
        if (p.pos < p.text.length()) {
            throw new IllegalArgumentException("JSON 解析失败: 尾部多余字符 @" + p.pos);
        }
        return v;
    }

    // ---------------- 便捷取值 ----------------

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    public static List<Object> asList(Object o) {
        return o instanceof List<?> l ? (List<Object>) l : new ArrayList<>();
    }

    public static String str(Map<String, Object> m, String key) {
        if (m == null) {
            return null;
        }
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    public static double dbl(Map<String, Object> m, String key) {
        return dbl(m, key, Double.NaN);
    }

    public static double dbl(Map<String, Object> m, String key, double def) {
        if (m == null) {
            return def;
        }
        Object v = m.get(key);
        if (v == null) {
            return def;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        String s = v.toString().trim();
        if (s.isEmpty() || "null".equals(s)) {
            return def;
        }
        return Double.parseDouble(s);
    }

    public static int integer(Map<String, Object> m, String key, int def) {
        double d = dbl(m, key, Double.NaN);
        return Double.isNaN(d) ? def : (int) Math.round(d);
    }

    public static boolean bool(Map<String, Object> m, String key, boolean def) {
        Object v = m == null ? null : m.get(key);
        if (v instanceof Boolean b) {
            return b;
        }
        if (v == null) {
            return def;
        }
        return Boolean.parseBoolean(v.toString());
    }

    public static boolean hasNonNull(Map<String, Object> m, String key) {
        return m != null && m.get(key) != null;
    }

    // ---------------- 序列化 ----------------

    private static void write(StringBuilder sb, Object v, int indent, boolean pretty) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String s) {
            writeString(sb, s);
        } else if (v instanceof Boolean b) {
            sb.append(b.booleanValue());
        } else if (v instanceof Number n) {
            if (n instanceof Double d) {
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    sb.append("null");
                } else if (d == Math.rint(d) && !d.isInfinite() && Math.abs(d) < 1e15) {
                    sb.append(Long.toString(d.longValue()));
                } else {
                    sb.append(Double.toString(d));
                }
            } else {
                sb.append(n.toString());
            }
        } else if (v instanceof Map<?, ?> map) {
            writeMap(sb, map, indent, pretty);
        } else if (v instanceof Iterable<?> it) {
            writeArray(sb, it, indent, pretty);
        } else if (v.getClass().isArray()) {
            List<Object> list = new ArrayList<>();
            if (v instanceof Object[] arr) {
                for (Object o : arr) {
                    list.add(o);
                }
            } else {
                int len = java.lang.reflect.Array.getLength(v);
                for (int i = 0; i < len; i++) {
                    list.add(java.lang.reflect.Array.get(v, i));
                }
            }
            writeArray(sb, list, indent, pretty);
        } else {
            writeString(sb, v.toString());
        }
    }

    private static void writeMap(StringBuilder sb, Map<?, ?> map, int indent, boolean pretty) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            if (pretty) {
                sb.append('\n').append("  ".repeat(indent + 1));
            }
            writeString(sb, String.valueOf(e.getKey()));
            sb.append(':');
            if (pretty) {
                sb.append(' ');
            }
            write(sb, e.getValue(), indent + 1, pretty);
        }
        if (pretty && !map.isEmpty()) {
            sb.append('\n').append("  ".repeat(indent));
        }
        sb.append('}');
    }

    private static void writeArray(StringBuilder sb, Iterable<?> it, int indent, boolean pretty) {
        sb.append('[');
        boolean first = true;
        for (Object o : it) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            if (pretty) {
                sb.append('\n').append("  ".repeat(indent + 1));
            }
            write(sb, o, indent + 1, pretty);
        }
        if (pretty && !first) {
            sb.append('\n').append("  ".repeat(indent));
        }
        sb.append(']');
    }

    private static void writeString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    // ---------------- 解析器 ----------------

    private static final class Parser {
        final String text;
        int pos;

        Parser(String text) {
            this.text = text;
        }

        void skipWs() {
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
                pos++;
            }
        }

        Object parseValue() {
            skipWs();
            if (pos >= text.length()) {
                throw new IllegalArgumentException("空 JSON");
            }
            char c = text.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't', 'f' -> parseBoolean();
                case 'n' -> parseNull();
                default -> parseNumber();
            };
        }

        Map<String, Object> parseObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            expect('{');
            skipWs();
            if (peek() == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWs();
                String key = parseString();
                skipWs();
                expect(':');
                Object value = parseValue();
                map.put(key, value);
                skipWs();
                char c = next();
                if (c == '}') {
                    return map;
                }
                if (c != ',') {
                    throw new IllegalArgumentException("对象缺少逗号/右括号 @" + pos);
                }
            }
        }

        List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            expect('[');
            skipWs();
            if (peek() == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWs();
                char c = next();
                if (c == ']') {
                    return list;
                }
                if (c != ',') {
                    throw new IllegalArgumentException("数组缺少逗号/右括号 @" + pos);
                }
            }
        }

        String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= text.length()) {
                        throw new IllegalArgumentException("字符串转义未结束");
                    }
                    char e = text.charAt(pos++);
                    switch (e) {
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'u' -> {
                            if (pos + 4 > text.length()) {
                                throw new IllegalArgumentException("unicode 转义不完整");
                            }
                            String hex = text.substring(pos, pos + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos += 4;
                        }
                        default -> throw new IllegalArgumentException("非法转义 \\" + e);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("字符串未闭合");
        }

        Boolean parseBoolean() {
            if (text.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (text.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            throw new IllegalArgumentException("非法字面量 @" + pos);
        }

        Object parseNull() {
            if (text.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            throw new IllegalArgumentException("非法字面量 @" + pos);
        }

        Number parseNumber() {
            int start = pos;
            if (peek() == '-') {
                pos++;
            }
            while (pos < text.length() && "0123456789.eE+-".indexOf(text.charAt(pos)) >= 0) {
                // 指数符号只在 e/E 之后合法，宽松处理即可
                pos++;
            }
            String s = text.substring(start, pos);
            if (s.isEmpty() || "-".equals(s)) {
                throw new IllegalArgumentException("非法数字: " + s);
            }
            if (s.contains(".") || s.contains("e") || s.contains("E")) {
                return Double.parseDouble(s);
            }
            try {
                return Long.parseLong(s);
            } catch (NumberFormatException ex) {
                return Double.parseDouble(s);
            }
        }

        char peek() {
            return pos < text.length() ? text.charAt(pos) : '\0';
        }

        char next() {
            if (pos >= text.length()) {
                throw new IllegalArgumentException("意外结束");
            }
            return text.charAt(pos++);
        }

        void expect(char c) {
            skipWs();
            char actual = next();
            if (actual != c) {
                throw new IllegalArgumentException("期望 '" + c + "' 实际 '" + actual + "' @" + pos);
            }
        }
    }
}
