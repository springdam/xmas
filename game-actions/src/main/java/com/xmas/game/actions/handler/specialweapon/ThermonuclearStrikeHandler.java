package com.xmas.game.actions.handler.specialweapon;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractTargetedActionHandler;
import com.xmas.game.actions.specialweapon.SpecialWeaponResolver;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import org.springframework.stereotype.Component;

/** Launches fusion warheads: same delivery and interception as fission, far bigger blast. */
@Component
public class ThermonuclearStrikeHandler extends AbstractTargetedActionHandler {

    private final SpecialWeaponResolver specialWeaponResolver;

    public ThermonuclearStrikeHandler(PlayerStateGateway state, SpecialWeaponResolver specialWeaponResolver) {
        super(state);
        this.specialWeaponResolver = specialWeaponResolver;
    }

    @Override
    public ActionType type() {
        return ActionType.THERMONUCLEAR_STRIKE;
    }

    @Override
    public void validate(ActionContext ctx) {
        super.validate(ctx);
        int nukes = state.getAssetCount(ctx.getActorPlayerId(), ActionType.BUILD_FUSION_NUKE);
        if (nukes < ctx.getQuantity()) {
            throw new BadRequestException("Not enough fusion warheads to launch");
        }
    }

    @Override
    public void onComplete(ActionContext ctx) {
        specialWeaponResolver.launch(ctx.getActorPlayerId(), ctx.getTargetPlayerId(), ctx.getQuantity(), true);
    }
}
