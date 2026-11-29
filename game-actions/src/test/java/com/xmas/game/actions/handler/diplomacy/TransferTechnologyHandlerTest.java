package com.xmas.game.actions.handler.diplomacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.config.ActionProperties;
import com.xmas.game.actions.diplomacy.DiplomacyResolver;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TransferTechnologyHandlerTest {

    private final UUID giver = UUID.randomUUID();
    private final UUID receiver = UUID.randomUUID();
    private final PlayerStateGateway state = mock(PlayerStateGateway.class);
    private final ResearchGateway research = mock(ResearchGateway.class);
    private final DiplomacyResolver diplomacy = mock(DiplomacyResolver.class);
    private ActionDefinitionCatalog catalog;
    private TransferTechnologyHandler handler;

    @BeforeEach
    void setUp() {
        ActionProperties properties = new ActionProperties();   // levels cost x1, x2, x3; take x1, x1.5, x2
        properties.getDefinitions().put(ActionType.RESEARCH_CRYPTOGRAPHY, definition(100_000, 300_000, 3, false));
        properties.getDefinitions().put(ActionType.RESEARCH_NUCLEAR_PROGRAM, definition(200_000, 720_000, 1, true));
        ActionProperties.Definition thermo = definition(400_000, 900_000, 1, true);
        thermo.setRequiredResearch(ActionType.RESEARCH_NUCLEAR_PROGRAM);
        properties.getDefinitions().put(ActionType.RESEARCH_THERMONUCLEAR_PROGRAM, thermo);
        ActionProperties.Definition transfer = definition(0, 0, 1, false);
        transfer.setTargeted(true);
        properties.getDefinitions().put(ActionType.TRANSFER_TECHNOLOGY, transfer);
        catalog = new ActionDefinitionCatalog(properties);
        catalog.reload();
        handler = new TransferTechnologyHandler(state, research, catalog, diplomacy);

        when(state.getCash(giver)).thenReturn(1_000_000L);
        when(research.researchTimeFactor(giver)).thenReturn(1.0);
    }

    private static ActionProperties.Definition definition(long cost, long millis, int maxLevel, boolean isPublic) {
        ActionProperties.Definition d = new ActionProperties.Definition();
        d.setCostCash(cost);
        d.setDurationMillis(millis);
        d.setMaxLevel(maxLevel);
        d.setPublicVisibility(isPublic);
        return d;
    }

    private ActionContext ctx(ActionType tech) {
        return ActionContext.builder()
                .actorPlayerId(giver)
                .targetPlayerId(receiver)
                .quantity(1)
                .definition(catalog.getDefinition(ActionType.TRANSFER_TECHNOLOGY))
                .researchType(tech)
                .build();
    }

    @Test
    void costsAndTakesAShareOfTheGiversLevel() {
        when(research.level(giver, ActionType.RESEARCH_CRYPTOGRAPHY)).thenReturn(2);
        when(research.researchTimeFactor(giver)).thenReturn(0.85);   // the giver's labs speed it up

        handler.validate(ctx(ActionType.RESEARCH_CRYPTOGRAPHY));
        handler.begin(ctx(ActionType.RESEARCH_CRYPTOGRAPHY));

        verify(state).charge(giver, 80_000L);   // 40% of level 2's $200k
        // 50% of level 2's 450s, times 0.85
        assertThat(handler.durationMillis(ctx(ActionType.RESEARCH_CRYPTOGRAPHY))).isEqualTo(191_250L);
    }

    @Test
    void needsATech() {
        assertThatThrownBy(() -> handler.validate(ctx(null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("needs a technology");
        assertThatThrownBy(() -> handler.validate(ctx(ActionType.BUILD_FARM)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("needs a technology");
    }

    @Test
    void cannotShareWhatYouDoNotHave() {
        assertThatThrownBy(() -> handler.validate(ctx(ActionType.RESEARCH_CRYPTOGRAPHY)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("have not researched");
    }

    @Test
    void theTargetMustBeBehind() {
        when(research.level(giver, ActionType.RESEARCH_CRYPTOGRAPHY)).thenReturn(2);
        when(research.level(receiver, ActionType.RESEARCH_CRYPTOGRAPHY)).thenReturn(2);

        assertThatThrownBy(() -> handler.validate(ctx(ActionType.RESEARCH_CRYPTOGRAPHY)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("as well as you do");
    }

    @Test
    void theTargetNeedsThePrerequisite() {
        when(research.level(giver, ActionType.RESEARCH_THERMONUCLEAR_PROGRAM)).thenReturn(1);

        assertThatThrownBy(() -> handler.validate(ctx(ActionType.RESEARCH_THERMONUCLEAR_PROGRAM)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("needs RESEARCH_NUCLEAR_PROGRAM");

        when(research.hasResearch(receiver, ActionType.RESEARCH_NUCLEAR_PROGRAM)).thenReturn(true);
        assertThatCode(() -> handler.validate(ctx(ActionType.RESEARCH_THERMONUCLEAR_PROGRAM)))
                .doesNotThrowAnyException();
    }

    @Test
    void notWithAnEnemy() {
        when(research.level(giver, ActionType.RESEARCH_CRYPTOGRAPHY)).thenReturn(1);
        when(diplomacy.atWar(giver, receiver)).thenReturn(true);

        assertThatThrownBy(() -> handler.validate(ctx(ActionType.RESEARCH_CRYPTOGRAPHY)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("at war");
    }

    @Test
    void oneTransferToANationAtATime() {
        when(research.level(giver, ActionType.RESEARCH_CRYPTOGRAPHY)).thenReturn(1);
        when(state.hasPendingAgainst(eq(giver), any(), eq(receiver))).thenReturn(true);

        assertThatThrownBy(() -> handler.validate(ctx(ActionType.RESEARCH_CRYPTOGRAPHY)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("still sharing");
    }

    @Test
    void notEnoughCash() {
        when(research.level(giver, ActionType.RESEARCH_CRYPTOGRAPHY)).thenReturn(3);
        when(state.getCash(giver)).thenReturn(119_999L);   // 40% of level 3's $300k is $120k

        assertThatThrownBy(() -> handler.validate(ctx(ActionType.RESEARCH_CRYPTOGRAPHY)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Insufficient funds");
    }

    @Test
    void nuclearTechsMakePublicNews() {
        handler.onComplete(ctx(ActionType.RESEARCH_NUCLEAR_PROGRAM));
        verify(diplomacy).transferTechnology(giver, receiver, ActionType.RESEARCH_NUCLEAR_PROGRAM, true);

        handler.onComplete(ctx(ActionType.RESEARCH_CRYPTOGRAPHY));
        verify(diplomacy).transferTechnology(giver, receiver, ActionType.RESEARCH_CRYPTOGRAPHY, false);
    }
}
