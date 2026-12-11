package com.esp.pult;

import java.util.*;

/** Минимальный JSON-парсер/сериализатор (без внешних зависимостей). */
final class Json {
    private final String s;
    private int i;
    private Json(String s) { this.s = s; }

    static Map<String, Object> parseObject(String s) throws Exception {
        Json p = new Json(s);
        p.ws();
        Object o = p.value();
        if (!(o instanceof Map)) throw new IllegalArgumentException("expected object");
        return (Map<String, Object>) o;
    }

    private void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
    private char peek() { ws(); return i < s.length() ? s.charAt(i) : '\0'; }
    private void expect(char c) throws Exception {
        ws();
        if (i >= s.length() || s.charAt(i) != c) throw new IllegalArgumentException("expected " + c + " at " + i);
        i++;
    }

    private Object value() throws Exception {
        char c = peek();
        if (c == '{') return object();
        if (c == '[') return array();
        if (c == '"') return string();
        if (c == 't') { i += 4; return Boolean.TRUE; }
        if (c == 'f') { i += 5; return Boolean.FALSE; }
        if (c == 'n') { i += 4; return null; }
        return number();
    }

    private Map<String, Object> object() throws Exception {
        expect('{');
        Map<String, Object> m = new LinkedHashMap<>();
        if (peek() == '}') { i++; return m; }
        while (true) {
            String k = string();
            expect(':');
            m.put(k, value());
            char c = peek();
            if (c == ',') { i++; continue; }
            if (c == '}') { i++; break; }
            throw new IllegalArgumentException("bad object at " + i);
        }
        return m;
    }

    private List<Object> array() throws Exception {
        expect('[');
        List<Object> a = new ArrayList<>();
        if (peek() == ']') { i++; return a; }
        while (true) {
            a.add(value());
            char c = peek();
            if (c == ',') { i++; continue; }
            if (c == ']') { i++; break; }
            throw new IllegalArgumentException("bad array at " + i);
        }
        return a;
    }

    private String string() throws Exception {
        expect('"');
        StringBuilder b = new StringBuilder();
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == '"') return b.toString();
            if (c == '\\') {
                if (i >= s.length()) break;
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 'r': b.append('\r'); break;
                    case 't': b.append('\t'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u':
                        if (i + 4 <= s.length()) {
                            b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                        }
                        break;
                    default: b.append(e);
                }
            } else b.append(c);
        }
        throw new IllegalArgumentException("unterminated string");
    }

    private Number number() throws Exception {
        ws();
        int st = i;
        while (i < s.length() && ("-+.eE0123456789".indexOf(s.charAt(i)) >= 0)) i++;
        if (st == i) throw new IllegalArgumentException("bad number at " + i);
        String n = s.substring(st, i);
        if (n.contains(".") || n.contains("e") || n.contains("E")) return Double.parseDouble(n);
        return Long.parseLong(n);
    }

    static String str(Object o) { return o == null ? "" : String.valueOf(o); }
    static int num(Object o, int def) {
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(str(o)); } catch (Exception e) { return def; }
    }
    static double dbl(Object o, double def) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        try { return Double.parseDouble(str(o)); } catch (Exception e) { return def; }
    }

    /** Экранировать строку для JSON. */
    static String quote(String v) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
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
        return b.append('"').toString();
    }
}
