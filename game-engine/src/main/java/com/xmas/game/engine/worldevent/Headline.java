package com.xmas.game.engine.worldevent;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.engine.domain.WorldEventType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A real 2026 news story the game master can start as a world event. Its effects are small and hit
 * every nation alike: building yields, prices and build/research times while it lasts, and one-off
 * popularity or cash when it starts. Fractions are changes (+0.05 = 5% more).
 */
public record Headline(String key, String title, String theme, String headline, String basis, String month,
                       String source, double farms, double factories, double robotFactories, double banks,
                       int popularity, long cashAmount, double cashShare, Map<ActionCategory, Double> price,
                       double buildTime, double researchTime) {

    /** Whether something stays in force for a while (yields, prices, times); otherwise it only happens at once. */
    public boolean timed() {
        return farms != 0 || factories != 0 || robotFactories != 0 || banks != 0
                || price.values().stream().anyMatch(v -> v != 0) || buildTime != 0 || researchTime != 0;
    }

    /** Welcome (all good), unwelcome (all bad) or both. Cheaper and faster count as good. */
    public WorldEventType.Effect effect() {
        boolean good = farms > 0 || factories > 0 || robotFactories > 0 || banks > 0 || popularity > 0
                || cashAmount > 0 || cashShare > 0 || price.values().stream().anyMatch(v -> v < 0)
                || buildTime < 0 || researchTime < 0;
        boolean bad = farms < 0 || factories < 0 || robotFactories < 0 || banks < 0 || popularity < 0
                || cashAmount < 0 || cashShare < 0 || price.values().stream().anyMatch(v -> v > 0)
                || buildTime > 0 || researchTime > 0;
        return good && bad ? WorldEventType.Effect.MIXED : bad ? WorldEventType.Effect.NERF : WorldEventType.Effect.BOOST;
    }

    /** "Farms +10% · Factories −5% · Army 10% dearer · Research 10% faster · Popularity +3", at this strength. */
    public String summary(double strength) {
        List<String> parts = new ArrayList<>();
        yieldPart(parts, "Farms", farms * strength);
        yieldPart(parts, "Factories", factories * strength);
        yieldPart(parts, "Robot factories", robotFactories * strength);
        yieldPart(parts, "Banks", banks * strength);
        price.forEach((category, change) -> {
            long pct = Math.round(change * strength * 100);
            if (pct != 0) {
                parts.add("%s %d%% %s".formatted(categoryName(category), Math.abs(pct), pct > 0 ? "dearer" : "cheaper"));
            }
        });
        timePart(parts, "Building", buildTime * strength);
        timePart(parts, "Research", researchTime * strength);
        long pop = Math.round(popularity * strength);
        if (pop != 0) {
            parts.add("Popularity %s%d".formatted(pop > 0 ? "+" : "−", Math.abs(pop)));
        }
        long cash = Math.round(cashAmount * strength);
        if (cash != 0) {
            parts.add("Cash %s$%,d".formatted(cash > 0 ? "+" : "−", Math.abs(cash)).replace(' ', ','));
        }
        long share = Math.round(cashShare * strength * 100);
        if (share != 0) {
            parts.add("Treasuries %s%d%%".formatted(share > 0 ? "+" : "−", Math.abs(share)));
        }
        return String.join(" · ", parts);
    }

    private static void yieldPart(List<String> parts, String name, double change) {
        long pct = Math.round(change * 100);
        if (pct != 0) {
            parts.add("%s %s%d%%".formatted(name, pct > 0 ? "+" : "−", Math.abs(pct)));
        }
    }

    private static void timePart(List<String> parts, String name, double change) {
        long pct = Math.round(change * 100);
        if (pct != 0) {
            parts.add("%s %d%% %s".formatted(name, Math.abs(pct), pct < 0 ? "faster" : "slower"));
        }
    }

    private static String categoryName(ActionCategory category) {
        return switch (category) {
            case PERSONAL_PROTECTION -> "Protection";
            case SPECIAL_WEAPONS -> "Special weapons";
            default -> category.name().charAt(0) + category.name().substring(1).toLowerCase(Locale.ROOT);
        };
    }
}
