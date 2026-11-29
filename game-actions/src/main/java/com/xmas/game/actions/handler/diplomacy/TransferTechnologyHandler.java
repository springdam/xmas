package com.xmas.game.actions.handler.diplomacy;

import com.xmas.game.actions.diplomacy.DiplomacyResolver;
import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.AbstractTargetedActionHandler;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Shares one level of a tech with another nation. The giver keeps the tech; the target rises one level,
 * provided it is still behind the giver when the transfer lands. Its price and time are a share of what the
 * giver's level of the tech took to research, and the giver's research labs speed it up.
 */
@Component
public class TransferTechnologyHandler extends AbstractTargetedActionHandler {

    private final ResearchGateway research;
    private final ActionDefinitionCatalog catalog;
    private final DiplomacyResolver diplomacyResolver;

    public TransferTechnologyHandler(PlayerStateGateway state, ResearchGateway research,
                                     ActionDefinitionCatalog catalog, DiplomacyResolver diplomacyResolver) {
        super(state);
        this.research = research;
        this.catalog = catalog;
        this.diplomacyResolver = diplomacyResolver;
    }

    @Override
    public ActionType type() {
        return ActionType.TRANSFER_TECHNOLOGY;
    }

    /** One transfer to a nation at a time. */
    @Override
    protected Set<ActionType> exclusiveWith() {
        return Set.of(ActionType.TRANSFER_TECHNOLOGY);
    }

    @Override
    protected String alreadyUnderWayMessage() {
        return "Your scientists are still sharing a technology with that nation";
    }

    @Override
    public void validate(ActionContext ctx) {
        ActionType tech = ctx.getResearchType();
        if (tech == null || tech.getCategory() != ActionCategory.RESEARCH) {
            throw new BadRequestException(type() + " needs a technology to share");
        }
        int mine = research.level(ctx.getActorPlayerId(), tech);
        if (mine == 0) {
            throw new BadRequestException("You have not researched " + tech);
        }
        if (research.level(ctx.getTargetPlayerId(), tech) >= mine) {
            throw new BadRequestException("That nation already knows " + tech + " as well as you do");
        }
        ActionType prerequisite = catalog.getDefinition(tech).getRequiredResearch();
        if (prerequisite != null && !research.hasResearch(ctx.getTargetPlayerId(), prerequisite)) {
            throw new BadRequestException("That nation needs " + prerequisite + " before it can learn " + tech);
        }
        if (diplomacyResolver.atWar(ctx.getActorPlayerId(), ctx.getTargetPlayerId())) {
            throw new BadRequestException("You cannot share technology with a nation you are at war with");
        }
        super.validate(ctx);
    }

    @Override
    protected long totalCost(ActionContext ctx) {
        ActionDefinition tech = techDefinition(ctx);
        return Math.round(tech.costForLevel(giverLevel(ctx)) * costShare(ctx));
    }

    @Override
    public long durationMillis(ActionContext ctx) {
        ActionDefinition tech = techDefinition(ctx);
        double labs = research.researchTimeFactor(ctx.getActorPlayerId());
        long normal = Math.round(tech.durationForLevel(giverLevel(ctx)) * timeShare(ctx));
        return labs > 0 ? Math.round(normal * labs) : normal;
    }

    @Override
    public void onComplete(ActionContext ctx) {
        diplomacyResolver.transferTechnology(ctx.getActorPlayerId(), ctx.getTargetPlayerId(), ctx.getResearchType(),
                techDefinition(ctx).isPublicVisibility());
    }

    private ActionDefinition techDefinition(ActionContext ctx) {
        return catalog.getDefinition(ctx.getResearchType());
    }

    private int giverLevel(ActionContext ctx) {
        return Math.max(1, research.level(ctx.getActorPlayerId(), ctx.getResearchType()));
    }

    private static double costShare(ActionContext ctx) {
        Double share = ctx.getDefinition().getResearchCostShare();
        return share == null ? 1.0 : share;
    }

    private static double timeShare(ActionContext ctx) {
        Double share = ctx.getDefinition().getResearchTimeShare();
        return share == null ? 1.0 : share;
    }
}
