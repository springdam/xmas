package com.xmas.game.actions.handler.diplomacy;

import com.xmas.game.actions.alliance.AllianceResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.ActionHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Founds an alliance with the actor as its leader. Always takes effect at once: the name is claimed the moment
 * the founder pays, so two nations can never found alliances of the same name.
 */
@Component
@RequiredArgsConstructor
public class CreateAllianceHandler implements ActionHandler {

    private final PlayerStateGateway state;
    private final AllianceResolver allianceResolver;

    @Override
    public ActionType type() {
        return ActionType.CREATE_ALLIANCE;
    }

    @Override
    public void validate(ActionContext ctx) {
        allianceResolver.assertCanCreate(ctx.getActorPlayerId(), ctx.getAllianceName());
        if (state.getCash(ctx.getActorPlayerId()) < ctx.getDefinition().getCostCash()) {
            throw new BadRequestException("Insufficient funds to found an alliance");
        }
    }

    @Override
    public void begin(ActionContext ctx) {
        state.charge(ctx.getActorPlayerId(), ctx.getDefinition().getCostCash());
    }

    @Override
    public void onComplete(ActionContext ctx) {
        allianceResolver.createAlliance(ctx.getActorPlayerId(),
                allianceResolver.assertCanCreate(ctx.getActorPlayerId(), ctx.getAllianceName()));
    }

    @Override
    public long durationMillis(ActionContext ctx) {
        return 0;
    }
}
