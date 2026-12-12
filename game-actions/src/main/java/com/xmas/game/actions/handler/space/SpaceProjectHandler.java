package com.xmas.game.actions.handler.space;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.ActionHandler;
import com.xmas.game.actions.space.SpaceGateway;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import lombok.RequiredArgsConstructor;

/**
 * Builds one part of the Mars spaceship. Each part is built once, may need another part first
 * (requires-built), and only one part is under construction at a time (in parallel with research).
 * Industry speeds it up: every factory and robot factory the nation has cuts 1% off the build time, up to
 * {@link #MAX_FACTORY_CUT}.
 */
@RequiredArgsConstructor
public class SpaceProjectHandler implements ActionHandler {

    private final ActionType part;
    private final PlayerStateGateway state;
    private final SpaceGateway space;

    /** Each factory (or robot factory) cuts this share off a part's build time... */
    static final double CUT_PER_FACTORY = 0.01;
    /** ...but never more than this in all, so a sprawling industry still has to wait for its ship. */
    static final double MAX_FACTORY_CUT = 0.5;

    @Override
    public ActionType type() {
        return part;
    }

    @Override
    public void validate(ActionContext ctx) {
        if (space.hasPart(ctx.getActorPlayerId(), part)) {
            throw new BadRequestException(part + " is already built");
        }
        ActionType before = ctx.getDefinition().getRequiresBuilt();
        if (before != null && !space.hasPart(ctx.getActorPlayerId(), before)) {
            throw new BadRequestException(part + " needs " + before + " first");
        }
        state.pendingIn(ctx.getActorPlayerId(), ActionCategory.SPACE).ifPresent(busy -> {
            throw new BadRequestException("Your engineers are still building " + busy);
        });
        if (state.getCash(ctx.getActorPlayerId()) < ctx.getDefinition().getCostCash()) {
            throw new BadRequestException("Insufficient funds for " + part);
        }
    }

    @Override
    public long durationMillis(ActionContext ctx) {
        int factories = state.getAssetCount(ctx.getActorPlayerId(), ActionType.BUILD_FACTORY)
                + state.getAssetCount(ctx.getActorPlayerId(), ActionType.BUILD_ROBOT_FACTORY);
        double cut = Math.min(MAX_FACTORY_CUT, Math.max(0, factories) * CUT_PER_FACTORY);
        return Math.round(ctx.getDefinition().getDurationMillis() * (1 - cut));
    }

    @Override
    public void begin(ActionContext ctx) {
        state.charge(ctx.getActorPlayerId(), ctx.getDefinition().getCostCash());
    }

    @Override
    public void onComplete(ActionContext ctx) {
        if (!space.hasPart(ctx.getActorPlayerId(), part)) {
            space.addPart(ctx.getActorPlayerId(), part);
        }
    }
}
