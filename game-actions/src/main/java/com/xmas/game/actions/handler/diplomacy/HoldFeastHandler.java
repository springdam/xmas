package com.xmas.game.actions.handler.diplomacy;

import com.xmas.game.actions.diplomacy.DiplomacyResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.ActionHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** A public feast: money for popularity. It costs a minimum plus a share of the treasury, so it stings rich and poor alike. */
@Component
@RequiredArgsConstructor
public class HoldFeastHandler implements ActionHandler {

    private final PlayerStateGateway state;
    private final DiplomacyResolver diplomacyResolver;

    @Override
    public ActionType type() {
        return ActionType.HOLD_FEAST;
    }

    @Override
    public void validate(ActionContext ctx) {
        long cost = diplomacyResolver.feastCost(ctx.getActorPlayerId(), ctx.getDefinition().getCostCash());
        if (state.getCash(ctx.getActorPlayerId()) < cost) {
            throw new BadRequestException("Insufficient funds: a feast costs $%d now".formatted(cost));
        }
        diplomacyResolver.assertCanHoldFeast(ctx.getActorPlayerId());
    }

    @Override
    public void begin(ActionContext ctx) {
        state.charge(ctx.getActorPlayerId(), diplomacyResolver.feastCost(ctx.getActorPlayerId(), ctx.getDefinition().getCostCash()));
    }

    @Override
    public void onComplete(ActionContext ctx) {
        diplomacyResolver.holdFeast(ctx.getActorPlayerId());
    }
}
