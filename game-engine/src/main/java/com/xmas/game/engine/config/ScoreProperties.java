package com.xmas.game.engine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Leaderboard score extras beyond what a nation has built up. */
@Getter
@Setter
@ConfigurationProperties(prefix = "game.score")
public class ScoreProperties {

    /**
     * Added to the score of the nation that launched for Mars and won, and of every other nation in its alliance
     * (as the alliance stood when the game ended).
     */
    private long marsAllianceBonus = 1_000_000;

    /**
     * Added to the score of every nation in an alliance with at least one other nation (a founder alone doesn't
     * count, or a $10k alliance of one would be a $500k bargain).
     */
    private long allianceMemberBonus = 500_000;
}
