package com.xmas.game.actions.handler.diplomacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.diplomacy.DiplomacyResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.state.InMemoryPlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SetDefconHandlerTest {

    private final UUID actor = UUID.randomUUID();
    private final InMemoryPlayerStateGateway state = new InMemoryPlayerStateGateway();
    private final DiplomacyResolver resolver = mock(DiplomacyResolver.class);
    private final SetDefconHandler handler = new SetDefconHandler(state, resolver);

    private ActionContext ctx(int level) {
        return ActionContext.builder()
                .actorPlayerId(actor)
                .quantity(level)
                .definition(ActionDefinition.builder().actionType(ActionType.SET_DEFCON).costCash(1_000)
                        .durationMillis(60_000).build())
                .build();
    }

    @Test
    void setsTheLevelAtOnceForASmallFee() {
        when(resolver.defcon(actor)).thenReturn(5);
        long before = state.getCash(actor);

        handler.validate(ctx(2));
        handler.begin(ctx(2));
        handler.onComplete(ctx(2));

        assertThat(state.getCash(actor)).isEqualTo(before - 1_000);
        verify(resolver).setDefcon(actor, 2);
        assertThat(handler.durationMillis(ctx(2))).isZero();
    }

    @Test
    void refusesLevelsOutsideOneToFiveAndTheLevelYouAreAlreadyAt() {
        when(resolver.defcon(actor)).thenReturn(3);

        assertThatThrownBy(() -> handler.validate(ctx(0))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> handler.validate(ctx(6))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> handler.validate(ctx(3)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("You are already at DEFCON 3");
    }
}
