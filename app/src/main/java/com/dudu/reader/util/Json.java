package com.dudu.reader.util;

import java.math.BigDecimal;
import java.util.*;

/**
 * 极简 JSON 序列化/反序列化（本项目只需 Map/List/String/Number/Boolean）。
 * 不引入第三方库，纯 JDK 可编译，Android 也能用。
 */
public final class Json {
    private Json() {}

    public static String stringify(Object v) {
        StringBuilder b = new StringBuilder();
        write(v, b);
        return b.toString();
    }

    private static void write(Object v, StringBuilder b) {
        if (v == null) { b.append("null"); return; }
        if (v instanceof String) { quote((String) v, b); return; }
        if (v instanceof Boolean) { b.append(v); return; }
        if (v instanceof Number) { writeNumber((Number) v, b); return; }
        if (v instanceof Map) {
            b.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) b.append(',');
                first = false;
                quote(String.valueOf(e.getKey()), b);
                b.append(':');
                write(e.getValue(), b);
            }
            b.append('}');
            return;
        }
        if (v instanceof List) {
            b.append('[');
            boolean first = true;
            for (Object o : (List<?>) v) {
                if (!first) b.append(',');
                first = false;
                write(o, b);
            }
            b.append(']');
            return;
        }
        quote(String.valueOf(v), b);
    }

    /**
     * 数字输出：整数值按整数写，小数用普通十进制写。
     * 不能直接用 Double.toString，大数会变成 1.797247138725E12 这种科学计数法，
     * 写进 books.json 后时间戳、字数这类字段会被读坏。
     */
    private static void writeNumber(Number n, StringBuilder b) {
        if (n instanceof Double || n instanceof Float) {
            double d = n.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                b.append('0');
                return;
            }
            if (d == Math.rint(d) && Math.abs(d) < 9007199254740992.0) {
                b.append((long) d);
                return;
            }
            b.append(BigDecimal.valueOf(d).toPlainString());
            return;
        }
        b.append(n);
    }

    private static void quote(String s, StringBuilder b) {
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        b.append('"');
    }

    /** 解析：返回 Map<String,Object> / List<Object> / String / Double / Boolean / null */
    public static Object parse(String s) {
        Parser p = new Parser(s);
        Object v = p.value();
        return v;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    public static List<Object> asList(Object o) {
        return o instanceof List ? (List<Object>) o : new ArrayList<>();
    }

    public static String str(Object o) { return o instanceof String ? (String) o : ""; }
    public static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        return 0;
    }
    public static double dbl(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        return 0;
    }
    public static boolean bool(Object o) { return Boolean.TRUE.equals(o); }

    private static class Parser {
        private final String s;
        private int i;
        Parser(String s) { this.s = s; }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        Object value() {
            ws();
            if (i >= s.length()) return null;
            char c = s.charAt(i);
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (c == 't') { i += 4; return Boolean.TRUE; }
            if (c == 'f') { i += 5; return Boolean.FALSE; }
            if (c == 'n') { i += 4; return null; }
            return number();
        }
        Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++; ws();
            while (i < s.length() && s.charAt(i) != '}') {
                String k = string(); ws();
                if (i < s.length() && s.charAt(i) == ':') i++;
                m.put(k, value()); ws();
                if (i < s.length() && s.charAt(i) == ',') { i++; ws(); }
            }
            if (i < s.length()) i++;
            return m;
        }
        List<Object> array() {
            List<Object> a = new ArrayList<>();
            i++; ws();
            while (i < s.length() && s.charAt(i) != ']') {
                a.add(value()); ws();
                if (i < s.length() && s.charAt(i) == ',') { i++; ws(); }
            }
            if (i < s.length()) i++;
            return a;
        }
        String string() {
            ws();
            StringBuilder b = new StringBuilder();
            if (i < s.length() && s.charAt(i) == '"') i++;
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') break;
                if (c == '\\' && i < s.length()) {
                    char n = s.charAt(i++);
                    switch (n) {
                        case 'n': b.append('\n'); break;
                        case 'r': b.append('\r'); break;
                        case 't': b.append('\t'); break;
                        case 'u':
                            if (i + 4 <= s.length()) {
                                b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                                i += 4;
                            }
                            break;
                        default: b.append(n);
                    }
                } else b.append(c);
            }
            return b.toString();
        }
        Double number() {
            int start = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i))
                    || s.charAt(i) == '-' || s.charAt(i) == '+' || s.charAt(i) == '.'
                    || s.charAt(i) == 'e' || s.charAt(i) == 'E')) i++;
            if (i == start) {
                // 非法字符兜底：吃掉一个字符，保证解析循环一定前进，不会卡死
                i++;
                return 0.0;
            }
            try { return Double.valueOf(s.substring(start, i)); }
            catch (Exception e) { return 0.0; }
        }
    }
}
