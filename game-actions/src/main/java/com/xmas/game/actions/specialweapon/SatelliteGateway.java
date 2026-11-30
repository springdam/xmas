package com.xmas.game.actions.specialweapon;

import java.util.UUID;

/**
 * Seam for spy satellites in orbit. Each satellite watches a fixed number of rival nations (its
 * slots); the player points them at the nations they choose. Anti-satellite (ASAT) missiles shoot
 * them down, and a nation losing satellites loses sight of the nations they watched.
 */
public interface SatelliteGateway {

    /** Whether the viewer's satellites watch the target. */
    boolean watches(UUID viewerPlayerId, UUID targetPlayerId);

    /** Slots not yet watching anyone nor on their way to someone. */
    int freeSlots(UUID playerId);

    /** A satellite has swung round to the target: it is watched from now on (if a slot is still left). */
    void watch(UUID playerId, UUID targetPlayerId);

    /** Stops watching the target, freeing the slot at once. */
    void release(UUID playerId, UUID targetPlayerId);

    /** The launch: world news, and the launcher's popularity cost. */
    void announceAsat(UUID actorPlayerId, UUID targetPlayerId);

    /** The missile arrives: it hits one satellite unless the target's ICBM/nuke defences stop it. */
    void resolveAsat(UUID actorPlayerId, UUID targetPlayerId);
}
