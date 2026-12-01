package com.xmas.game.actions.handler.diplomacy;

import com.xmas.game.actions.combat.CombatResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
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
