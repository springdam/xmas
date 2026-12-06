package com.xmas.game.engine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Per-tick upkeep of standing army units (about 0.25% of their price) and of spies and secret police, so neither
 * can grow without limit.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "game.upkeep")
public class UpkeepProperties {

    private long infantry = 5;
    private long tank = 20;
    private long stealthBomber = 60;
    private long specialOps = 35;
    /** A nuclear submarine at sea is costly to keep: crew, reactor and food. */
    private long nuclearSub = 400;
    /** Each spy, and each secret police officer (counter-intelligence). */
    private long spy = 50;
    private long counterIntel = 50;

    /** Share of each unit type (spies and police too) that deserts in a tick the nation can't pay its upkeep. */
    private double desertionFraction = 0.1;
}
