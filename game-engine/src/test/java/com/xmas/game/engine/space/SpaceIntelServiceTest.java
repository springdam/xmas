package com.xmas.game.engine.space;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.domain.SpaceSighting;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PendingActionEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerResearchEntity;
import com.xmas.game.engine.entity.PlayerSpacePartEntity;
import com.xmas.game.engine.entity.PlayerSpecialWeaponsEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerResearchRepository;
import com.xmas.game.engine.repository.PlayerSpacePartRepository;
import com.xmas.game.engine.repository.PlayerSpecialWeaponsRepository;
import com.xmas.game.engine.repository.SatelliteWatchRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SpaceIntelServiceTest {

    private final UUID gameId = UUID.randomUUID();
    private final UUID targetId = UUID.randomUUID();
    private final UUID viewerId = UUID.randomUUID();

    private final PlayerSpacePartRepository partRepository = mock(PlayerSpacePartRepository.class);
    private final PendingActionRepository pendingRepository = mock(PendingActionRepository.class);
    private final GameRepository gameRepository = mock(GameRepository.class);
    private final PlayerResearchRepository researchRepository = mock(PlayerResearchRepository.class);
    private final PlayerSpecialWeaponsRepository weaponsRepository = mock(PlayerSpecialWeaponsRepository.class);
    private final SatelliteWatchRepository watchRepository = mock(SatelliteWatchRepository.class);
    private final SpaceIntelService service = new SpaceIntelService(
            partRepository, pendingRepository, gameRepository, researchRepository, weaponsRepository, watchRepository);

    private final PlayerEntity target = PlayerEntity.builder()
            .id(targetId).gameId(gameId).nation(Nation.DENMARK).popularity(50).build();

    /** The target has built the first {@code n} parts and is (optionally) building another. */
    private void built(int n, PendingActionEntity underWay) {
        when(partRepository.findByPlayerId(targetId)).thenReturn(SpaceIntelService.PARTS.subList(0, n).stream()
                .map(p -> PlayerSpacePartEntity.builder().id(UUID.randomUUID()).playerId(targetId).part(p).build())
                .toList());
        when(pendingRepository.findFirstByActorPlayerIdAndActionTypeInAndStatus(any(), any(), any()))
                .thenReturn(Optional.ofNullable(underWay));
        when(gameRepository.findById(gameId)).thenReturn(Optional.of(GameEntity.builder().id(gameId).build()));
    }

    private PendingActionEntity building(ActionType part, long secondsLeft) {
        return PendingActionEntity.builder().id(UUID.randomUUID()).actorPlayerId(targetId).actionType(part)
                .quantity(1).status(PendingActionStatus.PENDING).startedAt(Instant.now())
                .completesAt(Instant.now().plusSeconds(secondsLeft)).build();
    }

    @Test
    void satellitesSeeOnlyARoughStageOfTheShip() {
        assertThat(SpaceSighting.of(0, 10)).isEqualTo(SpaceSighting.NONE);
        assertThat(SpaceSighting.of(1, 10)).isEqualTo(SpaceSighting.LAUNCH_TOWER);
        assertThat(SpaceSighting.of(2, 10)).isEqualTo(SpaceSighting.EARLY);
        assertThat(SpaceSighting.of(4, 10)).isEqualTo(SpaceSighting.EARLY);
        assertThat(SpaceSighting.of(5, 10)).isEqualTo(SpaceSighting.HALFWAY);
        assertThat(SpaceSighting.of(7, 10)).isEqualTo(SpaceSighting.HALFWAY);
        assertThat(SpaceSighting.of(8, 10)).isEqualTo(SpaceSighting.NEARLY_DONE);
        assertThat(SpaceSighting.of(9, 10)).isEqualTo(SpaceSighting.NEARLY_DONE);
        assertThat(SpaceSighting.of(10, 10)).isEqualTo(SpaceSighting.READY);
    }

    @Test
    void theShipHasTenParts() {
        assertThat(SpaceIntelService.PARTS).hasSize(10).doesNotContain(ActionType.SPACE_LAUNCH);
    }

    @Test
    void sightingCountsTheBuiltParts() {
        built(6, null);
        assertThat(service.sighting(targetId)).isEqualTo(SpaceSighting.HALFWAY);
    }

    @Test
    void aPerfectReportGivesTheExactCountAndTheCurrentWork() {
        built(6, building(ActionType.SPACE_THIRD_STAGE, 7 * 60));

        String report = service.report(target, 1.0, 0.5, () -> 0.5);

        assertThat(report).isEqualTo("SPACE INTEL on DENMARK (100% confidence) — Mars programme: 6 of 10 parts built. "
                + "Currently building: third stage (about 7 min left).");
    }

    @Test
    void aMurkyReportGivesARangeAndMayMissTheCurrentWork() {
        built(6, building(ActionType.SPACE_THIRD_STAGE, 7 * 60));

        // clarity 0.5: half-width 10 x 0.5 x 0.5 = 2.5 -> 3, so 3-9; the roll 0.8 >= 0.5 misses the current work
        String report = service.report(target, 0.5, 0.5, () -> 0.8);

        assertThat(report).isEqualTo("SPACE INTEL on DENMARK (50% confidence) — Mars programme: 3-9 of 10 parts built. "
                + "Current work: not uncovered.");
    }

    @Test
    void theRangeNeverClaimsAFinishedShip() {
        built(9, null);
        assertThat(service.report(target, 0.0, 0.5, () -> 0.9)).contains("4-9 of 10 parts built");
    }

    @Test
    void anIdleProgrammeShowsNothingUnderConstruction() {
        built(3, null);
        assertThat(service.report(target, 1.0, 0.5, () -> 0.0)).endsWith("Current work: nothing under construction.");
    }

    @Test
    void aFinishedShipIsAlwaysSpotted() {
        built(10, null);
        assertThat(service.report(target, 0.1, 0.5, () -> 0.99)).endsWith(
                "Mars programme: 10 of 10 parts built. SHIP COMPLETE: it can launch for Mars at any moment!");
    }

    @Test
    void noProgrammeAtAll() {
        built(0, null);
        assertThat(service.report(target, 0.7, 0.5, () -> 0.0)).isEqualTo(
                "SPACE INTEL on DENMARK (70% confidence) — No sign of a Mars programme.");
    }

    @Test
    void aTowerUnderConstructionIsAProgramme() {
        built(0, building(ActionType.SPACE_LAUNCH_TOWER, 20));
        assertThat(service.report(target, 1.0, 0.5, () -> 0.0)).endsWith(
                "0 of 10 parts built. Currently building: launch tower (under a minute left).");
    }

    @Test
    void satelliteIntelNeedsTheResearchASatelliteAndASlotOnThatRival() {
        UUID otherRival = UUID.randomUUID();
        when(watchRepository.existsByPlayerIdAndTargetPlayerId(viewerId, targetId)).thenReturn(true);
        when(researchRepository.findByPlayerIdAndResearchType(viewerId, ActionType.RESEARCH_SATELLITE_NETWORK))
                .thenReturn(Optional.empty());
        when(weaponsRepository.findById(viewerId)).thenReturn(Optional.of(
                PlayerSpecialWeaponsEntity.builder().playerId(viewerId).espionageSatellites(1).build()));
        assertThat(service.hasSatelliteIntel(viewerId, targetId)).isFalse();

        when(researchRepository.findByPlayerIdAndResearchType(viewerId, ActionType.RESEARCH_SATELLITE_NETWORK))
                .thenReturn(Optional.of(PlayerResearchEntity.builder().id(UUID.randomUUID()).playerId(viewerId)
                        .researchType(ActionType.RESEARCH_SATELLITE_NETWORK).level(1).build()));
        assertThat(service.hasSatelliteIntel(viewerId, targetId)).isTrue();
        assertThat(service.hasSatelliteIntel(viewerId, otherRival)).isFalse();   // not watched

        when(weaponsRepository.findById(viewerId)).thenReturn(Optional.of(
                PlayerSpecialWeaponsEntity.builder().playerId(viewerId).espionageSatellites(0).build()));
        assertThat(service.hasSatelliteIntel(viewerId, targetId)).isFalse();
    }
}
