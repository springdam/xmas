package com.xmas.game.actions.modifier;

import com.xmas.game.actions.domain.ActionType;
import java.util.UUID;

/**
 * What changes an action's price and time for a while, e.g. a world event in force. The engine
 * implements it; 1.0 means unchanged.
 */
public interface ActionModifiers {

    ActionModifiers NONE = new ActionModifiers() {
        @Override
        public double priceFactor(UUID actorPlayerId, ActionType type) {
            return 1.0;
        }

        @Override
        public double timeFactor(UUID actorPlayerId, ActionType type) {
            return 1.0;
        }
    };

    /** Multiplier on what this action costs the actor right now. */
    double priceFactor(UUID actorPlayerId, ActionType type);

    /** Multiplier on how long this action takes the actor right now. */
    double timeFactor(UUID actorPlayerId, ActionType type);
}
