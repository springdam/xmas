package com.xmas.game.actions.handler;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.espionage.EspionageResolver;
import com.xmas.game.actions.handler.economy.BuildMonumentHandler;
import com.xmas.game.actions.handler.espionage.ToppleMonumentHandler;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MonumentHandlersTest {

    private final UUID actor = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();
    private final PlayerStateGateway state = mock(PlayerStateGateway.class);

    @Test
    void atMostFiveMonumentsAndTheyTakeNoLand() {
        BuildMonumentHandler handler = new BuildMonumentHandler(state);
        ActionContext ctx = ActionContext.builder().actorPlayerId(actor).quantity(1)
                .definition(ActionDefinition.builder().actionType(ActionType.BUILD_MONUMENT).costCash(40_000).maxTotal(5).build())
                .build();
        when(state.getCash(actor)).thenReturn(1_000_000L);
        when(state.getAssetCount(actor, ActionType.BUILD_MONUMENT)).thenReturn(4);
        when(state.getFreeLand(actor)).thenReturn(0);                     // no free land needed
        assertThatCode(() -> handler.validate(ctx)).doesNotThrowAnyException();

        when(state.getAssetCount(actor, ActionType.BUILD_MONUMENT)).thenReturn(5);
        assertThatThrownBy(() -> handler.validate(ctx))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("more than 5");
    }

    @Test
    void topplingNeedsSpiesAndAMonumentToTopple() {
        EspionageResolver resolver = mock(EspionageResolver.class);
        ToppleMonumentHandler handler = new ToppleMonumentHandler(state, resolver);
        ActionContext ctx = ActionContext.builder().actorPlayerId(actor).targetPlayerId(target).quantity(1)
                .definition(ActionDefinition.builder().actionType(ActionType.TOPPLE_MONUMENT).costCash(9_000).targeted(true).build())
                .build();
        when(state.getCash(actor)).thenReturn(1_000_000L);
        when(state.getAssetCount(actor, ActionType.HIRE_SPIES)).thenReturn(3);
        assertThatThrownBy(() -> handler.validate(ctx))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("no monuments");

        when(state.getAssetCount(target, ActionType.BUILD_MONUMENT)).thenReturn(1);
        assertThatCode(() -> handler.validate(ctx)).doesNotThrowAnyException();

        handler.onComplete(ctx);
        verify(resolver).toppleMonument(actor, target, new com.xmas.game.actions.espionage.SpyOrder(1, false));
    }
}
