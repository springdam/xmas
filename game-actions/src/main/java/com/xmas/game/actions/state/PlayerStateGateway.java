package com.xmas.game.actions.state;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Seam over player state. Phase 3 replaces the in-memory implementation with a
 * JPA-backed one operating on the per-player economy/military/etc. tables.
 */
public interface PlayerStateGateway {

    /** Throws if the player may not currently act (e.g. their government has been overthrown). */
    void assertCanAct(UUID playerId);

    /** Throws if the player is frozen (e.g. holding an election) and this is not a military action. */
    void assertNotFrozen(UUID playerId, boolean militaryAction);

    /** Throws unless the target is a standing nation in the actor's game (not the admin, not fallen). */
    void assertValidTarget(UUID actorId, UUID targetId);

    long getCash(UUID playerId);

    void charge(UUID playerId, long amount);

    void addAsset(UUID playerId, ActionType assetType, int quantity);

    int getAssetCount(UUID playerId, ActionType assetType);

    /** Land plots still free for economy buildings (counting those under construction as taken). */
    int getFreeLand(UUID playerId);

    /** The action of this category the player has under way, if any (research and space: one at a time). */
    Optional<ActionType> pendingIn(UUID playerId, ActionCategory category);

    /** The research project the player has under way, if any. */
    default Optional<ActionType> pendingResearch(UUID playerId) {
        return pendingIn(playerId, ActionCategory.RESEARCH);
    }

    /** Every research project the player has under way (one per research lab at most). */
    default List<ActionType> pendingResearchProjects(UUID playerId) {
        return pendingResearch(playerId).map(List::of).orElse(List.of());
    }

    /** Whether the player already has an action of one of these types under way against the target. */
    boolean hasPendingAgainst(UUID playerId, Collection<ActionType> types, UUID targetPlayerId);

    /**
     * Extra flight time the target's early warning radars add to a strike ({@code nuclear}) or an attack aimed at it,
     * at normal game speed.
     */
    default long earlyWarningMillis(UUID targetPlayerId, boolean nuclear) {
        return 0;
    }

    /** Percentage of the player's army already marching on attacks that have not landed. */
    default int armyShareOnAttacks(UUID playerId) {
        return 0;
    }

    /** Spies the player has sent on spy operations that are still under way. */
    default int spiesOnOperations(UUID playerId) {
        return 0;
    }

    /** How many of this the player has got this game, including any still under way (cancelled ones excluded). */
    default int takenThisGame(UUID playerId, ActionType type) {
        return 0;
    }

    /**
     * Warheads a fallen nation's nuclear submarine may still launch: while its last-stand window is open (and the
     * game runs), the cap less what it has fired. 0 for every nation still standing, and once the window shuts.
     */
    default int lastStandWarheadsLeft(UUID playerId) {
        return 0;
    }

    /** Counts warheads the submarine has just launched against its last-stand cap. */
    default void useLastStandWarheads(UUID playerId, int warheads) {
    }
}
