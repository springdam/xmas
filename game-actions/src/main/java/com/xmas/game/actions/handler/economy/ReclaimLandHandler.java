package com.xmas.game.actions.handler.economy;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractBuildHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/** Reclaims a plot of land from the sea: one more building slot for good. */
@Component
public class ReclaimLandHandler extends AbstractBuildHandler {

    public ReclaimLandHandler(PlayerStateGateway state) {
        super(state);
    }

    @Override
    public ActionType type() {
        return ActionType.RECLAIM_LAND;
    }
}
