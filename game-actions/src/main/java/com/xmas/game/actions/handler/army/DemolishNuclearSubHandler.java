package com.xmas.game.actions.handler.army;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractDemolishHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/**
 * Decommissions the nation's nuclear submarine: free and at once, no refund. It ends the sub's steep upkeep, and with
 * it the last stand should the nation fall.
 */
@Component
public class DemolishNuclearSubHandler extends AbstractDemolishHandler {

    public DemolishNuclearSubHandler(PlayerStateGateway state) {
        super(state);
    }

    @Override
    public ActionType type() {
        return ActionType.DEMOLISH_NUCLEAR_SUB;
    }

    @Override
    protected ActionType building() {
        return ActionType.BUILD_NUCLEAR_SUB;
    }
}
