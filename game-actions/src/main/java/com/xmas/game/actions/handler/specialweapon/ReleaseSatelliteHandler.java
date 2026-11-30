package com.xmas.game.actions.handler.specialweapon;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractTargetedActionHandler;
import com.xmas.game.actions.specialweapon.SatelliteGateway;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import org.springframework.stereotype.Component;

/** Stops watching a rival, freeing that satellite slot at once. */
@Component
public class ReleaseSatelliteHandler extends AbstractTargetedActionHandler {

    private final SatelliteGateway satellites;

    public ReleaseSatelliteHandler(PlayerStateGateway state, SatelliteGateway satellites) {
        super(state);
        this.satellites = satellites;
    }

    @Override
    public ActionType type() {
        return ActionType.RELEASE_SATELLITE;
    }

    @Override
    public void validate(ActionContext ctx) {
        super.validate(ctx);
        if (!satellites.watches(ctx.getActorPlayerId(), ctx.getTargetPlayerId())) {
            throw new BadRequestException("Your satellites are not watching that nation");
        }
    }

    @Override
    public void onComplete(ActionContext ctx) {
        satellites.release(ctx.getActorPlayerId(), ctx.getTargetPlayerId());
    }
}
