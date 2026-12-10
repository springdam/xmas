package com.xmas.game.actions.handler.diplomacy;

import com.xmas.game.actions.diplomacy.DiplomacyResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.ActionHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Sets the nation's DEFCON level ({@code quantity}: 5, peacetime, down to 1, war is imminent) and announces it to the
 * world. It is posture only: it changes nothing in the game. Cheap, instant and without a cooldown.
 */
@Component
@RequiredArgsConstructor
public class SetDefconHandler implements ActionHandler {

    public static final int LOWEST = 1;
    public static final int PEACETIME = 5;

    private final PlayerStateGateway state;
    private final DiplomacyResolver diplomacyResolver;

    @Override
    public ActionType type() {
        return ActionType.SET_DEFCON;
    }

    @Override
    public void validate(ActionContext ctx) {
        int level = ctx.getQuantity();
        if (level < LOWEST || level > PEACETIME) {
            throw new BadRequestException("DEFCON runs from 5 (peacetime) to 1 (war is imminent)");
        }
        if (level == diplomacyResolver.defcon(ctx.getActorPlayerId())) {
            throw new BadRequestException("You are already at DEFCON %d".formatted(level));
        }
        if (state.getCash(ctx.getActorPlayerId()) < ctx.getDefinition().getCostCash()) {
            throw new BadRequestException("Insufficient funds to change your DEFCON level");
        }
    }

    /** Always at once, whatever the balance sheet says: a posture is struck, not built. */
    @Override
    public long durationMillis(ActionContext ctx) {
        return 0;
    }

    @Override
    public void begin(ActionContext ctx) {
        state.charge(ctx.getActorPlayerId(), ctx.getDefinition().getCostCash());
    }

    @Override
    public void onComplete(ActionContext ctx) {
        diplomacyResolver.setDefcon(ctx.getActorPlayerId(), ctx.getQuantity());
    }
}
