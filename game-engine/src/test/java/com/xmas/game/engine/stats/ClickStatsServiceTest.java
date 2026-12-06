package com.xmas.game.engine.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClickStatsServiceTest {

    private final NewsService newsService = mock(NewsService.class);
    private GameEntity game;
    private PlayerEntity pakistan;
    private ClickStatsService service;

    @BeforeEach
    void setUp() {
        game = GameEntity.builder().id(UUID.randomUUID()).status(GameStatus.RUNNING)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).build();
        pakistan = PlayerEntity.builder().id(UUID.randomUUID()).gameId(game.getId()).nation(Nation.PAKISTAN).build();
        PlayerRepository players = mock(PlayerRepository.class);
        when(players.findById(pakistan.getId())).thenReturn(Optional.of(pakistan));
        when(players.save(any())).thenAnswer(i -> i.getArgument(0));
        GameRepository games = mock(GameRepository.class);
        when(games.findById(game.getId())).thenReturn(Optional.of(game));
        service = new ClickStatsService(players, games, newsService);
    }

    @Test
    void clicksAndActionsAddUpSeparately() {
        service.report(pakistan.getId(), 40, 2);
        service.report(pakistan.getId(), 15, 0);

        assertThat(pakistan.getClicks()).isEqualTo(55);
        assertThat(pakistan.getActionsTaken()).isEqualTo(2);
    }

    @Test
    void oneReportCountsAtMostTwoHundredClicksAndFiftyActions() {
        service.report(pakistan.getId(), 10_000, 999);
        service.report(pakistan.getId(), -5, -5);

        assertThat(pakistan.getClicks()).isEqualTo(200);
        assertThat(pakistan.getActionsTaken()).isEqualTo(50);
    }

    @Test
    void theNewsRemarksOnClickMilestonesOnce() {
        pakistan.setClicks(950);
        service.report(pakistan.getId(), 100, 0);
        service.report(pakistan.getId(), 100, 0);

        verify(newsService, times(1)).record(eq(game.getId()), eq(NewsType.WORLD), eq(NewsVisibility.PUBLIC),
                eq(pakistan.getId()), eq(null), eq("PAKISTAN passes 1,000 clicks. Is everything all right over there?"),
                any());
    }

    @Test
    void theFinalNumbersStandOnceTheGameIsOver() {
        game.setStatus(GameStatus.ENDED);
        service.report(pakistan.getId(), 50, 5);

        assertThat(pakistan.getClicks()).isZero();
        verify(newsService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void theGameMasterIsNotCounted() {
        pakistan.setAdmin(true);
        service.report(pakistan.getId(), 50, 5);
        assertThat(pakistan.getClicks()).isZero();
    }
}
