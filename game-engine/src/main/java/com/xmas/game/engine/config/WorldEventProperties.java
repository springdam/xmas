package com.xmas.game.engine.config;

import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** World events the game master can start, and how strong each is. */
@Getter
@Setter
@ConfigurationProperties(prefix = "game.world-events")
public class WorldEventProperties {

    /** How long a timed event may last, in minutes; the game master picks one. */
    private List<Integer> durationMinutes = List.of(5, 10, 15);
    /** Used when the game master does not pick a duration; minor events last longer by default. */
    private int defaultDurationMinutes = 10;
    private int minorDefaultDurationMinutes = 15;
    /** Ticks in one minute of an event (12 at 5-second ticks; the fast profile shrinks it). */
    private long ticksPerMinute = 12;

    /** Christmas Truce: no strikes, and parades and praise lift popularity this much more. */
    private double truceBoostFactor = 2.0;
    /** Market Crash: every nation loses this share of its cash at once, then earns less for a while. */
    private double crashCashLoss = 0.10;
    private double crashIncomeFactor = 0.75;
    /** Santa's Gift: cash for the named nation, or the poorest. */
    private long giftAmount = 100_000;
    /** Pandemic: every nation loses popularity at once, and parades are banned for a while. */
    private int pandemicPopularityLoss = 5;
    /** Economic Boom: everyone earns more while it lasts. */
    private double boomIncomeFactor = 1.5;
    /** Gold Rush: one nation (named, or picked at random) earns this much more while it lasts. */
    private double goldRushIncomeFactor = 2.0;
    /** Earthquake: the struck nation loses this share of each kind of building. */
    private double earthquakeBuildingLoss = 0.25;
    /** Royal Scandal: the named nation, or the most popular leader, loses this much popularity. */
    private int scandalPopularityLoss = 15;
    /** Christmas Miracle: every leader gains this much popularity. */
    private int miraclePopularityGain = 10;
    /** Mutiny: the named nation, or the biggest army, loses this share of its troops. */
    private double mutinyTroopLoss = 0.25;
    /** Robin Hood: this share of the richest nation's cash goes to the poorest. */
    private double robinHoodShare = 0.20;
    /** Spy Scandal: every nation loses this share of its spies. */
    private double spyScandalLoss = 0.50;
    /** Minor events: a building type yields this share more or less while one lasts. */
    private double minorYieldChange = 0.05;
    /** Minor events: a leader gains or loses this much popularity. */
    private int minorPopularityChange = 3;
    /** Rebate Checks: cash for every nation. */
    private long rebateAmount = 10_000;
    /** Real 2026 headlines: every effect is multiplied by this (1 = as written; 0.5 = half as strong). */
    private double headlineStrength = 1.0;
    /** Past events kept in the overview, after the ones in force. */
    private int historyShown = 20;
}
