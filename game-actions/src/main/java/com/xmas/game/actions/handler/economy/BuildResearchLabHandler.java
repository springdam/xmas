package com.xmas.game.actions.handler.economy;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.ActionHandler;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * A research lab: one more research project at a time and faster research. It takes a plot of land, and
 * each lab costs more than the last, up to a limit.
 */
@Component
@RequiredArgsConstructor
public class BuildResearchLabHandler implements ActionHandler {

    private final PlayerStateGateway state;
    private final ResearchGateway research;

    @Override
    public ActionType type() {
        return ActionType.BUILD_RESEARCH_LAB;
    }

    @Override
    public void validate(ActionContext ctx) {
        if (ctx.getQuantity() != 1) {
            throw new BadRequestException("Research labs are built one at a time");
        }
        if (!research.canBuildResearchLab(ctx.getActorPlayerId())) {
            throw new BadRequestException("You have as many research labs as a nation can run");
        }
        if (state.getFreeLand(ctx.getActorPlayerId()) < 1) {
            throw new BadRequestException("No free land: every plot already holds a building");
        }
        long cost = research.nextResearchLabCost(ctx.getActorPlayerId());
        if (state.getCash(ctx.getActorPlayerId()) < cost) {
            throw new BadRequestException("Insufficient funds: the next research lab costs $%d".formatted(cost));
        }
    }

    @Override
    public void begin(ActionContext ctx) {
        state.charge(ctx.getActorPlayerId(), research.nextResearchLabCost(ctx.getActorPlayerId()));
    }

    @Override
    public long durationMillis(ActionContext ctx) {
        return research.nextResearchLabBuildMillis(ctx.getActorPlayerId());
    }

    @Override
    public void onComplete(ActionContext ctx) {
        research.addResearchLab(ctx.getActorPlayerId());
    }
}
