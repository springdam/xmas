package com.xmas.game.actions.handler.diplomacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.alliance.AllianceResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.state.InMemoryPlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AllianceHandlersTest {

    private final UUID actor = UUID.randomUUID();
    private final UUID alliance = UUID.randomUUID();
    private final InMemoryPlayerStateGateway state = new InMemoryPlayerStateGateway();
    private final AllianceResolver resolver = mock(AllianceResolver.class);

    private ActionContext ctx(ActionType type, long cost, String name, UUID allianceId) {
        return ActionContext.builder()
                .actorPlayerId(actor)
                .quantity(1)
                .definition(ActionDefinition.builder().actionType(type).costCash(cost).durationMillis(60_000).build())
                .allianceName(name)
                .allianceId(allianceId)
                .build();
    }

    @Test
    void create_chargesAndFoundsUnderTheTidiedName_atOnce() {
        CreateAllianceHandler handler = new CreateAllianceHandler(state, resolver);
        when(resolver.assertCanCreate(actor, "  North   Pole ")).thenReturn("North Pole");
        ActionContext ctx = ctx(ActionType.CREATE_ALLIANCE, 10_000, "  North   Pole ", null);
        long before = state.getCash(actor);

        handler.validate(ctx);
        handler.begin(ctx);
        handler.onComplete(ctx);

        assertThat(state.getCash(actor)).isEqualTo(before - 10_000);
        verify(resolver).createAlliance(actor, "North Pole");
        // Even if the balance sheet gives it a duration, the name must never wait in the action queue.
        assertThat(handler.durationMillis(ctx)).isZero();
    }

    @Test
    void create_refusesABadNameBeforeCheckingFunds() {
        CreateAllianceHandler handler = new CreateAllianceHandler(state, resolver);
        when(resolver.assertCanCreate(actor, "")).thenThrow(new BadRequestException("An alliance name must be 1 to 30 characters"));

        assertThatThrownBy(() -> handler.validate(ctx(ActionType.CREATE_ALLIANCE, Long.MAX_VALUE, "", null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("1 to 30");
    }

    @Test
    void create_needsTheMoney() {
        CreateAllianceHandler handler = new CreateAllianceHandler(state, resolver);
        when(resolver.assertCanCreate(actor, "Elves")).thenReturn("Elves");

        assertThatThrownBy(() -> handler.validate(ctx(ActionType.CREATE_ALLIANCE, Long.MAX_VALUE, "Elves", null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Insufficient funds");
    }

    @Test
    void join_needsAnAllianceAndFilesARequest() {
        JoinAllianceHandler handler = new JoinAllianceHandler(state, resolver);

        assertThatThrownBy(() -> handler.validate(ctx(ActionType.JOIN_ALLIANCE, 0, null, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Choose the alliance");
        verify(resolver, never()).assertCanRequestJoin(actor, null);

        ActionContext ctx = ctx(ActionType.JOIN_ALLIANCE, 0, null, alliance);
        handler.validate(ctx);
        handler.begin(ctx);
        handler.onComplete(ctx);
        verify(resolver).assertCanRequestJoin(actor, alliance);
        verify(resolver).requestJoin(actor, alliance);
        assertThat(handler.durationMillis(ctx)).isZero();
    }
}
