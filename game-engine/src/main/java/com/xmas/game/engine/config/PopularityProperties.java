package com.xmas.game.engine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "game.popularity")
public class PopularityProperties {

    /** Popularity runs 0..100 (0 topples the government); players begin here. */
    private int startingPopularity = 50;

    private int declareWarPenalty = 3;
    /** Only when the war was fought: at least one battle or strike between the two since it was declared. */
    private int declarePeaceBonus = 1;
    /** Aid earns the sender sendMoneyBonus (diminishing like parades) only from this amount up. */
    private int sendMoneyBonus = 3;
    private long sendMoneyBonusMinAmount = 10_000;
    /** The most one gift may be, and the ticks a nation must wait between two gifts (to anyone). */
    private long sendMoneyMaxAmount = 150_000;
    private long sendMoneyCooldownTicks = 120;
    private int paradeBonus = 8;
    private int praiseBonus = 4;
    /** Each successive parade/praise on a player is multiplied by decay^boostCount until they hold an election. */
    private double paradePraiseDecay = 0.6;
    /** Ticks between two parades by the same nation. */
    private long paradeCooldownTicks = 36;
    /** Parades a leader may hold between two elections. */
    private int paradesPerElection = 3;
    /** Every this many ticks a player's boost count drops by one, so parades and praise slowly regain strength. */
    private long boostRecoveryTicks = 120;
    /** How many ticks a player is frozen (military actions only) after holding an election. */
    private long electionFreezeTicks = 20;

    // Popularity a target loses when their nation is hit (a weakened leader becomes vulnerable).
    private int nukeVictimPenalty = 15;
    // A nuclear strike destabilizes everyone: every player loses this, plus the aggressor loses extra.
    private int nukeGlobalDrop = 3;
    private int nukeAttackerPenalty = 10;
    // Fusion strikes: the same three, larger.
    private int fusionVictimPenalty = 25;
    private int fusionGlobalDrop = 5;
    private int fusionAttackerPenalty = 15;
    private int attackVictimPenalty = 5;
    /** Each lost battle is multiplied by decay^warStrain; strain drops by one every recovery-ticks ticks. */
    private double attackPenaltyDecay = 0.7;
    /** A lost battle always costs the defender at least this much, after war strain and Propaganda Ministry. */
    private int attackVictimMinPenalty = 5;
    private long warStrainRecoveryTicks = 60;
    private int sabotageVictimPenalty = 6;
    private int cyberVictimPenalty = 6;
    private int heistVictimPenalty = 3;

    /** Income is scaled by 1 + (popularity - 50) * this, clamped to [minIncomeFactor, maxIncomeFactor]. */
    private double incomePerPopularityPoint = 0.01;
    private double minIncomeFactor = 0.5;
    private double maxIncomeFactor = 1.5;

    /** Below this popularity a leader can be assassinated. At 0 the government falls. */
    private int vulnerabilityThreshold = 25;

    /**
     * Unrest: popularity drifts down towards the rest point (unrestAbove, raised by monuments) by one
     * point every unrestTicks, and every highUnrestTicks above highUnrestAbove. Below the rest point
     * it doesn't fall by itself.
     */
    private int unrestAbove = 50;
    private long unrestTicks = 60;
    private int highUnrestAbove = 75;
    private long highUnrestTicks = 30;

    /** Each monument raises the rest point by this much (never above highUnrestAbove). */
    private int monumentRestPoints = 5;
    /**
     * Below the rest point, monuments pull popularity back up: one point every this many ticks per
     * monument (20 minutes for one, 4 for five).
     */
    private long monumentRecoveryTicks = 240;
    /** Popularity the target loses when spies topple one of its monuments (before Propaganda Ministry). */
    private int monumentToppledPenalty = 3;

    /** The popularity a nation with this many monuments settles at: unrest above it, recovery below. */
    public int restPoint(int monuments) {
        return Math.min(highUnrestAbove, unrestAbove + Math.max(0, monuments) * monumentRestPoints);
    }

    /** Fallout and fear every nation suffers when a strike lands (bunkers shelter it). */
    public int strikeGlobalDrop(boolean fusion) {
        return fusion ? fusionGlobalDrop : nukeGlobalDrop;
    }

    /** What the struck nation loses on top of the global drop (bunkers shelter it). */
    public int strikeVictimPenalty(boolean fusion) {
        return fusion ? fusionVictimPenalty : nukeVictimPenalty;
    }

    /** The aggressor's disgrace: paid on every strike, landed or not, and no bunker shelters it. */
    public int strikeAttackerPenalty(boolean fusion) {
        return fusion ? fusionAttackerPenalty : nukeAttackerPenalty;
    }

    /**
     * The most a strike can cost its launcher before Propaganda Ministry: the global drop with no bunker left to
     * shelter it, plus the attacker penalty.
     */
    public int strikeLauncherWorstCase(boolean fusion) {
        return strikeGlobalDrop(fusion) + strikeAttackerPenalty(fusion);
    }

    /** Public feast: costs the action's price plus this share of the treasury, lifts popularity, then a cooldown. */
    private double feastTreasuryShare = 0.05;
    private int feastBonus = 6;
    private long feastCooldownTicks = 120;

    /** A leader may praise another leader once every this many ticks (any leader: it is not per target). */
    private long praiseCooldownTicks = 120;
}
