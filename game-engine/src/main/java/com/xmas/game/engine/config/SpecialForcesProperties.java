package com.xmas.game.engine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "game.special-forces")
public class SpecialForcesProperties {

    /** Assassination success (spy-equivalent) contributed per special-ops unit. */
    private double specialOpsAssassinationWeight = 3.0;
    /** Special-ops units lost per defending bodyguard on an assassination. */
    private double specialOpsLossPerBodyguard = 0.5;
}
