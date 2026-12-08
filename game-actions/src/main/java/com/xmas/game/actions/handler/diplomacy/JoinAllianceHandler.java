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
 * Asks to join an alliance. The request is filed at once and then waits for the alliance's leader to approve or
 * reject it; the actor only changes alliance on approval.
 */
@Component
@RequiredArgsConstructor
public class JoinAllianceHandler implements ActionHandler {

    private final PlayerStateGateway state;
    private final AllianceResolver allianceResolver;

    @Override
    public ActionType type() {
        return ActionType.JOIN_ALLIANCE;
    }

    @Override
    public void validate(ActionContext ctx) {
        if (ctx.getAllianceId() == null) {
            throw new BadRequestException("Choose the alliance you want to join");
        }
        allianceResolver.assertCanRequestJoin(ctx.getActorPlayerId(), ctx.getAllianceId());
        if (state.getCash(ctx.getActorPlayerId()) < ctx.getDefinition().getCostCash()) {
            throw new BadRequestException("Insufficient funds to ask to join an alliance");
        }
    }

    @Override
    public void begin(ActionContext ctx) {
        state.charge(ctx.getActorPlayerId(), ctx.getDefinition().getCostCash());
    }

    @Override
    public void onComplete(ActionContext ctx) {
        allianceResolver.requestJoin(ctx.getActorPlayerId(), ctx.getAllianceId());
    }

    @Override
    public long durationMillis(ActionContext ctx) {
        return 0;
    }
}
