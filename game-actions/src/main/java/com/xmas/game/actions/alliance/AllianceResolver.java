package com.xmas.game.actions.alliance;

import java.util.UUID;

/**
 * Seam for alliances. The engine implementation keeps the alliances, their members and the requests to join that
 * wait for a leader's answer, and records the news.
 */
public interface AllianceResolver {

    /**
     * Throws unless the actor may found an alliance with this name now; returns the name as it will be stored
     * (trimmed, inner whitespace collapsed).
     */
    String assertCanCreate(UUID actorPlayerId, String requestedName);

    /** Founds the alliance with the actor as its leader, leaving any alliance the actor is in first. */
    void createAlliance(UUID actorPlayerId, String name);

    /** Throws unless the actor may ask to join this alliance now. */
    void assertCanRequestJoin(UUID actorPlayerId, UUID allianceId);

    /**
     * Files the actor's request to join, replacing any request it already has waiting. The actor stays in its
     * current alliance until the leader approves.
     */
    void requestJoin(UUID actorPlayerId, UUID allianceId);
}
