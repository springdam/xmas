package com.xmas.game.engine.worldevent;

import com.xmas.game.actions.domain.ActionCategory;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

/**
 * The real 2026 headlines the game master can start (world-headlines.json on the classpath). Effects
 * outside the small range are clamped, so a bad entry can't swing a game.
 */
@Slf4j
@Component
public class HeadlineCatalog {

    static final String RESOURCE = "world-headlines.json";
    private static final double MAX_CHANGE = 0.25;
    private static final int MAX_POPULARITY = 10;
    private static final long MAX_CASH = 50_000;

    private final Map<String, Headline> headlines;

    public HeadlineCatalog() {
        this(load());
    }

    HeadlineCatalog(List<Headline> headlines) {
        Map<String, Headline> byKey = new LinkedHashMap<>();
        headlines.forEach(h -> byKey.putIfAbsent(h.key(), h));
        this.headlines = Collections.unmodifiableMap(byKey);
        log.info("Loaded {} world headlines", byKey.size());
    }

    public List<Headline> all() {
        return List.copyOf(headlines.values());
    }

    public Optional<Headline> find(String key) {
        return Optional.ofNullable(key).map(headlines::get);
    }

    private static List<Headline> load() {
        try (InputStream in = HeadlineCatalog.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                log.warn("No {} on the classpath: no headline events", RESOURCE);
                return List.of();
            }
            Object parsed = new Yaml().load(in);   // JSON is YAML
            List<Headline> list = new ArrayList<>();
            if (parsed instanceof List<?> items) {
                for (Object item : items) {
                    if (item instanceof Map<?, ?> map) {
                        try {
                            list.add(parse(map));
                        } catch (RuntimeException e) {
                            log.warn("Skipping a headline in {}: {}", RESOURCE, e.getMessage());
                        }
                    }
                }
            }
            return list;
        } catch (IOException e) {
            log.warn("Could not read {}", RESOURCE, e);
            return List.of();
        }
    }

    static Headline parse(Map<?, ?> map) {
        Map<?, ?> effects = asMap(map.get("effects"));
        Map<?, ?> yield = asMap(effects.get("yield"));
        Map<?, ?> cash = asMap(effects.get("cash"));
        Map<?, ?> time = asMap(effects.get("time"));
        Map<ActionCategory, Double> price = new EnumMap<>(ActionCategory.class);
        asMap(effects.get("price")).forEach((k, v) -> {
            double change = clamp(num(v));
            if (change != 0) {
                price.put(ActionCategory.valueOf(String.valueOf(k)), change);
            }
        });
        String key = text(map.get("key"));
        if (key.isBlank()) {
            throw new IllegalArgumentException("a headline without a key");
        }
        return new Headline(key, text(map.get("title")), text(map.get("theme")), text(map.get("headline")),
                text(map.get("basis")), text(map.get("month")), text(map.get("source")),
                clamp(num(yield.get("farms"))), clamp(num(yield.get("factories"))),
                clamp(num(yield.get("robotFactories"))), clamp(num(yield.get("banks"))),
                (int) Math.max(-MAX_POPULARITY, Math.min(MAX_POPULARITY, Math.round(num(effects.get("popularity"))))),
                Math.max(-MAX_CASH, Math.min(MAX_CASH, Math.round(num(cash.get("amount"))))),
                Math.max(-0.05, Math.min(0.05, num(cash.get("share")))),
                Collections.unmodifiableMap(price), clamp(num(time.get("build"))), clamp(num(time.get("research"))));
    }

    private static Map<?, ?> asMap(Object o) {
        return o instanceof Map<?, ?> m ? m : Map.of();
    }

    private static String text(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static double num(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0.0;
    }

    private static double clamp(double change) {
        return Math.max(-MAX_CHANGE, Math.min(MAX_CHANGE, change));
    }
}
