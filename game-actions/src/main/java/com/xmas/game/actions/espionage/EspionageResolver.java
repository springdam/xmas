package com.xmas.game.actions.espionage;

import java.util.UUID;

/**
 * Seam for covert espionage operations. The engine implementation weighs the
 * actor's spies against the target's counter-intelligence, applies the effect
 * on success and records a covert (involved-only) news event. With a false flag, caught spies point the
 * target at a handful of random nations instead of the true sender.
 */
public interface EspionageResolver {

    void performHeist(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    void performSabotage(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    void performCyberAttack(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    void stealTechnology(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    void gatherIntelligence(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    /** Reports to the actor alone how far the target's Mars programme has come. */
    void infiltrateSpaceProgram(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    void assassinateLeader(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    void vandalizePalace(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    /** Pulls down one of the target's monuments, shaking its people. */
    void toppleMonument(UUID actorPlayerId, UUID targetPlayerId, boolean falseFlag);

    /** Turns the target's people against its secret police, killing a share of them. */
    void stokeInsurgency(UUID actorPlayerId, UUID targetPlayerId);
}
