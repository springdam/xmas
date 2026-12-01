package com.xmas.game.actions.handler.protection;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HireDoublegangerHandlerTest {

    private final UUID player = UUID.randomUUID();
    private final PlayerStateGateway state = mock(PlayerStateGateway.class);
    private final HireDoublegangerHandler handler = new HireDoublegangerHandler(state);

    @BeforeEach
    void setUp() {
        when(state.getCash(player)).thenReturn(1_000_000L);
    }

    private ActionContext hire(int quantity) {
        return ActionContext.builder()
                .actorPlayerId(player)
                .quantity(quantity)
                .definition(ActionDefinition.builder()
                        .actionType(ActionType.HIRE_DOUBLEGANGER).category(ActionCategory.PERSONAL_PROTECTION)
                        .costCash(15_000).maxTotal(2).maxPerGame(4)
                        .build())
                .build();
    }

    @Test
    void doublesLostToAssassinsStillCountTowardsTheGamesFour() {
        when(state.getAssetCount(player, ActionType.HIRE_DOUBLEGANGER)).thenReturn(0);   // both earlier ones died
        when(state.takenThisGame(player, ActionType.HIRE_DOUBLEGANGER)).thenReturn(4);

        assertThatThrownBy(() -> handler.validate(hire(1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("used all 4");
    }

    @Test
    void cannotHirePastWhatIsLeftThisGame() {
        when(state.takenThisGame(player, ActionType.HIRE_DOUBLEGANGER)).thenReturn(3);

        assertThatThrownBy(() -> handler.validate(hire(2)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Only 1 more");
        assertThatCode(() -> handler.validate(hire(1))).doesNotThrowAnyException();
    }

    @Test
    void theTwoAtATimeCapStillApplies() {
        when(state.getAssetCount(player, ActionType.HIRE_DOUBLEGANGER)).thenReturn(2);
        when(state.takenThisGame(player, ActionType.HIRE_DOUBLEGANGER)).thenReturn(2);

        assertThatThrownBy(() -> handler.validate(hire(1)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("more than 2");
    }
}
