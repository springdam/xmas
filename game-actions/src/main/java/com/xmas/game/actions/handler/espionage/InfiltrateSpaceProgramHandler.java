package com.xmas.game.actions.handler.espionage;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.espionage.EspionageResolver;
import com.xmas.game.actions.handler.AbstractCovertActionHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/** Sends spies into a rival's Mars programme to learn how far along it is. */
@Component
public class InfiltrateSpaceProgramHandler extends AbstractCovertActionHandler {

    private final EspionageResolver espionageResolver;

    public InfiltrateSpaceProgramHandler(PlayerStateGateway state, EspionageResolver espionageResolver) {
        super(state);
        this.espionageResolver = espionageResolver;
    }

    @Override
    public ActionType type() {
        return ActionType.INFILTRATE_SPACE_PROGRAM;
    }

    @Override
    public void onComplete(ActionContext ctx) {
        espionageResolver.infiltrateSpaceProgram(ctx.getActorPlayerId(), ctx.getTargetPlayerId(), ctx.isFalseFlag());
    }
}
