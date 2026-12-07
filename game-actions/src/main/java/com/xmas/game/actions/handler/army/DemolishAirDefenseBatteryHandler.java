package com.xmas.game.actions.handler.army;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractDemolishHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/** Tears down ICBM/nuke defence batteries: free and at once, no refund, and each frees its plot of land. */
@Component
public class DemolishAirDefenseBatteryHandler extends AbstractDemolishHandler {

    public DemolishAirDefenseBatteryHandler(PlayerStateGateway state) {
        super(state);
    }

    @Override
    public ActionType type() {
        return ActionType.DEMOLISH_AIR_DEFENSE_BATTERY;
    }

    @Override
    protected ActionType building() {
        return ActionType.BUILD_AIR_DEFENSE_BATTERY;
    }
}
