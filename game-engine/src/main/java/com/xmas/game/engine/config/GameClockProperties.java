package com.xmas.game.engine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "game.clock")
public class GameClockProperties {

    /** Real time between two ticks: the game's speed. Lower is faster. */
    private long tickMillis = 5000;

    /**
     * The tick length every configured duration (build times, research, the palace's war rule) is written
     * for. At tickMillis = normalTickMillis the game runs as configured; at half of it, everything takes half
     * as long, so the whole game speeds up together.
     */
    private long normalTickMillis = 5000;

    /** Unused since game speed follows tickMillis; kept so old env files still bind. */
    private long gameTimeStepMillis = 5000;
}
