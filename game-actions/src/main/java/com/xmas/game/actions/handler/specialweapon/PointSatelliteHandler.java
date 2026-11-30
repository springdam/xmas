package com.xmas.game.actions.handler.specialweapon;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractTargetedActionHandler;
import com.xmas.game.actions.specialweapon.SatelliteGateway;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Points a free satellite slot at a rival. The satellite takes a while to change orbit; once
 * there, the rival is watched (full state, Mars programme seen from orbit) until released or the
 * satellite is lost.
 */
@Component
public class PointSatelliteHandler extends AbstractTargetedActionHandler {

    private final SatelliteGateway satellites;

    public PointSatelliteHandler(PlayerStateGateway state, SatelliteGateway satellites) {
        super(state);
        this.satellites = satellites;
    }

    @Override
    public ActionType type() {
        return ActionType.POINT_SATELLITE;
    }

    @Override
    protected Set<ActionType> exclusiveWith() {
        return Set.of(ActionType.POINT_SATELLITE);
    }

    @Override
    protected String alreadyUnderWayMessage() {
        return "A satellite is already on its way to that nation";
    }

    @Override
    public void validate(ActionContext ctx) {
        super.validate(ctx);
        if (state.getAssetCount(ctx.getActorPlayerId(), ActionType.BUILD_ESPIONAGE_SATELLITE) < 1) {
            throw new BadRequestException("You have no spy satellite in orbit");
        }
        if (satellites.watches(ctx.getActorPlayerId(), ctx.getTargetPlayerId())) {
            throw new BadRequestException("Your satellites already watch that nation");
        }
        if (satellites.freeSlots(ctx.getActorPlayerId()) < 1) {
            throw new BadRequestException("Every satellite slot is in use: stop watching a nation first, or build another satellite");
        }
    }

    @Override
    public void onComplete(ActionContext ctx) {
        satellites.watch(ctx.getActorPlayerId(), ctx.getTargetPlayerId());
    }
}
