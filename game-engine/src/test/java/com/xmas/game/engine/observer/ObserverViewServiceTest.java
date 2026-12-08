package com.xmas.game.engine.observer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.domain.RelationStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PendingActionEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerRelationEntity;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.score.ScoreService;
import com.xmas.game.engine.service.GameService;
import com.xmas.game.engine.un.UnService;
import com.xmas.game.engine.worldevent.WorldEventService;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ObserverViewServiceTest {

    private final UUID gameId = UUID.randomUUID();
    private final GameService gameService = mock(GameService.class);
    private final PalaceService palaceService = mock(PalaceService.class);
    private final PendingActionRepository pending = mock(PendingActionRepository.class);
    private final NewsService newsService = mock(NewsService.class);
    private final UnService unService = mock(UnService.class);
    private final ObserverViewService service = new ObserverViewService(gameService, palaceService,
            mock(ScoreService.class), pending, newsService, unService, mock(WorldEventService.class),
            mock(com.xmas.game.engine.alliance.AllianceService.class));

    private PlayerEntity nation(Nation nation, int popularity, long cash) {
        return PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).accountId(UUID.randomUUID())
                .nation(nation).popularity(popularity).cash(cash).build();
    }

    private PendingActionEntity move(ActionType type, PlayerEntity from, PlayerEntity to, int secondsLeft) {
        return PendingActionEntity.builder().id(UUID.randomUUID()).actionType(type)
                .actorPlayerId(from.getId()).targetPlayerId(to.getId()).quantity(3)
                .completesAt(Instant.now().plusSeconds(secondsLeft)).status(PendingActionStatus.PENDING).build();
    }

    @Test
    void theScoreboardRanksByScoreThenPopularityAndNeverByCash() {
        PlayerEntity rich = nation(Nation.USA, 40, 9_000_000);
        PlayerEntity grand = nation(Nation.FRANCE, 30, 1_000);
        PlayerEntity loved = nation(Nation.INDIA, 90, 1_000);
        PlayerEntity fallen = nation(Nation.IRAN, 0, 50_000_000);
        fallen.setEliminated(true);

        List<ObserverViewService.Nation> ranked = ObserverViewService.rank(List.of(rich, grand, loved, fallen),
                Map.of(rich.getId(), 100L, grand.getId(), 500L, loved.getId(), 100L, fallen.getId(), 900L),
                Map.of(rich.getId(), 900L, grand.getId(), 0L));

        // FRANCE has the highest score; USA and INDIA tie on score, and popularity (not cash, nor the palace alone)
        // breaks the tie; the fallen come last, whatever their score or cash.
        assertThat(ranked.get(0).score()).isEqualTo(500L);
        assertThat(ranked.get(2).palaceValue()).isEqualTo(900L);
        assertThat(ranked).extracting(n -> n.player().getNation())
                .containsExactly(Nation.FRANCE, Nation.INDIA, Nation.USA, Nation.IRAN);
        assertThat(ranked).extracting(ObserverViewService.Nation::rank).containsExactly(1, 2, 3, 4);
    }

    @Test
    void theSnapshotHoldsOnlyWhatIsPublic() {
        GameEntity game = GameEntity.builder().id(gameId).status(GameStatus.RUNNING).currentTick(10).build();
        PlayerEntity gameMaster = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).admin(true).build();
        PlayerEntity usa = nation(Nation.USA, 60, 1_000_000);
        PlayerEntity russia = nation(Nation.RUSSIA, 40, 1_000_000);
        PlayerEntity china = nation(Nation.CHINA, 50, 1_000_000);
        PlayerRelationEntity war = PlayerRelationEntity.builder().id(UUID.randomUUID())
                .playerLow(usa.getId()).playerHigh(russia.getId()).status(RelationStatus.WAR).build();
        PlayerRelationEntity peace = PlayerRelationEntity.builder().id(UUID.randomUUID())
                .playerLow(usa.getId()).playerHigh(china.getId()).status(RelationStatus.PEACE).build();
        when(gameService.getGame(gameId)).thenReturn(game);
        when(gameService.getPlayers(gameId)).thenReturn(List.of(gameMaster, usa, russia, china));
        when(gameService.getRelations(usa.getId())).thenReturn(List.of(war, peace));
        when(gameService.getRelations(russia.getId())).thenReturn(List.of(war));
        when(gameService.getRelations(china.getId())).thenReturn(List.of(peace));
        PendingActionEntity march = move(ActionType.ATTACK, usa, russia, 60);
        PendingActionEntity asat = move(ActionType.LAUNCH_ASAT, china, usa, 30);
        when(pending.findByGameIdAndStatus(gameId, PendingActionStatus.PENDING)).thenReturn(List.of(
                march, asat,
                move(ActionType.SPECIAL_WEAPON_ATTACK, russia, usa, 10),     // warheads are not announced
                move(ActionType.THERMONUCLEAR_STRIKE, russia, china, 10),
                move(ActionType.PERFORM_SABOTAGE, china, russia, 5),                 // nor are spy operations
                move(ActionType.BUILD_FACTORY, usa, usa, 5)));

        ObserverViewService.Snapshot snapshot = service.snapshot(gameId);

        assertThat(snapshot.nations()).extracting(n -> n.player().getNation())
                .doesNotContainNull()
                .containsExactlyInAnyOrder(Nation.USA, Nation.RUSSIA, Nation.CHINA);
        assertThat(snapshot.wars()).containsExactly(new ObserverViewService.War(usa.getId(), russia.getId()));
        assertThat(snapshot.inFlight()).extracting(ObserverViewService.Move::id)
                .containsExactly(asat.getId(), march.getId());   // soonest first
        verify(newsService).publicFeed(eq(gameId), anyInt());
        verify(newsService, never()).feedForGame(any(), anyInt());
        verify(newsService, never()).feedForPlayer(any(), any(), anyInt());
        verify(unService).overview(eq(gameId), isNull());
    }
}
