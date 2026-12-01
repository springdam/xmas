package com.xmas.game.actions.handler.espionage;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.espionage.EspionageResolver;
import com.xmas.game.actions.handler.AbstractCovertActionHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SpyOperationSlotTest {

    private final UUID actor = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();
    private final PlayerStateGateway state = mock(PlayerStateGateway.class);
    private final PerformHeistHandler handler = new PerformHeistHandler(state, mock(EspionageResolver.class));

    private final ActionContext ctx = ActionContext.builder()
            .actorPlayerId(actor)
            .targetPlayerId(target)
            .quantity(1)
            .definition(ActionDefinition.builder().actionType(ActionType.PERFORM_HEIST).costCash(8_000).targeted(true).build())
            .build();

    @Test
    void theSameOperationCannotRunTwiceAgainstOneNation() {
        when(state.getCash(actor)).thenReturn(1_000_000L);
        when(state.getAssetCount(actor, ActionType.HIRE_SPIES)).thenReturn(10);
        assertThatCode(() -> handler.validate(ctx)).doesNotThrowAnyException();

        when(state.hasPendingAgainst(actor, java.util.Set.of(ActionType.PERFORM_HEIST), target)).thenReturn(true);
        assertThatThrownBy(() -> handler.validate(ctx))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("already on a PERFORM_HEIST against that nation");
    }

    @Test
    void aFalseFlagDoublesThePrice() {
        ActionContext flagged = ActionContext.builder()
                .actorPlayerId(actor)
                .targetPlayerId(target)
                .quantity(1)
                .falseFlag(true)
                .definition(ActionDefinition.builder().actionType(ActionType.PERFORM_HEIST).costCash(8_000)
                        .targeted(true).falseFlagCostFactor(2.0).build())
                .build();
        when(state.getCash(actor)).thenReturn(15_999L);
        when(state.getAssetCount(actor, ActionType.HIRE_SPIES)).thenReturn(10);

        assertThatThrownBy(() -> handler.validate(flagged))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Insufficient funds");

        handler.begin(flagged);
        org.mockito.Mockito.verify(state).charge(actor, 16_000L);
    }

    @Test
    void onlyFreeSpiesCanBeSentAndThePriceIsPerOperation() {
        when(state.getCash(actor)).thenReturn(1_000_000L);
        when(state.getAssetCount(actor, ActionType.HIRE_SPIES)).thenReturn(10);
        when(state.spiesOnOperations(actor)).thenReturn(7);   // 7 are away on other operations
        ActionContext four = ActionContext.builder().actorPlayerId(actor).targetPlayerId(target).quantity(4)
                .definition(ActionDefinition.builder().actionType(ActionType.PERFORM_HEIST).costCash(8_000)
                        .targeted(true).build())
                .build();
        ActionContext three = ActionContext.builder().actorPlayerId(actor).targetPlayerId(target).quantity(3)
                .definition(four.getDefinition()).build();

        assertThatThrownBy(() -> handler.validate(four))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Only 3 of your spies are free");
        assertThatCode(() -> handler.validate(three)).doesNotThrowAnyException();
        handler.begin(three);
        org.mockito.Mockito.verify(state).charge(actor, 8_000L);   // not 3 x 8,000

        when(state.spiesOnOperations(actor)).thenReturn(10);
        assertThatThrownBy(() -> handler.validate(three)).hasMessageContaining("All your spies are busy");
    }
}
