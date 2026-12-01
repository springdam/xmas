package com.xmas.game.actions.handler;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.espionage.SpyOrder;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Base for spy operations. The action's quantity is the number of spies sent: they are busy until the operation
 * ends, so a nation can run several operations at once with its free spies, but never the same operation against
 * the same nation twice. The price is per operation, however many spies go. With no agents the odds are zero, so
 * operations are refused up front rather than charged for a certain failure.
 */
public abstract class AbstractCovertActionHandler extends AbstractTargetedActionHandler {

    protected AbstractCovertActionHandler(PlayerStateGateway state) {
        super(state);
    }

    /** Spy operations: the whole spy force goes on each, so only one runs against a nation at a time. */
    public static final Set<ActionType> SPY_OPERATIONS = EnumSet.of(
            ActionType.PERFORM_CYBER_ATTACK, ActionType.PERFORM_SABOTAGE, ActionType.PERFORM_HEIST,
            ActionType.STEAL_TECHNOLOGY, ActionType.GATHER_INTELLIGENCE, ActionType.ASSASSINATE_LEADER,
            ActionType.VANDALIZE_PALACE, ActionType.STOKE_INSURGENCY, ActionType.TOPPLE_MONUMENT, ActionType.INFILTRATE_SPACE_PROGRAM);

    /** The same operation cannot run twice against one nation; different ones can. */
    @Override
    protected Set<ActionType> exclusiveWith() {
        return Set.of(type());
    }

    /** One price per operation; a false flag costs extra (falseFlagCostFactor, 2 by default). */
    @Override
    protected long totalCost(ActionContext ctx) {
        Double factor = ctx.getDefinition().getFalseFlagCostFactor();
        long base = ctx.getDefinition().getCostCash();   // per operation, however many spies go
        return ctx.isFalseFlag() && factor != null ? Math.round(base * factor) : base;
    }

    @Override
    protected String alreadyUnderWayMessage() {
        return "Your spies are already on a " + type() + " against that nation";
    }

    @Override
    public void validate(ActionContext ctx) {
        super.validate(ctx);
        if (!hasAgents(ctx.getActorPlayerId())) {
            throw new BadRequestException(type() + " needs " + agentsRequired());
        }
        if (ctx.getQuantity() < 1) {
            throw new BadRequestException("Send at least one spy");
        }
        int free = freeSpies(ctx.getActorPlayerId());
        if (ctx.getQuantity() > free) {
            throw new BadRequestException(free == 0
                    ? "All your spies are busy on other operations"
                    : "Only " + free + " of your spies are free");
        }
    }

    /** Spies not already sent on an operation that is still under way. */
    protected int freeSpies(UUID actorId) {
        return Math.max(0, state.getAssetCount(actorId, ActionType.HIRE_SPIES) - state.spiesOnOperations(actorId));
    }

    /** The order the resolver acts on: the spies sent and the cover. */
    protected SpyOrder order(ActionContext ctx) {
        return new SpyOrder(ctx.getQuantity(), ctx.isFalseFlag());
    }

    /** Whether the actor has anyone to send. Spies, unless a subclass accepts other agents. */
    protected boolean hasAgents(UUID actorId) {
        return state.getAssetCount(actorId, ActionType.HIRE_SPIES) > 0;
    }

    protected String agentsRequired() {
        return "at least one spy";
    }
}
