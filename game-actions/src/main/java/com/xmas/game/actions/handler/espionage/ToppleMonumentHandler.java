package com.xmas.game.actions.handler.espionage;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.espionage.EspionageResolver;
import com.xmas.game.actions.handler.AbstractCovertActionHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import org.springframework.stereotype.Component;

/** Sends spies to pull down one of a rival's monuments: one fewer, and the people are shaken. */
@Component
public class ToppleMonumentHandler extends AbstractCovertActionHandler {

    private final EspionageResolver espionageResolver;

    public ToppleMonumentHandler(PlayerStateGateway state, EspionageResolver espionageResolver) {
        super(state);
        this.espionageResolver = espionageResolver;
    }

    @Override
    public ActionType type() {
        return ActionType.TOPPLE_MONUMENT;
    }

    @Override
    public void validate(ActionContext ctx) {
        super.validate(ctx);
        if (state.getAssetCount(ctx.getTargetPlayerId(), ActionType.BUILD_MONUMENT) < 1) {
            throw new BadRequestException("That nation has no monuments");
        }
    }

    @Override
    public void onComplete(ActionContext ctx) {
        espionageResolver.toppleMonument(ctx.getActorPlayerId(), ctx.getTargetPlayerId(), ctx.isFalseFlag());
    }
}
