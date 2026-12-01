package com.xmas.game.engine.admin;

import com.xmas.game.actions.config.ActionProperties;
import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.combat.config.CombatProperties;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.config.EspionageProperties;
import com.xmas.game.engine.config.NationProperties;
import com.xmas.game.engine.config.PalaceProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.config.ResearchProperties;
import com.xmas.game.engine.config.SpecialWeaponProperties;
import com.xmas.game.engine.config.UnProperties;
import com.xmas.game.engine.config.UpkeepProperties;
import com.xmas.game.engine.config.WarProperties;
import com.xmas.game.engine.config.WorldEventProperties;
import com.xmas.game.engine.entity.BalanceOverrideEntity;
import com.xmas.game.engine.repository.BalanceOverrideRepository;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The balance sheet: every price and stat in the game, read from and written to the live configuration
 * beans, so a change takes effect at once in every game. Changes are saved as overrides and applied
 * again on every start; the config file stays the default. The clock (tick speed) is not here: it is
 * scheduled once at start.
 */
@Slf4j
@Service
public class BalanceService implements SmartInitializingSingleton {

    public enum Type { INTEGER, DECIMAL, BOOLEAN, TEXT, INTEGER_LIST, DECIMAL_LIST }

    /** One editable value and where it lives. */
    private record Entry(String key, String group, String section, String label, Type type, String unit,
                         boolean nullable, BeanWrapper bean, String property) {

        String read() {
            return format(bean.getPropertyValue(property));
        }
    }

    public record Group(String key, String title, String description, List<Setting> settings) {
    }

    public record Setting(String key, String section, String label, String hint, Type type, String unit,
                          String value, String defaultValue, boolean overridden, String updatedBy, Instant updatedAt) {
    }

    private static final int MAX_TEXT = 500;
    private static final String SHOP = "shop-";

    private final BalanceOverrideRepository repository;
    private final ActionDefinitionCatalog catalog;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<String, String[]> groups = new LinkedHashMap<>();   // key -> {title, description}
    private final Map<String, String> defaults = new HashMap<>();
    private final Map<String, String> hints;

    public BalanceService(BalanceOverrideRepository repository, ActionDefinitionCatalog catalog,
                          ActionProperties actions, NationProperties nations, EconomyProperties economy,
                          UpkeepProperties upkeep, CombatProperties combat, SpecialWeaponProperties specialWeapons,
                          EspionageProperties espionage,
                          ResearchProperties research, PalaceProperties palace, PopularityProperties popularity,
                          UnProperties un, WorldEventProperties worldEvents, WarProperties war) {
        this.repository = repository;
        this.catalog = catalog;
        this.hints = ConfigHints.load("application.yaml");
        for (ActionCategory category : ActionCategory.values()) {
            group(SHOP + kebab(category.name()), "Shop: " + humanize(category.name()),
                    "Price, build time and limit of everything in this part of the shop."
                            + (category == ActionCategory.RESEARCH ? " Research prices and times are for level 1; "
                            + "higher levels multiply them (see Research)." : ""));
            for (ActionType type : ActionType.values()) {
                ActionProperties.Definition definition = actions.getDefinitions().get(type);
                if (type.getCategory() == category && definition != null) {
                    shopItem(type, definition);
                }
            }
        }
        bean("start", "Starting position", "What every nation starts a new game with.",
                "game.nations.start", nations.getStart());
        bean("economy", "Economy", "Income per tick from each building, and food for industry.",
                "game.economy", economy);
        bean("upkeep", "Upkeep", "What each unit costs per tick, and what happens when it can't be paid.",
                "game.upkeep", upkeep);
        bean("combat", "Combat", "Attack and defense of each unit and how battles end.", "game.combat", combat);
        bean("war", "War spoils", "What a won battle brings home: plunder always, land for a crushing win.",
                "game.war", war);
        bean("special-weapons", "Nukes and defence", "Warheads, interception and destruction.",
                "game.special-weapons", specialWeapons);
        bean("espionage", "Espionage and protection", "Spy operations and how well leaders are protected.",
                "game.espionage", espionage);
        bean("research", "Research", "What each research level does (one value per level), and how levels cost more.",
                "game.research", research);
        bean("research", null, null, "game.actions", actions);
        bean("palace", "Palace", "Tier prices, tokens and damage.", "game.palace", palace);
        bean("popularity", "Popularity", "What lifts and sinks a leader's popularity.", "game.popularity", popularity);
        bean("un", "United Nations", "Votes, resolutions and how long they last (in ticks; 12 ticks = 1 minute).",
                "game.un", un);
        bean("world-events", "World events", "How strong each event the game master starts is, and how long it lasts.",
                "game.world-events", worldEvents);
    }

    /** Remember the config defaults, then put back what the admin changed before games start ticking. */
    @Override
    public void afterSingletonsInstantiated() {
        entries.values().forEach(e -> defaults.put(e.key(), e.read()));
        for (BalanceOverrideEntity saved : repository.findAll()) {
            Entry entry = entries.get(saved.getKey());
            if (entry == null) {
                log.warn("Ignoring saved balance override for unknown setting {}", saved.getKey());
                continue;
            }
            try {
                apply(entry, saved.getValue());
            } catch (RuntimeException e) {
                log.warn("Ignoring saved balance override {}={}: {}", saved.getKey(), saved.getValue(), e.getMessage());
            }
        }
        catalog.reload();
        log.info("Balance sheet: {} settings, {} changed by an admin", entries.size(), repository.count());
    }

    @Transactional(readOnly = true)
    public List<Group> sheet() {
        Map<String, BalanceOverrideEntity> saved = repository.findAll().stream()
                .collect(Collectors.toMap(BalanceOverrideEntity::getKey, o -> o));
        Map<String, List<Setting>> byGroup = new LinkedHashMap<>();
        groups.keySet().forEach(g -> byGroup.put(g, new ArrayList<>()));
        entries.values().forEach(e -> byGroup.get(e.group()).add(view(e, saved.get(e.key()))));
        return byGroup.entrySet().stream()
                .filter(g -> !g.getValue().isEmpty())
                .map(g -> new Group(g.getKey(), groups.get(g.getKey())[0], groups.get(g.getKey())[1], g.getValue()))
                .toList();
    }

    @Transactional
    public Setting change(String key, String value, String admin) {
        Entry entry = require(key);
        String applied = apply(entry, value);
        if (applied.equals(defaults.get(key))) {
            repository.deleteById(key);
        } else {
            repository.save(BalanceOverrideEntity.builder()
                    .key(key).value(applied).updatedBy(admin).updatedAt(Instant.now()).build());
        }
        afterChange(entry);
        log.info("Balance: {} set {} = {} (default {})", admin, key, applied, defaults.get(key));
        return view(entry, repository.findById(key).orElse(null));
    }

    @Transactional
    public Setting reset(String key, String admin) {
        Entry entry = require(key);
        apply(entry, defaults.get(key));
        repository.deleteById(key);
        afterChange(entry);
        log.info("Balance: {} reset {} to {}", admin, key, defaults.get(key));
        return view(entry, null);
    }

    // ----- Registration -----

    private void group(String key, String title, String description) {
        groups.putIfAbsent(key, new String[] {title, description});
    }

    /** Every simple field of a configuration bean, in declaration order. */
    private void bean(String group, String title, String description, String prefix, Object target) {
        if (title != null) {
            group(group, title, description);
        }
        BeanWrapper bean = wrap(target);
        for (Field field : fieldsOf(target.getClass())) {
            String name = field.getName();
            if (!bean.isWritableProperty(name)) {
                continue;
            }
            Type type = typeOf(bean.getPropertyTypeDescriptor(name));
            if (type == null) {
                continue;   // maps, nested beans and lists of non-numbers are not editable here
            }
            String unit = name.endsWith("Millis") ? "ms" : null;
            add(new Entry(prefix + "." + kebab(name), group, null, humanize(name), type, unit, false, bean, name));
        }
    }

    private void shopItem(ActionType type, ActionProperties.Definition definition) {
        String group = SHOP + kebab(type.getCategory().name());
        String prefix = "game.actions.definitions." + kebab(type.name());
        String section = itemName(type);
        BeanWrapper bean = wrap(definition);
        if (type != ActionType.SEND_MONEY) {
            add(new Entry(prefix + ".cost-cash", group, section, "Price", Type.INTEGER, null, false, bean, "costCash"));
        }
        add(new Entry(prefix + ".duration-millis", group, section, "Build time", Type.INTEGER, "ms", false, bean,
                "durationMillis"));
        add(new Entry(prefix + ".max-total", group, section, "Max owned", Type.INTEGER, null, true, bean, "maxTotal"));
        add(new Entry(prefix + ".max-per-game", group, section, "Max per game", Type.INTEGER, null, true, bean,
                "maxPerGame"));
        add(new Entry(prefix + ".description", group, section, "Description", Type.TEXT, null, false, bean,
                "description"));
    }

    private void add(Entry entry) {
        entries.put(entry.key(), entry);
    }

    private static List<Field> fieldsOf(Class<?> type) {
        return Arrays.stream(type.getDeclaredFields())
                .filter(f -> !Modifier.isStatic(f.getModifiers()))
                .toList();
    }

    private static Type typeOf(TypeDescriptor descriptor) {
        if (descriptor == null) {
            return null;
        }
        Class<?> raw = descriptor.getObjectType();
        if (raw == Integer.class || raw == Long.class) {
            return Type.INTEGER;
        }
        if (raw == Double.class || raw == Float.class) {
            return Type.DECIMAL;
        }
        if (raw == Boolean.class) {
            return Type.BOOLEAN;
        }
        if (raw == String.class) {
            return Type.TEXT;
        }
        if (List.class.isAssignableFrom(raw) && descriptor.getElementTypeDescriptor() != null) {
            Class<?> element = descriptor.getElementTypeDescriptor().getObjectType();
            if (element == Integer.class || element == Long.class) {
                return Type.INTEGER_LIST;
            }
            if (element == Double.class) {
                return Type.DECIMAL_LIST;
            }
        }
        return null;
    }

    // ----- Reading and writing -----

    private Entry require(String key) {
        Entry entry = entries.get(key);
        if (entry == null) {
            throw new BadRequestException("No balance setting " + key);
        }
        return entry;
    }

    /** Checks and writes a value; returns it in its stored form. */
    private String apply(Entry entry, String raw) {
        String value = raw == null ? "" : raw.trim();
        Object parsed = parse(entry, value);
        entry.bean().setPropertyValue(entry.property(), parsed);
        return entry.read();
    }

    private static Object parse(Entry entry, String value) {
        if (value.isEmpty()) {
            if (entry.nullable()) {
                return null;
            }
            if (entry.type() != Type.TEXT) {
                throw new BadRequestException(entry.label() + " needs a value");
            }
        }
        try {
            return switch (entry.type()) {
                case INTEGER -> notNegative(entry, Long.parseLong(value));
                case DECIMAL -> notNegative(entry, Double.parseDouble(value));
                case BOOLEAN -> {
                    if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                        throw new BadRequestException(entry.label() + " is true or false");
                    }
                    yield Boolean.parseBoolean(value);
                }
                case TEXT -> {
                    if (value.length() > MAX_TEXT) {
                        throw new BadRequestException(entry.label() + " is at most " + MAX_TEXT + " characters");
                    }
                    yield value;
                }
                case INTEGER_LIST, DECIMAL_LIST -> {
                    List<Object> list = new ArrayList<>();
                    for (String part : value.split(",")) {
                        String p = part.trim();
                        list.add(entry.type() == Type.INTEGER_LIST ? notNegative(entry, Long.parseLong(p))
                                : notNegative(entry, Double.parseDouble(p)));
                    }
                    yield list.stream().map(String::valueOf).collect(Collectors.joining(","));
                }
            };
        } catch (NumberFormatException e) {
            throw new BadRequestException(entry.label() + ": \"" + value + "\" is not "
                    + (entry.type() == Type.INTEGER || entry.type() == Type.INTEGER_LIST ? "a whole number" : "a number"));
        }
    }

    private static <N extends Number> N notNegative(Entry entry, N n) {
        if (n.doubleValue() < 0 || Double.isNaN(n.doubleValue()) || Double.isInfinite(n.doubleValue())) {
            throw new BadRequestException(entry.label() + " can't be negative");
        }
        return n;
    }

    /** Action prices live in a catalog built from the config: rebuild it after a shop change. */
    private void afterChange(Entry entry) {
        if (entry.key().startsWith("game.actions.")) {
            catalog.reload();
        }
    }

    private Setting view(Entry e, BalanceOverrideEntity saved) {
        String value = e.read();
        return new Setting(e.key(), e.section(), e.label(), hints.get(e.key()), e.type(), e.unit(), value,
                defaults.getOrDefault(e.key(), value), saved != null,
                Optional.ofNullable(saved).map(BalanceOverrideEntity::getUpdatedBy).orElse(null),
                Optional.ofNullable(saved).map(BalanceOverrideEntity::getUpdatedAt).orElse(null));
    }

    private static BeanWrapper wrap(Object target) {
        BeanWrapperImpl bean = new BeanWrapperImpl(target);
        bean.setConversionService(DefaultConversionService.getSharedInstance());
        return bean;
    }

    static String format(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Double || value instanceof Float) {
            return BigDecimal.valueOf(((Number) value).doubleValue()).stripTrailingZeros().toPlainString();
        }
        if (value instanceof Collection<?> list) {
            return list.stream().map(BalanceService::format).collect(Collectors.joining(","));
        }
        return String.valueOf(value);
    }

    /** "farmYield" → "farm-yield", "PERSONAL_PROTECTION" → "personal-protection" */
    static String kebab(String name) {
        if (name.equals(name.toUpperCase(Locale.ROOT))) {
            return name.toLowerCase(Locale.ROOT).replace('_', '-');
        }
        return name.replaceAll("([a-z0-9])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT);
    }

    /** "farmYield" → "Farm yield", "PERSONAL_PROTECTION" → "Personal protection" */
    static String humanize(String name) {
        String words = kebab(name).replace('-', ' ');
        // Missile batteries are called defensive drone units in the game (the code keeps the old name).
        words = words.replace("missile battery", "defensive drone unit");
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private static String itemName(ActionType type) {
        return humanize(type.name().replaceFirst("^(RESEARCH|SPACE)_", ""));
    }
}
