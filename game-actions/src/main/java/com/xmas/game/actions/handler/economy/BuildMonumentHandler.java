package com.xmas.game.actions.handler.economy;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractBuildHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/**
 * A monument for the masses: it raises the popularity the people settle at (their rest point) and
 * pulls popularity back up towards it. Takes no land; at most five (max-total in application.yaml).
 */
@Component
public class BuildMonumentHandler extends AbstractBuildHandler {

    public BuildMonumentHandler(PlayerStateGateway state) {
        super(state);
    }

    @Override
    public ActionType type() {
        return ActionType.BUILD_MONUMENT;
    }
}
