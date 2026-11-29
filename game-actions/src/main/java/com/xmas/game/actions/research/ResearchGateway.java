package com.xmas.game.actions.research;

import com.xmas.game.actions.domain.ActionType;
import java.util.UUID;

/**
 * Seam for permanent research progress. The engine implementation persists
 * completed research and the modifier service reads it to adjust action effects.
 */
public interface ResearchGateway {

    /** The player's level in this tech; 0 if not researched. */
    int level(UUID playerId, ActionType research);

    default boolean hasResearch(UUID playerId, ActionType research) {
        return level(playerId, research) > 0;
    }

    /** Raises the player's level in this tech by one (from 0 to 1 the first time). */
    void advanceResearch(UUID playerId, ActionType research);

    /** Research projects the player may run at once: one per research lab. */
    default int researchSlots(UUID playerId) {
        return 1;
    }

    /** Research times are multiplied by this (each lab beyond the first makes research faster). */
    default double researchTimeFactor(UUID playerId) {
        return 1.0;
    }

    /** Whether another research lab may be built (labs standing and under construction are below the limit). */
    default boolean canBuildResearchLab(UUID playerId) {
        return false;
    }

    /** Price of the next research lab: each one costs more than the last. */
    default long nextResearchLabCost(UUID playerId) {
        return 0;
    }

    /** Build time of the next research lab, at normal game speed. */
    default long nextResearchLabBuildMillis(UUID playerId) {
        return 0;
    }

    default void addResearchLab(UUID playerId) {
        throw new UnsupportedOperationException("No research labs here");
    }
}
