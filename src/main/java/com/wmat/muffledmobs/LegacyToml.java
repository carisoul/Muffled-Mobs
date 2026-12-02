package com.wmat.muffledmobs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Just enough TOML to read an old NeoForge config: {@code key = value} lines, {@code [section]} headers (keys come
 * back as {@code "section.key"}), {@code #} comments, numbers (Long or Double), booleans, quoted strings and string
 * lists ({@code ["a", "b"]}, also spread over several lines). Anything else is skipped.
 */
public final class LegacyToml {
    private LegacyToml() {}

    public static Map<String, Object> read(Path file) throws IOException {
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    public static Map<String, Object> parse(String text) {
        Map<String, Object> out = new LinkedHashMap<>();
        String section = "";
        String pending = null; // a list value still waiting for its closing ]
        for (String raw : text.split("\\R")) {
            String line = stripComment(raw).trim();
            if (pending != null) {
                pending += " " + line;
                if (!line.contains("]")) continue;
                line = pending;
                pending = null;
            }
            if (line.isEmpty()) continue;
            if (line.startsWith("[") && !line.contains("=")) {
                section = unquote(line.substring(1, line.lastIndexOf(']') > 0 ? line.lastIndexOf(']') : line.length()).trim());
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String value = line.substring(eq + 1).trim();
            if (value.startsWith("[") && !value.contains("]")) {
                pending = line;
                continue;
            }
            String key = unquote(line.substring(0, eq).trim());
            Object v = value(value);
            if (v != null) out.put(section.isEmpty() ? key : section + "." + key, v);
        }
        return out;
    }

    private static Object value(String s) {
        if (s.equals("true")) return Boolean.TRUE;
        if (s.equals("false")) return Boolean.FALSE;
        if (s.startsWith("\"") || s.startsWith("'")) return unquote(s);
        if (s.startsWith("[")) {
            List<String> list = new ArrayList<>();
            String body = s.substring(1, s.lastIndexOf(']')).trim();
            for (String item : splitList(body)) {
                item = item.trim();
                if (!item.isEmpty()) list.add(unquote(item));
            }
            return list;
        }
        String n = s.replace("_", "");
        try {
            if (n.matches("[+-]?\\d+")) return Long.parseLong(n);
            return Double.parseDouble(n);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Splits on commas that are not inside quotes. */
    private static List<String> splitList(String body) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (char c : body.toCharArray()) {
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == ',') {
                parts.add(cur.toString());
                cur.setLength(0);
                continue;
            }
            cur.append(c);
        }
        parts.add(cur.toString());
        return parts;
    }

    private static String stripComment(String line) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#') {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && (s.charAt(0) == '"' || s.charAt(0) == '\'') && s.charAt(s.length() - 1) == s.charAt(0)) {
            String inner = s.substring(1, s.length() - 1);
            return s.charAt(0) == '"' ? inner.replace("\\\"", "\"").replace("\\\\", "\\") : inner;
        }
        return s;
    }
}
