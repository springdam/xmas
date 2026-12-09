package com.xmas.game.engine.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.engine.config.ScoreProperties;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DefeatCreditServiceTest {

    private final PlayerRepository players = mock(PlayerRepository.class);
    private final NewsService news = mock(NewsService.class);
    private final DefeatCreditService service = new DefeatCreditService(players, news, new ScoreProperties());

    private final GameEntity game = GameEntity.builder().id(UUID.randomUUID()).currentTick(1_000).build();
    private final PlayerEntity victor = PlayerEntity.builder().id(UUID.randomUUID()).nation(Nation.USA).build();
    private final PlayerEntity fallen = PlayerEntity.builder().id(UUID.randomUUID()).nation(Nation.IRAN).build();

    @BeforeEach
    void players() {
        when(players.findById(victor.getId())).thenReturn(Optional.of(victor));
    }

    @Test
    void anAssassinGetsTheCreditOutright() {
        assertThat(service.credit(game, fallen, victor.getId())).contains(victor);

        assertThat(victor.getDefeats()).isEqualTo(1);
        verify(news, never()).record(any(), any(), any(), any(), any(), any(), any());   // the kill's own news names them
    }

    @Test
    void anUprisingIsCreditedToTheLastAttackerWithinTenMinutes() {
        fallen.markAttackedBy(victor.getId(), 880);   // 120 ticks ago: just in time

        assertThat(service.credit(game, fallen, null)).contains(victor);

        assertThat(victor.getDefeats()).isEqualTo(1);
        verify(news).record(eq(game.getId()), any(), eq(NewsVisibility.PUBLIC), eq(victor.getId()), eq(fallen.getId()),
                eq("USA gets the credit for bringing down IRAN."), any());
    }

    @Test
    void anOldBlowEarnsNoCredit() {
        fallen.markAttackedBy(victor.getId(), 879);   // 121 ticks ago

        assertThat(service.credit(game, fallen, null)).isEmpty();
        assertThat(victor.getDefeats()).isZero();
    }

    @Test
    void aNationNobodyAttackedFellOnItsOwn() {
        assertThat(service.credit(game, fallen, null)).isEmpty();
        verify(players, never()).save(any());
    }
}
