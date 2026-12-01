package com.xmas.game.engine.specialweapon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.config.SpecialWeaponProperties;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.entity.PlayerSpecialWeaponsEntity;
import com.xmas.game.engine.entity.SatelliteWatchEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerSpecialWeaponsRepository;
import com.xmas.game.engine.repository.SatelliteWatchRepository;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JpaSatelliteGatewayTest {

    private final UUID gameId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID targetId = UUID.randomUUID();

    private final SatelliteWatchRepository watches = mock(SatelliteWatchRepository.class);
    private final PlayerSpecialWeaponsRepository weapons = mock(PlayerSpecialWeaponsRepository.class);
    private final PlayerMilitaryRepository military = mock(PlayerMilitaryRepository.class);
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final PendingActionRepository pending = mock(PendingActionRepository.class);
    private final NewsService news = mock(NewsService.class);

    private final PlayerEntity actor = PlayerEntity.builder().id(actorId).gameId(gameId).nation(Nation.RUSSIA).popularity(50).build();
    private final PlayerEntity target = PlayerEntity.builder().id(targetId).gameId(gameId).nation(Nation.DENMARK).popularity(50).build();
    private final PlayerSpecialWeaponsEntity targetArsenal = PlayerSpecialWeaponsEntity.builder()
            .playerId(targetId).espionageSatellites(2).build();

    private JpaSatelliteGateway gateway(double roll) {
        when(players.findById(actorId)).thenReturn(Optional.of(actor));
        when(players.findById(targetId)).thenReturn(Optional.of(target));
        when(weapons.findById(targetId)).thenReturn(Optional.of(targetArsenal));
        GameRepository games = mock(GameRepository.class);
        when(games.findById(gameId)).thenReturn(Optional.empty());
        return new JpaSatelliteGateway(watches, weapons, military, players, games, pending, news, () -> roll,
                new SpecialWeaponProperties());
    }

    private void defences(int batteries) {
        when(military.findById(targetId)).thenReturn(Optional.of(
                PlayerMilitaryEntity.builder().playerId(targetId).airDefenseBatteries(batteries).build()));
    }

    @Test
    void ninetyPercentToHitLessTenPerDefenceBatteryDownToForty() {
        JpaSatelliteGateway gateway = gateway(0.0);
        assertThat(gateway.hitChance(0)).isCloseTo(0.9, within(1e-9));
        assertThat(gateway.hitChance(3)).isCloseTo(0.9 * 0.729, within(1e-9));      // gets past each battery 90% of the time
        assertThat(gateway.hitChance(5)).isCloseTo(0.9 * 0.59049, within(1e-9));
        assertThat(gateway.hitChance(9)).isCloseTo(0.9 * Math.pow(0.9, 9), within(1e-9));   // no cap any more
    }

    @Test
    void launchingCostsTwoPopularityAndTheWorldSeesIt() {
        gateway(0.0).announceAsat(actorId, targetId);

        assertThat(actor.getPopularity()).isEqualTo(48);
        verify(news).record(eq(gameId), any(), eq(NewsVisibility.PUBLIC), eq(actorId), eq(targetId),
                argThat(h -> h.startsWith("RUSSIA launched an anti-satellite missile at DENMARK's satellites")), any());
    }

    @Test
    void aHitDestroysOneSatelliteAndTheNewestWatchesBeyondTheRemainingSlots() {
        defences(0);
        UUID[] rivals = {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
        List<SatelliteWatchEntity> watching = new ArrayList<>();
        for (int i = 0; i < rivals.length; i++) {
            watching.add(SatelliteWatchEntity.builder().id(UUID.randomUUID()).playerId(targetId)
                    .targetPlayerId(rivals[i]).startedAt(Instant.ofEpochSecond(i)).build());
            when(players.findById(rivals[i])).thenReturn(Optional.of(PlayerEntity.builder().id(rivals[i])
                    .gameId(gameId).nation(Nation.values()[i + 2]).popularity(50).build()));
        }
        when(watches.findByPlayerIdOrderByStartedAt(targetId)).thenReturn(watching);

        gateway(0.85).resolveAsat(actorId, targetId);   // 0.85 < 0.9: a hit

        assertThat(targetArsenal.getEspionageSatellites()).isEqualTo(1);
        verify(watches).delete(watching.get(3));        // one satellite left = two slots: the two newest go
        verify(watches).delete(watching.get(2));
        verify(watches, never()).delete(watching.get(1));
        verify(news).record(eq(gameId), any(), eq(NewsVisibility.ACTOR_ONLY), eq(targetId), eq(rivals[3]),
                argThat(h -> h.startsWith("Your satellites lost sight of")), any());
        verify(news).record(eq(gameId), any(), eq(NewsVisibility.PUBLIC), eq(actorId), eq(targetId),
                eq("RUSSIA's anti-satellite missile destroyed one of DENMARK's spy satellites (1 left in orbit)."), any());
    }

    @Test
    void defencesCanShootTheMissileDown() {
        defences(3);                                     // hit chance 60%

        gateway(0.7).resolveAsat(actorId, targetId);

        assertThat(targetArsenal.getEspionageSatellites()).isEqualTo(2);
        verify(news).record(eq(gameId), any(), eq(NewsVisibility.PUBLIC), eq(actorId), eq(targetId),
                eq("DENMARK's ICBM/nuke defences shot down RUSSIA's anti-satellite missile."), any());
    }

    @Test
    void withoutDefencesAMissIsJustAMiss() {
        defences(0);

        gateway(0.95).resolveAsat(actorId, targetId);

        assertThat(targetArsenal.getEspionageSatellites()).isEqualTo(2);
        verify(news).record(eq(gameId), any(), eq(NewsVisibility.PUBLIC), eq(actorId), eq(targetId),
                eq("RUSSIA's anti-satellite missile missed DENMARK's satellites."), any());
    }

    @Test
    void nothingLeftToHit() {
        targetArsenal.setEspionageSatellites(0);

        gateway(0.0).resolveAsat(actorId, targetId);

        verify(news).record(eq(gameId), any(), eq(NewsVisibility.PUBLIC), eq(actorId), eq(targetId),
                eq("RUSSIA's anti-satellite missile found none of DENMARK's satellites left to hit."), any());
    }

    @Test
    void eachSatelliteHasTwoSlotsLessThoseInUseOrOnTheirWay() {
        when(weapons.findById(actorId)).thenReturn(Optional.of(
                PlayerSpecialWeaponsEntity.builder().playerId(actorId).espionageSatellites(2).build()));
        when(watches.countByPlayerId(actorId)).thenReturn(1L);
        when(pending.sumPendingQuantity(eq(actorId), any(), any())).thenReturn(1L);

        assertThat(gateway(0.0).freeSlots(actorId)).isEqualTo(2);
    }

    @Test
    void aSatelliteArrivingWithNoSlotLeftWatchesNobody() {
        when(weapons.findById(actorId)).thenReturn(Optional.of(
                PlayerSpecialWeaponsEntity.builder().playerId(actorId).espionageSatellites(1).build()));
        when(watches.countByPlayerId(actorId)).thenReturn(2L);

        gateway(0.0).watch(actorId, targetId);

        verify(watches, never()).save(any());
        verify(news).record(eq(gameId), any(), eq(NewsVisibility.ACTOR_ONLY), eq(actorId), eq(targetId),
                argThat(h -> h.contains("no satellite slot is left")), any());
    }

    @Test
    void watchingARival() {
        when(weapons.findById(actorId)).thenReturn(Optional.of(
                PlayerSpecialWeaponsEntity.builder().playerId(actorId).espionageSatellites(1).build()));
        when(watches.countByPlayerId(actorId)).thenReturn(1L);

        gateway(0.0).watch(actorId, targetId);

        verify(watches).save(argThat(w -> w.getPlayerId().equals(actorId) && w.getTargetPlayerId().equals(targetId)));
        verify(news).record(eq(gameId), any(), eq(NewsVisibility.ACTOR_ONLY), eq(actorId), eq(targetId),
                eq("Your spy satellite is now watching DENMARK."), any());
    }
}
