package com.xmas.game.actions.handler.diplomacy;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.combat.CombatResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AttackHandlerTest {

    private final UUID actor = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();
    private final PlayerStateGateway state = mock(PlayerStateGateway.class);
    private final CombatResolver combat = mock(CombatResolver.class);
    private final AttackHandler handler = new AttackHandler(state, combat);

    private final ActionContext ctx = ActionContext.builder()
            .actorPlayerId(actor)
            .targetPlayerId(target)
            .quantity(1)
            .definition(ActionDefinition.builder().actionType(ActionType.ATTACK).costCash(15_000).targeted(true).build())
            .build();

    @Test
    void onlyOneAttackPerTargetAtATime() {
        when(state.getCash(actor)).thenReturn(1_000_000L);
        assertThatCode(() -> handler.validate(ctx)).doesNotThrowAnyException();

        when(state.hasPendingAgainst(actor, Set.of(ActionType.ATTACK), target)).thenReturn(true);
        assertThatThrownBy(() -> handler.validate(ctx))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("still under way");
    }

    @Test
    void eachEarlyWarningRadarOfTheDefenderAddsHalfAMinute() {
        ActionContext timed = ActionContext.builder()
                .actorPlayerId(actor)
                .targetPlayerId(target)
                .quantity(1)
                .definition(ActionDefinition.builder().actionType(ActionType.ATTACK).durationMillis(60_000)
                        .targeted(true).build())
                .build();
        when(state.earlyWarningMillis(target, false)).thenReturn(60_000L);   // two radars

        org.assertj.core.api.Assertions.assertThat(handler.durationMillis(timed)).isEqualTo(120_000L);
    }

    @Test
    void launchingAnnouncesTheAttack() {
        handler.begin(ctx);

        verify(state).charge(actor, 15_000);
        verify(combat).announceAttack(actor, target);
    }

    @Test
    void anAttackSendsAShareOfTheArmyThatIsNotAlreadyMarching() {
        when(state.getCash(actor)).thenReturn(1_000_000L);
        when(state.armyShareOnAttacks(actor)).thenReturn(60);   // 60% marching on another nation
        ActionContext half = ActionContext.builder().actorPlayerId(actor).targetPlayerId(target).quantity(50)
                .definition(ActionDefinition.builder().actionType(ActionType.ATTACK).costCash(15_000).targeted(true).build())
                .build();
        ActionContext forty = ActionContext.builder().actorPlayerId(actor).targetPlayerId(target).quantity(40)
                .definition(half.getDefinition()).build();

        assertThatThrownBy(() -> handler.validate(half))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Only 40% of your army is free");
        assertThatCode(() -> handler.validate(forty)).doesNotThrowAnyException();

        handler.begin(forty);
        verify(state).charge(actor, 15_000);   // one price, not 40 x 15,000
        handler.onComplete(forty);
        verify(combat).resolveAttack(actor, target, 40);

        when(state.armyShareOnAttacks(actor)).thenReturn(100);
        assertThatThrownBy(() -> handler.validate(forty)).hasMessageContaining("whole army is already on the march");
    }
}
