package com.xmas.game.actions.handler.research;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.actions.state.PlayerStateGateway;
import org.springframework.stereotype.Component;

/** Unlocks fusion warheads; needs the fission program first (see required-research). */
@Component
public class ResearchThermonuclearProgramHandler extends AbstractResearchHandler {

    public ResearchThermonuclearProgramHandler(PlayerStateGateway state, ResearchGateway research) {
        super(state, research);
    }

    @Override
    public ActionType type() {
        return ActionType.RESEARCH_THERMONUCLEAR_PROGRAM;
    }
}
