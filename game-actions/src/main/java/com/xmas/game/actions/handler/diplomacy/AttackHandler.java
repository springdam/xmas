package com.xmas.game.actions.handler.diplomacy;

import com.xmas.game.actions.combat.CombatResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.actions.handler.AbstractTargetedActionHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class AttackHandler extends AbstractTargetedActionHandler {

    private final CombatResolver combatResolver;

    public AttackHandler(PlayerStateGateway state, CombatResolver combatResolver) {
        super(state);
        this.combatResolver = combatResolver;
    }

    @Override
    public ActionType type() {
        return ActionType.ATTACK;
    }

    @Override
    protected Set<ActionType> exclusiveWith() {
        return Set.of(ActionType.ATTACK);
    }

    /**
     * The quantity is the percentage of the army sent. Attacks still marching hold their share, so attacks on
     * several nations at once never add up to more than the whole army.
     */
    @Override
    public void validate(ActionContext ctx) {
        super.validate(ctx);
        int share = ctx.getQuantity();
        if (share < 1 || share > 100) {
            throw new BadRequestException("Send between 1% and 100% of your army");
        }
        int free = Math.max(0, 100 - state.armyShareOnAttacks(ctx.getActorPlayerId()));
        if (share > free) {
            throw new BadRequestException(free == 0
                    ? "Your whole army is already on the march"
                    : "Only " + free + "% of your army is free to attack");
        }
    }

    /** One price per attack, whatever share of the army goes. */
    @Override
    protected long totalCost(ActionContext ctx) {
        return ctx.getDefinition().getCostCash();
    }

    /** The defender's early warning radars spot the army sooner: each one adds to the time before it arrives. */
    @Override
    public long durationMillis(com.xmas.game.actions.domain.ActionContext ctx) {
        return ctx.getDefinition().getDurationMillis() + state.earlyWarningMillis(ctx.getTargetPlayerId(), false);
    }

    @Override
    public void begin(ActionContext ctx) {
        super.begin(ctx);
        // The attack takes time to land; the target sees it coming and can prepare.
        combatResolver.announceAttack(ctx.getActorPlayerId(), ctx.getTargetPlayerId());
    }

    @Override
    public void onComplete(ActionContext ctx) {
        combatResolver.resolveAttack(ctx.getActorPlayerId(), ctx.getTargetPlayerId(), ctx.getQuantity());
    }
}
