package com.xmas.game.engine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "game.special-weapons")
public class SpecialWeaponProperties {

    /** Interception probability contributed per ICBM/nuke defence battery (airDefenseBatteries). */
    private double interceptionPerBattery = 0.10;

    /** Cap on the combined interception probability. */
    private double maxInterceptionProbability = 0.5;

    /** Fraction of each of the target's asset pools destroyed per fission warhead that lands. */
    private double destructionPerWarhead = 0.35;

    /**
     * The same for a fusion warhead. Real yields are hundreds of times larger, but blast area grows
     * only with yield^(2/3) and the target is a finite nation, so it lands at a few times fission.
     */
    private double fusionDestructionPerWarhead = 0.85;

    /** Palace tiers a landed fusion warhead knocks off, as a multiple of a fission one. */
    private int fusionPalaceDamageMultiplier = 2;

    /** Rival nations each spy satellite can watch at once. */
    private int satelliteSlots = 2;
    /** Chance an anti-satellite missile destroys a satellite, before the target's ICBM/nuke defences (same interception as warheads). */
    private double asatHitChance = 0.9;
    /** Popularity the launcher loses: the world dislikes debris in orbit. */
    private int asatPopularityCost = 2;
    /**
     * Share of nuke-strike popularity loss each secret bunker shelters its nation from (the victim's penalty and
     * the drop every nation takes; never the attacker's own penalty), up to bunkerMaxPopularityShield.
     */
    private double bunkerPopularityShield = 0.2;
    private double bunkerMaxPopularityShield = 0.8;
    /**
     * Stealth bombers and special ops lose this share of what infantry and tanks lose to a strike: bombers are
     * often airborne or dispersed, and special ops scatter (0.5 = one fission warhead takes 17.5% of them).
     */
    private double hardenedUnitLossShare = 0.5;
    /** Each early warning radar a nation has delays strikes on it by this much, and attacks by the second. */
    private long earlyWarningNukeDelayMillis = 60000;
    private long earlyWarningAttackDelayMillis = 30000;
}
