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
}
