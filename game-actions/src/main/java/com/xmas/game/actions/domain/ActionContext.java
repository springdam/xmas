package com.xmas.game.actions.domain;

import java.util.UUID;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ActionContext {

    private final UUID actorPlayerId;
    private final UUID targetPlayerId;
    private final int quantity;
    private final ActionDefinition definition;
    /** Transfer technology only: the tech being shared; null for every other action. */
    private final ActionType researchType;
    /** Spy operations only: a false flag hides the sender if the spies are caught. */
    private final boolean falseFlag;
}
