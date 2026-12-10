package com.xmas.game.actions.diplomacy;

import com.xmas.game.actions.domain.ActionType;
import java.util.UUID;

/**
 * Seam for diplomatic actions. The engine implementation updates the relation
 * between the two players, applies popularity effects, transfers funds and
 * records news.
 */
public interface DiplomacyResolver {

    /** Whether the two players are currently at war with each other. */
    boolean atWar(UUID playerA, UUID playerB);

    void declareWar(UUID actorPlayerId, UUID targetPlayerId);

    void declarePeace(UUID actorPlayerId, UUID targetPlayerId);

    void sendMoney(UUID actorPlayerId, UUID targetPlayerId, long amount);

    /**
     * Raises the target one level in {@code tech}, if it is still behind the actor and below the top level;
     * otherwise the transfer is wasted. Nuclear and other public techs make public news.
     */
    void transferTechnology(UUID actorPlayerId, UUID targetPlayerId, ActionType tech, boolean publicNews);

    /** Throws unless the actor may hold a parade now (cooldown over, and it would still raise popularity). */
    void assertCanHoldParade(UUID actorPlayerId);

    void holdParade(UUID actorPlayerId);

    void praiseLeader(UUID actorPlayerId, UUID targetPlayerId);

    /** The nation's DEFCON level, 5 (peacetime) to 1 (war is imminent). */
    default int defcon(UUID playerId) {
        return 5;
    }

    /** Sets the nation's DEFCON level and tells the world. Purely a posture: it changes nothing else. */
    default void setDefcon(UUID actorPlayerId, int level) {
    }

    /** Throws unless the actor may send this much money now (at most the cap, and the cooldown over). */
    default void assertCanSendMoney(UUID actorPlayerId, long amount) {
    }

    /** Throws unless the actor may praise a leader now (cooldown over). */
    default void assertCanPraise(UUID actorPlayerId) {
    }

    void holdElection(UUID actorPlayerId);

    /** What a public feast costs this player now: the minimum plus a share of their treasury. */
    long feastCost(UUID actorPlayerId, long minimumCost);

    /** Throws unless the actor may hold a feast now (cooldown over). */
    void assertCanHoldFeast(UUID actorPlayerId);

    void holdFeast(UUID actorPlayerId);
}
