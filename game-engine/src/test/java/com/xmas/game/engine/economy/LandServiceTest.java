package com.xmas.game.engine.economy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.config.NationProperties;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LandServiceTest {

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final PlayerEconomyRepository economyRepository = mock(PlayerEconomyRepository.class);
    private final NationProperties nations = new NationProperties();
    private final LandService landService = new LandService(playerRepository, economyRepository,
            mock(PendingActionRepository.class), nations);
    private final UUID playerId = UUID.randomUUID();

    @Test
    void reclaimedPlotsAddToTheStartingLandAlongsideBattleGainsAndLosses() {
        nations.getStart().setLand(40);
        when(playerRepository.findById(playerId)).thenReturn(Optional.of(
                PlayerEntity.builder().id(playerId).nation(Nation.DENMARK).build()));
        when(economyRepository.findById(playerId)).thenReturn(Optional.of(
                PlayerEconomyEntity.builder().playerId(playerId).landReclaimed(3).landChange(-1).build()));

        assertThat(landService.capacity(playerId)).isEqualTo(42);
    }
}
