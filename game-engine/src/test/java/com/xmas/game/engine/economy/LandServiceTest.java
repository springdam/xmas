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
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LandServiceTest {

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final PlayerEconomyRepository economyRepository = mock(PlayerEconomyRepository.class);
    private final NationProperties nations = new NationProperties();
    private final PlayerMilitaryRepository militaryRepository = mock(PlayerMilitaryRepository.class);
    private final LandService landService = new LandService(playerRepository, economyRepository, militaryRepository,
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

    @Test
    void nukeDefenceBatteriesTakeAPlotEachLikeBuildings() {
        when(economyRepository.findById(playerId)).thenReturn(Optional.of(
                PlayerEconomyEntity.builder().playerId(playerId).farms(5).banks(2).researchLabs(1).build()));
        when(militaryRepository.findById(playerId)).thenReturn(Optional.of(
                com.xmas.game.engine.entity.PlayerMilitaryEntity.builder().playerId(playerId)
                        .airDefenseBatteries(3).tanks(40).build()));

        assertThat(landService.inUse(playerId)).isEqualTo(11);   // 5 + 2 + 1 + 3; tanks need no land
    }
}
