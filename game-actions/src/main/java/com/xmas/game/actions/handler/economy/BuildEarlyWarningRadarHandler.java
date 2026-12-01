package com.xmas.game.actions.handler.economy;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractBuildHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/**
 * An early warning radar: nukes launched at its nation land a minute later, attacks half a minute later,
 * giving the defender more time to react. Takes no land; at most two (max-total in application.yaml).
 * Fragile: battles, cyber attacks and nukes easily knock it out.
 */
@Component
public class BuildEarlyWarningRadarHandler extends AbstractBuildHandler {

    public BuildEarlyWarningRadarHandler(PlayerStateGateway state) {
        super(state);
    }

    @Override
    public ActionType type() {
        return ActionType.BUILD_EARLY_WARNING_RADAR;
    }
}
