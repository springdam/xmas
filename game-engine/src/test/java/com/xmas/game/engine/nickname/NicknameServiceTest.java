package com.xmas.game.engine.nickname;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.domain.Nation;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.jukebox.JukeboxService;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NicknameServiceTest {

    private final Instant now = Instant.parse("2026-12-24T19:00:00Z");
    private final NewsService newsService = mock(NewsService.class);
    private final JukeboxService jukeboxService = mock(JukeboxService.class);
    private GameEntity game;
    private PlayerEntity usa;
    private NicknameService service;

    @BeforeEach
    void setUp() {
        game = GameEntity.builder().id(UUID.randomUUID()).status(GameStatus.RUNNING)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).build();
        usa = PlayerEntity.builder().id(UUID.randomUUID()).gameId(game.getId()).nation(Nation.USA)
                .popularity(50).build();
        PlayerRepository players = mock(PlayerRepository.class);
        when(players.findById(usa.getId())).thenReturn(Optional.of(usa));
        when(players.save(any())).thenAnswer(i -> i.getArgument(0));
        GameRepository games = mock(GameRepository.class);
        when(games.findById(game.getId())).thenReturn(Optional.of(game));
        ResearchModifierService research = mock(ResearchModifierService.class);
        when(research.popularityCapBonus(any())).thenReturn(0);
        service = new NicknameService(players, games, research, newsService, jukeboxService,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void aNewNameCostsTenPopularityAndLossesHurtMoreForFifteenMinutes() {
        PlayerEntity renamed = service.rename(usa.getId(), "anna", "Hyggeland");

        assertThat(renamed.getNickname()).isEqualTo("Hyggeland");
        assertThat(renamed.getPopularity()).isEqualTo(40);
        assertThat(renamed.getNicknameStrainUntil()).isEqualTo(now.plus(Duration.ofMinutes(15)));
        assertThat(renamed.isGermanPerk()).isFalse();
        verify(newsService).record(eq(game.getId()), eq(NewsType.WORLD), eq(NewsVisibility.PUBLIC), eq(usa.getId()),
                eq(null), eq("USA now calls itself Hyggeland."), any());
        verify(jukeboxService, never()).playNow(any(), anyString());
    }

    @Test
    void popularityLossesAreFifteenPercentBiggerWhileTheStrainLasts() {
        usa.setNicknameStrainUntil(Instant.now().plus(Duration.ofMinutes(5)));
        assertThat(usa.popularityLoss(20)).isEqualTo(23);
        assertThat(usa.popularityLoss(1)).isEqualTo(2);   // rounded up

        usa.setNicknameStrainUntil(Instant.now().minus(Duration.ofMinutes(1)));
        assertThat(usa.popularityLoss(20)).isEqualTo(20);
    }

    @Test
    void steffanRenamingToGermanyGetsTheGermanPerk() {
        PlayerEntity renamed = service.rename(usa.getId(), "Steffanium", "Germany");

        assertThat(renamed.isGermanPerk()).isTrue();
        assertThat(renamed.getPopularity()).isEqualTo(55);
        assertThat(renamed.getNicknameStrainUntil()).isNull();
        verify(jukeboxService).playNow(game.getId(), SteffansGermanPerk.ANTHEM_SONG_ID);
    }

    @Test
    void theGermanNamesCountWithoutCaseOrSpaces() {
        assertThat(SteffansGermanPerk.applies("Steffanium", "TYSKLAND")).isTrue();
        assertThat(SteffansGermanPerk.applies("steffanium", " Deutsch-land ")).isTrue();
        assertThat(SteffansGermanPerk.applies("Steffanium", "Germany")).isTrue();
        assertThat(SteffansGermanPerk.applies("Steffanium", "Hyggeland")).isFalse();
    }

    @Test
    void nobodyElseGetsThePerkWhateverTheyCallTheirNation() {
        assertThat(SteffansGermanPerk.applies("Mathias", "Germany")).isFalse();
        assertThat(SteffansGermanPerk.applies("Steffanium2", "Germany")).isFalse();
        assertThat(SteffansGermanPerk.applies("Steffan", "Germany")).isFalse();   // the old name no longer counts
        assertThat(SteffansGermanPerk.applies(null, "Germany")).isFalse();

        PlayerEntity renamed = service.rename(usa.getId(), "Mathias", "Germany");
        assertThat(renamed.isGermanPerk()).isFalse();
        assertThat(renamed.getPopularity()).isEqualTo(40);
        verify(jukeboxService, never()).playNow(any(), anyString());
    }

    @Test
    void namesMustBeSensible() {
        assertThatThrownBy(() -> service.rename(usa.getId(), "anna", "   ")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.rename(usa.getId(), "anna", "x".repeat(31)))
                .isInstanceOf(BadRequestException.class);
        service.rename(usa.getId(), "anna", "Hyggeland");
        assertThatThrownBy(() -> service.rename(usa.getId(), "anna", "Hyggeland"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already");
    }

    @Test
    void onlyWhileTheGameIsUnderWayAndNotForAFallenNation() {
        game.setStatus(GameStatus.LOBBY);
        assertThatThrownBy(() -> service.rename(usa.getId(), "anna", "Hyggeland")).isInstanceOf(BadRequestException.class);
        game.setStatus(GameStatus.RUNNING);
        usa.setEliminated(true);
        assertThatThrownBy(() -> service.rename(usa.getId(), "anna", "Hyggeland")).isInstanceOf(BadRequestException.class);
    }
}
