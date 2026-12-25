package de.hawash.tempo.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kleiner JSON-Leser ohne fremde Bibliothek. Liefert Map, List, String, Double, Boolean oder null. */
public final class Json {
    private final String s;
    private int p;

    private Json(String s) { this.s = s; }

    public static Object parse(String text) {
        Json j = new Json(text);
        Object v = j.value(0);
        j.ws();
        if (j.p != text.length()) throw new IllegalArgumentException("Rest nach JSON bei " + j.p);
        return v;
    }

    private void ws() { while (p < s.length() && s.charAt(p) <= ' ') p++; }

    private char next() {
        if (p >= s.length()) throw new IllegalArgumentException("JSON zu kurz");
        return s.charAt(p++);
    }

    private Object value(int depth) {
        if (depth > 60) throw new IllegalArgumentException("JSON zu tief");
        ws();
        char c = next();
        switch (c) {
            case '{': {
                Map<String, Object> m = new LinkedHashMap<>();
                ws();
                if (p < s.length() && s.charAt(p) == '}') { p++; return m; }
                while (true) {
                    ws();
                    if (next() != '"') throw new IllegalArgumentException("Name erwartet bei " + p);
                    String k = string();
                    ws();
                    if (next() != ':') throw new IllegalArgumentException("Doppelpunkt erwartet bei " + p);
                    m.put(k, value(depth + 1));
                    ws();
                    char d = next();
                    if (d == '}') return m;
                    if (d != ',') throw new IllegalArgumentException("Komma erwartet bei " + p);
                }
            }
            case '[': {
                List<Object> l = new ArrayList<>();
                ws();
                if (p < s.length() && s.charAt(p) == ']') { p++; return l; }
                while (true) {
                    l.add(value(depth + 1));
                    ws();
                    char d = next();
                    if (d == ']') return l;
                    if (d != ',') throw new IllegalArgumentException("Komma erwartet bei " + p);
                }
            }
            case '"': return string();
            case 't': word("rue"); return Boolean.TRUE;
            case 'f': word("alse"); return Boolean.FALSE;
            case 'n': word("ull"); return null;
            default: {
                int a = p - 1;
                while (p < s.length() && "+-.eE0123456789".indexOf(s.charAt(p)) >= 0) p++;
                return Double.valueOf(s.substring(a, p));
            }
        }
    }

    private void word(String w) {
        if (!s.startsWith(w, p)) throw new IllegalArgumentException("Unbekanntes Wort bei " + p);
        p += w.length();
    }

    private String string() {
        StringBuilder b = new StringBuilder();
        while (true) {
            char c = next();
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            char e = next();
            switch (e) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u':
                    if (p + 4 > s.length()) throw new IllegalArgumentException("JSON zu kurz");
                    b.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
                    p += 4;
                    break;
                default: b.append(e);
            }
        }
    }
}
