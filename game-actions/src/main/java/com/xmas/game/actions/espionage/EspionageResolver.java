package com.xmas.game.actions.espionage;

import java.util.UUID;

/**
 * Seam for covert espionage operations. The engine implementation weighs the
 * actor's spies against the target's counter-intelligence, applies the effect
 * on success and records a covert (involved-only) news event.
 */
public interface EspionageResolver {

    void performHeist(UUID actorPlayerId, UUID targetPlayerId);

    void performSabotage(UUID actorPlayerId, UUID targetPlayerId);

    void performCyberAttack(UUID actorPlayerId, UUID targetPlayerId);

    void stealTechnology(UUID actorPlayerId, UUID targetPlayerId);

    void gatherIntelligence(UUID actorPlayerId, UUID targetPlayerId);

    /** Reports to the actor alone how far the target's Mars programme has come. */
    void infiltrateSpaceProgram(UUID actorPlayerId, UUID targetPlayerId);

    void assassinateLeader(UUID actorPlayerId, UUID targetPlayerId);

    void vandalizePalace(UUID actorPlayerId, UUID targetPlayerId);

    /** Pulls down one of the target's monuments, shaking its people. */
    void toppleMonument(UUID actorPlayerId, UUID targetPlayerId);

    /** Turns the target's people against its secret police, killing a share of them. */
    void stokeInsurgency(UUID actorPlayerId, UUID targetPlayerId);
}
