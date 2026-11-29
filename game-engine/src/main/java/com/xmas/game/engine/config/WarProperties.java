package com.xmas.game.engine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** What a won battle brings home: a little gold always, a plot of land only for a crushing win. */
@Getter
@Setter
@ConfigurationProperties(prefix = "game.war")
public class WarProperties {

    /** Plunder: this share of the loser's cash, times the share of their forces destroyed... */
    private double plunderShare = 0.10;
    /** ...but never more than this many ticks of the loser's income. */
    private double plunderMaxIncomeTicks = 12;
    /** A win that destroys at least this share of the loser's forces also takes one plot of land. */
    private double landCaptureLossFraction = 0.6;
    /** Land is never taken from a nation down to this many plots... */
    private int landFloor = 30;
    /** ...nor given to a nation that already has this many. */
    private int landCeiling = 50;
}
