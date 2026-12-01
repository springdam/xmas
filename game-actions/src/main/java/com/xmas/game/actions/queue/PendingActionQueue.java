package com.xmas.game.actions.queue;

import com.xmas.game.actions.domain.ActionType;
import java.time.Instant;
import java.util.UUID;

/**
 * Seam for scheduling timed actions. The engine module persists these and the
 * game tick resolves them (calling the handler's onComplete) when completesAt elapses.
 * It also keeps the log of instant actions, so the game master sees every move a nation made.
 */
public interface PendingActionQueue {

    /**
     * {@code researchType} is the tech a transfer shares (null for every other action); {@code falseFlag} marks
     * a spy operation flying a false flag.
     */
    void enqueue(ActionType type, UUID actorPlayerId, UUID targetPlayerId, int quantity, ActionType researchType,
                 boolean falseFlag, Instant completesAt);

    /**
     * How long an action configured to take {@code normalMillis} really takes in the actor's game:
     * durations follow the game's tick speed, like everything else in the game.
     */
    default long scaledDuration(UUID actorPlayerId, long normalMillis) {
        return normalMillis;
    }

    /** Logs an action that took effect at once (it is never resolved by the tick). */
    void recordCompleted(ActionType type, UUID actorPlayerId, UUID targetPlayerId, int quantity,
                         ActionType researchType, boolean falseFlag, Instant at);
}
