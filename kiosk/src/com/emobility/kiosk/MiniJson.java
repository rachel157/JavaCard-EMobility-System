package com.emobility.kiosk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bộ chuyển đổi JSON nhỏ gọn dùng thuần JDK 8 (không cần thư viện ngoài).
 */
public final class MiniJson {
    private MiniJson() {
    }

    public static String stringify(Object val) {
        StringBuilder sb = new StringBuilder();
        writeVal(val, sb);
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static void writeVal(Object val, StringBuilder sb) {
        if (val == null) {
            sb.append("null");
        } else if (val instanceof Boolean || val instanceof Number) {
            sb.append(val.toString());
        } else if (val instanceof String) {
            writeStr((String) val, sb);
        } else if (val instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<Object, Object> e : ((Map<Object, Object>) val).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                writeStr(String.valueOf(e.getKey()), sb);
                sb.append(':');
                writeVal(e.getValue(), sb);
            }
            sb.append('}');
        } else if (val instanceof List) {
            sb.append('[');
            boolean first = true;
            for (Object item : (List<Object>) val) {
                if (!first) sb.append(',');
                first = false;
                writeVal(item, sb);
            }
            sb.append(']');
        } else {
            writeStr(String.valueOf(val), sb);
        }
    }

    private static void writeStr(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String json) {
        if (json == null || json.trim().isEmpty()) return new LinkedHashMap<String, Object>();
        Object o = new Parser(json).parseVal();
        if (!(o instanceof Map)) throw new IllegalArgumentException("Expected JSON object");
        return (Map<String, Object>) o;
    }

    private static final class Parser {
        final String s;
        int p = 0;
        Parser(String s) { this.s = s; }

        void ws() {
            while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++;
        }

        Object parseVal() {
            ws();
            char c = s.charAt(p);
            if (c == '{') return parseObj();
            if (c == '[') return parseArr();
            if (c == '"') return parseStr();
            if (s.startsWith("true", p)) { p += 4; return Boolean.TRUE; }
            if (s.startsWith("false", p)) { p += 5; return Boolean.FALSE; }
            if (s.startsWith("null", p)) { p += 4; return null; }
            int start = p;
            if (s.charAt(p) == '-') p++;
            while (p < s.length() && Character.isDigit(s.charAt(p))) p++;
            return Long.valueOf(s.substring(start, p));
        }

        Map<String, Object> parseObj() {
            p++;
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            ws();
            if (s.charAt(p) == '}') { p++; return m; }
            while (true) {
                ws();
                String k = parseStr();
                ws(); p++; // ':'
                m.put(k, parseVal());
                ws();
                if (s.charAt(p) == ',') p++;
                else if (s.charAt(p) == '}') { p++; return m; }
            }
        }

        List<Object> parseArr() {
            p++;
            List<Object> list = new ArrayList<Object>();
            ws();
            if (s.charAt(p) == ']') { p++; return list; }
            while (true) {
                list.add(parseVal());
                ws();
                if (s.charAt(p) == ',') p++;
                else if (s.charAt(p) == ']') { p++; return list; }
            }
        }

        String parseStr() {
            p++;
            StringBuilder sb = new StringBuilder();
            while (p < s.length()) {
                char c = s.charAt(p++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    char e = s.charAt(p++);
                    if (e == 'u') {
                        sb.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
                        p += 4;
                    } else if (e == 'n') sb.append('\n');
                    else if (e == 'r') sb.append('\r');
                    else if (e == 't') sb.append('\t');
                    else sb.append(e);
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated string");
        }
    }
}
