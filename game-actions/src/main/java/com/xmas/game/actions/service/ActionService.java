package com.xmas.game.actions.service;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionResult;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.ActionHandler;
import com.xmas.game.actions.modifier.ActionModifiers;
import com.xmas.game.actions.queue.PendingActionQueue;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.actions.un.UnRestrictionGateway;
import com.xmas.game.common.error.BadRequestException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ActionService {

    private final ActionDefinitionCatalog catalog;
    private final ActionHandlerRegistry registry;
    private final PendingActionQueue pendingActionQueue;
    private final PlayerStateGateway playerStateGateway;
    private final ResearchGateway researchGateway;
    private final UnRestrictionGateway unRestrictionGateway;
    private final ActionModifiers modifiers;

    public List<ActionDefinition> listDefinitions() {
        return catalog.all();
    }

    public ActionResult submit(ActionType type, UUID actorPlayerId, UUID targetPlayerId, int quantity) {
        return submit(type, actorPlayerId, targetPlayerId, quantity, null, false);
    }

    /** {@code researchType}: the tech a TRANSFER_TECHNOLOGY shares; must be null for every other action. */
    public ActionResult submit(ActionType type, UUID actorPlayerId, UUID targetPlayerId, int quantity,
                               ActionType researchType, boolean falseFlag) {
        return submit(type, actorPlayerId, targetPlayerId, quantity, researchType, falseFlag, null, null);
    }

    /**
     * {@code allianceName}: the name a CREATE_ALLIANCE gives the new alliance; {@code allianceId}: the alliance a
     * JOIN_ALLIANCE asks to join. Each must be null for every other action.
     */
    public ActionResult submit(ActionType type, UUID actorPlayerId, UUID targetPlayerId, int quantity,
                               ActionType researchType, boolean falseFlag, String allianceName, UUID allianceId) {
        if (researchType != null && type != ActionType.TRANSFER_TECHNOLOGY) {
            throw new BadRequestException("Only " + ActionType.TRANSFER_TECHNOLOGY + " takes a research type");
        }
        if (allianceName != null && type != ActionType.CREATE_ALLIANCE) {
            throw new BadRequestException("Only " + ActionType.CREATE_ALLIANCE + " takes an alliance name");
        }
        if (allianceId != null && type != ActionType.JOIN_ALLIANCE) {
            throw new BadRequestException("Only " + ActionType.JOIN_ALLIANCE + " takes an alliance");
        }
        if (falseFlag && !type.supportsFalseFlag()) {
            throw new BadRequestException(type + " cannot fly a false flag");
        }
        // A fallen nation can't act, except that its nuclear submarine may still launch a few warheads for a while.
        int lastStandLeft = type.isNuclearStrike() ? playerStateGateway.lastStandWarheadsLeft(actorPlayerId) : 0;
        boolean lastStand = lastStandLeft > 0;
        if (lastStand) {
            if (quantity > lastStandLeft) {
                throw new BadRequestException("Your submarine can launch only " + lastStandLeft + " more warhead"
                        + (lastStandLeft == 1 ? "" : "s"));
            }
        } else {
            playerStateGateway.assertCanAct(actorPlayerId);
        }
        ActionDefinition definition = priced(catalog.getDefinition(type), modifiers.priceFactor(actorPlayerId, type));
        if (!lastStand) {
            playerStateGateway.assertNotFrozen(actorPlayerId, isMilitary(type, definition));
        }
        requireResearch(definition, actorPlayerId);
        unRestrictionGateway.assertAllowed(actorPlayerId, type, targetPlayerId);
        validateTargeting(definition, actorPlayerId, targetPlayerId);

        ActionContext ctx = ActionContext.builder()
                .actorPlayerId(actorPlayerId)
                .targetPlayerId(targetPlayerId)
                .quantity(quantity)
                .definition(definition)
                .researchType(researchType)
                .falseFlag(falseFlag)
                .allianceName(allianceName)
                .allianceId(allianceId)
                .build();

        ActionHandler handler = registry.get(type);
        handler.validate(ctx);
        handler.begin(ctx);
        if (lastStand) {
            playerStateGateway.useLastStandWarheads(actorPlayerId, quantity);
        }

        long durationMillis = pendingActionQueue.scaledDuration(actorPlayerId,
                Math.round(handler.durationMillis(ctx) * modifiers.timeFactor(actorPlayerId, type)));
        if (durationMillis <= 0) {
            handler.onComplete(ctx);
            pendingActionQueue.recordCompleted(type, actorPlayerId, targetPlayerId, quantity, researchType, falseFlag, Instant.now());
            log.debug("Action {} by {} completed immediately", type, actorPlayerId);
            return ActionResult.builder()
                    .actionType(type)
                    .completedImmediately(true)
                    .completesAt(Instant.now())
                    .message("Completed")
                    .build();
        }

        Instant completesAt = Instant.now().plusMillis(durationMillis);
        pendingActionQueue.enqueue(type, actorPlayerId, targetPlayerId, quantity, researchType, falseFlag, completesAt);
        log.debug("Action {} by {} scheduled until {}", type, actorPlayerId, completesAt);
        return ActionResult.builder()
                .actionType(type)
                .completedImmediately(false)
                .completesAt(completesAt)
                .message("Scheduled")
                .build();
    }

    /** The definition at today's prices (a world event can make a category dearer or cheaper for a while). */
    private static ActionDefinition priced(ActionDefinition definition, double factor) {
        if (factor == 1.0) {
            return definition;
        }
        return definition.toBuilder()
                .costCash(Math.round(definition.getCostCash() * factor))
                .levelCosts(definition.getLevelCosts() == null ? null
                        : definition.getLevelCosts().stream().map(c -> Math.round(c * factor)).toList())
                .build();
    }

    private void requireResearch(ActionDefinition definition, UUID actorPlayerId) {
        ActionType required = definition.getRequiredResearch();
        if (required != null && !researchGateway.hasResearch(actorPlayerId, required)) {
            throw new BadRequestException(definition.getActionType() + " requires researching " + required + " first");
        }
    }

    private boolean isMilitary(ActionType type, ActionDefinition definition) {
        return definition.getCategory() == ActionCategory.ARMY
                || type == ActionType.ATTACK
                || type.isNuclearStrike();
    }

    private void validateTargeting(ActionDefinition definition, UUID actorPlayerId, UUID targetPlayerId) {
        if (definition.isTargeted() && targetPlayerId == null) {
            throw new BadRequestException("Action " + definition.getActionType() + " requires a target player");
        }
        if (!definition.isTargeted() && targetPlayerId != null) {
            throw new BadRequestException("Action " + definition.getActionType() + " cannot target a player");
        }
        if (targetPlayerId != null) {
            playerStateGateway.assertValidTarget(actorPlayerId, targetPlayerId);
        }
    }
}
