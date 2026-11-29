package com.xmas.game.engine.domain;

import lombok.Getter;

/**
 * What the game master can unleash on the world. A timed event stays in force for the minutes the
 * game master picks; a one-off event does its damage (or good) at once. A targetable event may name
 * a nation and otherwise picks its own. Minor events are small nudges (a few percent, a few points);
 * the effect says whether nations will welcome it.
 */
@Getter
public enum WorldEventType {
    // Major
    CHRISTMAS_TRUCE("Christmas Truce", Effect.BOOST, false, false, true),
    MARKET_CRASH("Market Crash", Effect.NERF, false, false, true),
    SANTAS_GIFT("Santa's Gift", Effect.BOOST, false, true, false),
    PANDEMIC("Pandemic", Effect.NERF, false, false, true),
    ECONOMIC_BOOM("Economic Boom", Effect.BOOST, false, false, true),
    GOLD_RUSH("Gold Rush", Effect.BOOST, false, true, true),
    GREAT_BLIZZARD("Great Blizzard", Effect.NERF, false, false, true),
    INTERNET_BLACKOUT("Internet Blackout", Effect.NERF, false, false, true),
    STEEL_SHORTAGE("Steel Shortage", Effect.NERF, false, false, true),
    NUCLEAR_SUMMIT("Nuclear Summit", Effect.MIXED, false, false, true),
    BANK_HOLIDAY("Bank Holiday", Effect.NERF, false, false, true),
    EARTHQUAKE("Earthquake", Effect.NERF, false, true, false),
    ROYAL_SCANDAL("Royal Scandal", Effect.NERF, false, true, false),
    CHRISTMAS_MIRACLE("Christmas Miracle", Effect.BOOST, false, false, false),
    MUTINY("Mutiny", Effect.NERF, false, true, false),
    ROBIN_HOOD("Robin Hood", Effect.MIXED, false, false, false),
    SPY_SCANDAL("Spy Scandal", Effect.NERF, false, false, false),

    // Minor
    BUMPER_HARVEST("Bumper Harvest", Effect.BOOST, true, false, true),
    TRADE_DEAL("Trade Deal", Effect.BOOST, true, false, true),
    AI_BOOM("AI Boom", Effect.BOOST, true, false, true),
    RATE_CUT("Rate Cut", Effect.BOOST, true, false, true),
    REBATE_CHECKS("Rebate Checks", Effect.BOOST, true, false, false),
    VIRAL_MOMENT("Viral Moment", Effect.BOOST, true, true, false),
    AI_HOTLINE("AI Hotline", Effect.BOOST, true, false, true),
    HEATWAVE("Heatwave", Effect.NERF, true, false, true),
    POWER_CUTS("Power Cuts", Effect.NERF, true, false, true),
    CHIP_CURBS("Chip Export Curbs", Effect.NERF, true, false, true),
    TECH_SELLOFF("Tech Selloff", Effect.NERF, true, false, true),
    TYCOON_SPY_AFFAIR("Tycoon's Spy Affair", Effect.NERF, true, true, true),
    EMAIL_OUTAGE("Email Outage", Effect.NERF, true, false, true),
    GAFFE("Gaffe", Effect.NERF, true, true, false),

    /** A real 2026 headline from the HeadlineCatalog; the event's headlineKey says which. */
    HEADLINE("Headline", Effect.MIXED, true, false, true);

    /** Whether nations will welcome the event. */
    public enum Effect { BOOST, NERF, MIXED }

    private final String label;
    private final Effect effect;
    private final boolean minor;
    private final boolean targetable;
    private final boolean timed;

    WorldEventType(String label, Effect effect, boolean minor, boolean targetable, boolean timed) {
        this.label = label;
        this.effect = effect;
        this.minor = minor;
        this.targetable = targetable;
        this.timed = timed;
    }
}
