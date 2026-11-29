package com.xmas.game.engine.admin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;

/**
 * The comments in application.yaml, keyed by the setting they explain ("game.economy.farm-yield"),
 * so the balance sheet can show the same explanation the config file gives.
 */
@Slf4j
final class ConfigHints {

    private static final Pattern KEY = Pattern.compile("^(\\s*)([a-z0-9-]+):(.*)$");
    private static final Pattern COMMENT_LINE = Pattern.compile("^\\s*#\\s?(.*)$");

    private ConfigHints() {
    }

    static Map<String, String> load(String resource) {
        try (InputStream in = ConfigHints.class.getClassLoader().getResourceAsStream(resource)) {
            return in == null ? Map.of() : parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.warn("Could not read {} for balance hints", resource, e);
            return Map.of();
        }
    }

    static Map<String, String> parse(String yaml) {
        Map<String, String> hints = new HashMap<>();
        Deque<String[]> path = new ArrayDeque<>();   // {indent, key}
        StringBuilder above = new StringBuilder();
        for (String line : yaml.split("\\R")) {
            Matcher comment = COMMENT_LINE.matcher(line);
            if (comment.matches()) {
                above.append(above.isEmpty() ? "" : " ").append(comment.group(1).trim());
                continue;
            }
            Matcher key = KEY.matcher(line);
            if (!key.matches()) {
                above.setLength(0);
                continue;
            }
            int indent = key.group(1).length();
            while (!path.isEmpty() && Integer.parseInt(path.peek()[0]) >= indent) {
                path.pop();
            }
            path.push(new String[] {String.valueOf(indent), key.group(2)});
            StringBuilder full = new StringBuilder();
            path.descendingIterator().forEachRemaining(p -> full.append(full.isEmpty() ? "" : ".").append(p[1]));
            String inline = inlineComment(key.group(3));
            String hint = (above + (above.isEmpty() || inline.isEmpty() ? "" : " ") + inline).trim();
            if (!hint.isEmpty()) {
                hints.put(full.toString(), hint);
            }
            above.setLength(0);
        }
        return hints;
    }

    /** The "# ..." after a value, ignoring any # inside quotes. */
    private static String inlineComment(String rest) {
        boolean quoted = false;
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (c == '#' && !quoted && (i == 0 || Character.isWhitespace(rest.charAt(i - 1)))) {
                return rest.substring(i + 1).trim();
            }
        }
        return "";
    }
}
