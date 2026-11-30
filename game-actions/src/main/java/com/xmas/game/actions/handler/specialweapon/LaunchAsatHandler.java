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
 * Fires an anti-satellite missile at a rival's satellites. The launch is public, costs the
 * launcher popularity, and the missile arrives after a delay; then it hits one satellite unless
 * the target's ICBM/nuke defence batteries stop it.
 */
@Component
public class LaunchAsatHandler extends AbstractTargetedActionHandler {

    private final SatelliteGateway satellites;

    public LaunchAsatHandler(PlayerStateGateway state, SatelliteGateway satellites) {
        super(state);
        this.satellites = satellites;
    }

    @Override
    public ActionType type() {
        return ActionType.LAUNCH_ASAT;
    }

    @Override
    protected Set<ActionType> exclusiveWith() {
        return Set.of(ActionType.LAUNCH_ASAT);
    }

    @Override
    protected String alreadyUnderWayMessage() {
        return "Your anti-satellite missile against that nation is still in flight";
    }

    @Override
    public void validate(ActionContext ctx) {
        super.validate(ctx);
        if (state.getAssetCount(ctx.getTargetPlayerId(), ActionType.BUILD_ESPIONAGE_SATELLITE) < 1) {
            throw new BadRequestException("That nation has no satellites in orbit");
        }
    }

    @Override
    public void begin(ActionContext ctx) {
        super.begin(ctx);
        satellites.announceAsat(ctx.getActorPlayerId(), ctx.getTargetPlayerId());
    }

    @Override
    public void onComplete(ActionContext ctx) {
        satellites.resolveAsat(ctx.getActorPlayerId(), ctx.getTargetPlayerId());
    }
}
