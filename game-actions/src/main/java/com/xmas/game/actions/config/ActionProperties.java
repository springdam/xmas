package com.xmas.game.actions.config;

import com.xmas.game.actions.domain.ActionType;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "game.actions")
public class ActionProperties {

    private Map<ActionType, Definition> definitions = new EnumMap<>(ActionType.class);

    /** Researching level n costs cost x researchLevelCostFactors[n-1] and takes duration x the duration factor. */
    private List<Double> researchLevelCostFactors = List.of(1.0, 2.0, 3.0);
    private List<Double> researchLevelDurationFactors = List.of(1.0, 1.5, 2.0);

    /**
     * Transferring a tech to another nation costs this share of what the giver's level of it cost to research,
     * and takes this share of its research time.
     */
    private double transferTechnologyCostShare = 0.4;
    private double transferTechnologyTimeShare = 0.5;

    /** A spy operation flying a false flag costs this many times its price. */
    private double falseFlagCostFactor = 2.0;

    @Getter
    @Setter
    public static class Definition {
        private long costCash;
        private long durationMillis;
        private boolean targeted;
        private boolean publicVisibility;
        private String description = "";
        private Integer maxTotal;
        /** Optional cap on how many of this a player may get over a whole game (lost ones still count). */
        private Integer maxPerGame;
        private ActionType requiredResearch;
        /** Space program only: the part that must be built first. */
        private ActionType requiresBuilt;
        /** Research only: how many levels the tech has (1 = a one-off unlock). */
        private int maxLevel = 1;
    }
}
