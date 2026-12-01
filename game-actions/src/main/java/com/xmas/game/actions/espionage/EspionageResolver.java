package com.xmas.game.actions.espionage;

import java.util.UUID;

/**
 * Seam for covert espionage operations. The engine implementation weighs the
 * actor's spies against the target's counter-intelligence, applies the effect
 * on success and records a covert (involved-only) news event. Only the spies the order sends take part, and only
 * they can be caught. With a false flag, caught spies point the target at a handful of random nations instead of
 * the true sender.
 */
public interface EspionageResolver {

    void performHeist(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    void performSabotage(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    void performCyberAttack(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    void stealTechnology(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    void gatherIntelligence(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    /** Reports to the actor alone how far the target's Mars programme has come. */
    void infiltrateSpaceProgram(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    void assassinateLeader(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    void vandalizePalace(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    /** Pulls down one of the target's monuments, shaking its people. */
    void toppleMonument(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);

    /** Turns the target's people against its secret police, killing a share of them. */
    void stokeInsurgency(UUID actorPlayerId, UUID targetPlayerId, SpyOrder order);
}
