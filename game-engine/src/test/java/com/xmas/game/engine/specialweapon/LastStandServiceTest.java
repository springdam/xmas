package com.xmas.game.engine.specialweapon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.config.SpecialWeaponProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LastStandServiceTest {

    private final UUID gameId = UUID.randomUUID();
    private final PlayerMilitaryRepository militaryRepository = mock(PlayerMilitaryRepository.class);
    private final GameRepository gameRepository = mock(GameRepository.class);
    private final NewsService newsService = mock(NewsService.class);
    private final LastStandService service = new LastStandService(mock(PlayerRepository.class), militaryRepository,
            gameRepository, new SpecialWeaponProperties(), new GameClockProperties(), newsService);

    private GameEntity game;
    private PlayerEntity player;

    @BeforeEach
    void setUp() {
        game = GameEntity.builder().id(gameId).status(GameStatus.RUNNING).currentTick(100)
                .tickDurationMillis(5000).gameTime(Instant.parse("2026-12-24T18:00:00Z")).build();
        player = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).nation(Nation.IRAN).build();
        when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
    }

    private void subs(int count) {
        when(militaryRepository.findById(player.getId())).thenReturn(Optional.of(
                PlayerMilitaryEntity.builder().playerId(player.getId()).infantry(10).nuclearSubs(count).build()));
    }

    /** The nation falls at the current tick. */
    private void fall() {
        player.setEliminated(true);
        service.onDefeat(game, player);
    }

    @Test
    void aSubAtSeaMayFireTwoWarheadsForTenMinutesAfterTheFall() {
        subs(1);

        fall();

        // 10 minutes at the normal 5 s a tick: 120 ticks.
        assertThat(player.getLastStandUntilTick()).isEqualTo(220);
        assertThat(service.warheadsLeft(player)).isEqualTo(2);
        assertThat(service.millisLeft(game, player)).isEqualTo(600_000);
        // Only the fallen leader hears of it.
        verify(newsService).record(eq(gameId), any(), eq(NewsVisibility.ACTOR_ONLY), eq(player.getId()), isNull(),
                eq("Your nuclear submarine slipped away as the government fell. It can still launch up to 2 of your "
                        + "warheads at anyone in the next 10 minutes, before its food runs out."), any());
    }

    @Test
    void withoutASubTheFallIsTheEnd() {
        subs(0);

        fall();

        assertThat(player.getLastStandUntilTick()).isNull();
        assertThat(service.warheadsLeft(player)).isZero();
        verify(newsService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void theFoodRunsOutAfterTenMinutes() {
        subs(1);
        fall();

        game.setCurrentTick(219);
        assertThat(service.warheadsLeft(player)).isEqualTo(2);
        assertThat(service.millisLeft(game, player)).isEqualTo(5_000);
        game.setCurrentTick(220);
        assertThat(service.warheadsLeft(player)).isZero();
        assertThat(service.atSea(game, player)).isFalse();
    }

    @Test
    void firedWarheadsCountAgainstTheTwo() {
        subs(1);
        fall();

        service.use(player, 1);
        assertThat(service.warheadsLeft(player)).isEqualTo(1);
        service.use(player, 1);
        assertThat(service.warheadsLeft(player)).isZero();
        // Still at sea, with nothing left to fire.
        assertThat(service.atSea(game, player)).isTrue();
    }

    @Test
    void nothingIsLaunchedWhileTheGameIsPausedAndTheClockStandsStill() {
        subs(1);
        fall();

        game.setStatus(GameStatus.PAUSED);

        assertThat(service.warheadsLeft(player)).isZero();
        assertThat(service.atSea(game, player)).isTrue();   // the window waits for the game to resume
        game.setStatus(GameStatus.RUNNING);
        assertThat(service.warheadsLeft(player)).isEqualTo(2);
    }

    @Test
    void aStandingNationHasNoLastStand() {
        subs(1);
        player.setLastStandUntilTick(500L);   // not even a stale window opens fire while the nation stands

        assertThat(service.warheadsLeft(player)).isZero();
    }
}
