package com.xmas.game.actions.handler.army;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractBuildHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/**
 * A nuclear submarine: it never fights, and battles and nuke strikes can't find it. Its one use comes after its
 * nation falls, when it may still launch a few of the nation's warheads for a while (see the last stand).
 */
@Component
public class BuildNuclearSubHandler extends AbstractBuildHandler {

    public BuildNuclearSubHandler(PlayerStateGateway state) {
        super(state);
    }

    @Override
    public ActionType type() {
        return ActionType.BUILD_NUCLEAR_SUB;
    }
}
