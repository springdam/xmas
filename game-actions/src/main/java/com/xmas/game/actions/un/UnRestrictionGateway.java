package com.xmas.game.actions.un;

import com.xmas.game.actions.domain.ActionType;
import java.util.UUID;

/**
 * Seam for UN resolutions that forbid actions (a ceasefire, an embargo, peacekeepers). The engine implementation
 * looks up what is in force in the actor's game.
 */
public interface UnRestrictionGateway {

    /** Throws if a resolution in force forbids the actor this action (against this target, if any). */
    void assertAllowed(UUID actorPlayerId, ActionType type, UUID targetPlayerId);
}
