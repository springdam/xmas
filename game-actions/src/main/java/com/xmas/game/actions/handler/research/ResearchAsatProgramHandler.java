package com.xmas.game.actions.handler.research;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/** Unlocks anti-satellite missiles. Needs the Satellite Network (see application.yaml). */
@Component
public class ResearchAsatProgramHandler extends AbstractResearchHandler {

    public ResearchAsatProgramHandler(PlayerStateGateway state, ResearchGateway research) {
        super(state, research);
    }

    @Override
    public ActionType type() {
        return ActionType.RESEARCH_ASAT_PROGRAM;
    }
}
