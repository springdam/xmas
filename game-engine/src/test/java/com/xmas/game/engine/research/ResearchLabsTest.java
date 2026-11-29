package com.xmas.game.engine.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.engine.config.ResearchProperties;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerResearchRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ResearchLabsTest {

    private final UUID player = UUID.randomUUID();
    private final PlayerEconomyEntity economy = PlayerEconomyEntity.builder().playerId(player).researchLabs(1).build();
    private final PlayerEconomyRepository economies = mock(PlayerEconomyRepository.class);
    private final PendingActionRepository pending = mock(PendingActionRepository.class);
    private final JpaResearchGateway gateway = new JpaResearchGateway(mock(PlayerResearchRepository.class),
            mock(PalaceService.class), economies, pending, new ResearchProperties());

    private void underConstruction(long labs) {
        when(pending.sumPendingQuantity(eq(player), eq(PendingActionStatus.PENDING), anyCollection())).thenReturn(labs);
    }

    @Test
    void eachLabCostsDoubleTheLastUpToFiveAndTheLastCosts600k() {
        when(economies.findById(player)).thenReturn(Optional.of(economy));
        underConstruction(0);
        long[] prices = new long[4];
        for (int i = 0; i < 4; i++) {
            assertThat(gateway.canBuildResearchLab(player)).isTrue();
            prices[i] = gateway.nextResearchLabCost(player);
            gateway.addResearchLab(player);
        }
        assertThat(prices).containsExactly(75_000, 150_000, 300_000, 600_000);
        assertThat(economy.getResearchLabs()).isEqualTo(5);
        assertThat(gateway.canBuildResearchLab(player)).isFalse();
    }

    @Test
    void labsUnderConstructionCountTowardsPriceAndLimit() {
        economy.setResearchLabs(4);
        when(economies.findById(player)).thenReturn(Optional.of(economy));
        underConstruction(1);
        assertThat(gateway.canBuildResearchLab(player)).isFalse();
    }

    @Test
    void slotsFollowLabsAndFiveLabsCutResearchTimeBy30Percent() {
        when(economies.findById(player)).thenReturn(Optional.of(economy));
        assertThat(gateway.researchSlots(player)).isEqualTo(1);
        assertThat(gateway.researchTimeFactor(player)).isEqualTo(1.0);
        economy.setResearchLabs(5);
        assertThat(gateway.researchSlots(player)).isEqualTo(5);
        assertThat(gateway.researchTimeFactor(player)).isCloseTo(0.70, org.assertj.core.data.Offset.offset(1e-9));
    }
}
