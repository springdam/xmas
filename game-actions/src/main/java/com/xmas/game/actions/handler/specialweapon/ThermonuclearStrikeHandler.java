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

    /** The target's early warning radars spot the launch sooner: each one adds to the time before impact. */
    @Override
    public long durationMillis(ActionContext ctx) {
        return ctx.getDefinition().getDurationMillis() + state.earlyWarningMillis(ctx.getTargetPlayerId(), true);
    }

    /** The warheads leave the stockpile at launch: they are in the air until they land. */
    @Override
    public void begin(ActionContext ctx) {
        super.begin(ctx);
        state.addAsset(ctx.getActorPlayerId(), ActionType.BUILD_FUSION_NUKE, -ctx.getQuantity());
        specialWeaponResolver.onLaunch(ctx.getActorPlayerId(), ctx.getTargetPlayerId());
    }

    @Override
    public void onComplete(ActionContext ctx) {
        specialWeaponResolver.launch(ctx.getActorPlayerId(), ctx.getTargetPlayerId(), ctx.getQuantity(), true);
    }
}
