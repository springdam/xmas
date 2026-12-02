package com.xmas.game.engine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.domain.Nation;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.config.NationProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PendingActionEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerEspionageRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerProtectionRepository;
import com.xmas.game.engine.repository.PlayerRelationRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerResearchRepository;
import com.xmas.game.engine.repository.PlayerSpecialWeaponsRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

class GameServiceLobbyTest {

    private final GameRepository gameRepository = mock(GameRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final PendingActionRepository pendingActionRepository = mock(PendingActionRepository.class);
    private final com.xmas.game.engine.repository.GameObserverRepository observerRepository =
            mock(com.xmas.game.engine.repository.GameObserverRepository.class);
    private final GameService service = new GameService(gameRepository, playerRepository,
            mock(PlayerEconomyRepository.class), mock(PlayerMilitaryRepository.class),
            mock(PlayerEspionageRepository.class), mock(PlayerSpecialWeaponsRepository.class),
            mock(PlayerProtectionRepository.class), mock(PlayerResearchRepository.class),
            mock(PlayerRelationRepository.class), new NationProperties(), new GameClockProperties(),
            new PopularityProperties(), pendingActionRepository, observerRepository);

    private final UUID me = UUID.randomUUID();

    private GameEntity game(GameStatus status, String createdAt) {
        return GameEntity.builder().id(UUID.randomUUID()).status(status)
                .createdAt(Instant.parse(createdAt)).gameTime(Instant.parse(createdAt)).build();
    }

    private PlayerEntity player(GameEntity game, UUID accountId, boolean admin) {
        return PlayerEntity.builder().id(UUID.randomUUID()).gameId(game.getId()).accountId(accountId)
                .admin(admin).build();
    }

    @Test
    void listsAllLobbiesAndGamesUnderWayNewestFirst() {
        GameEntity olderLobby = game(GameStatus.LOBBY, "2026-10-05T10:00:00Z");
        GameEntity newerLobby = game(GameStatus.LOBBY, "2026-10-05T11:00:00Z");
        GameEntity myRunning = game(GameStatus.RUNNING, "2026-10-05T09:00:00Z");
        PlayerEntity myPlayer = player(myRunning, me, false);
        PlayerEntity host = player(newerLobby, UUID.randomUUID(), true);

        when(playerRepository.findByAccountId(me)).thenReturn(List.of(myPlayer));
        when(gameRepository.findByStatus(GameStatus.LOBBY)).thenReturn(List.of(olderLobby, newerLobby));
        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(myRunning));
        when(playerRepository.findByGameIdIn(anyCollection())).thenReturn(List.of(myPlayer, host));

        List<GameService.Listing> listings = service.listGames(me);

        assertThat(listings).extracting(GameService.Listing::game)
                .containsExactly(newerLobby, olderLobby, myRunning);
        assertThat(listings.get(0).players()).containsExactly(host);
        assertThat(listings.get(0).joined()).isFalse();
        assertThat(listings.get(2).joined()).isTrue();
    }

    @Test
    void aGameUnderWayImNotInIsListedForWatching() {
        GameEntity running = game(GameStatus.RUNNING, "2026-10-05T09:00:00Z");
        GameEntity paused = game(GameStatus.PAUSED, "2026-10-05T08:00:00Z");
        GameEntity ended = game(GameStatus.ENDED, "2026-10-05T07:00:00Z");
        when(playerRepository.findByAccountId(me)).thenReturn(List.of());
        when(observerRepository.findByAccountId(me)).thenReturn(List.of(com.xmas.game.engine.entity.GameObserverEntity
                .builder().gameId(paused.getId()).accountId(me).build()));
        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(running));
        when(gameRepository.findByStatus(GameStatus.PAUSED)).thenReturn(List.of(paused));
        when(gameRepository.findByStatus(GameStatus.ENDED)).thenReturn(List.of(ended));
        when(playerRepository.findByGameIdIn(anyCollection())).thenReturn(List.of());

        List<GameService.Listing> listings = service.listGames(me);

        assertThat(listings).extracting(GameService.Listing::game).containsExactly(running, paused);
        assertThat(listings).extracting(GameService.Listing::joined).containsOnly(false);
        assertThat(listings).extracting(GameService.Listing::watching).containsExactly(false, true);
    }

    @Test
    void someoneWatchingALobbyCannotJoinItAsAPlayer() {
        GameEntity lobby = game(GameStatus.LOBBY, "2026-10-05T10:00:00Z");
        when(gameRepository.findById(lobby.getId())).thenReturn(Optional.of(lobby));
        when(observerRepository.existsByGameIdAndAccountId(lobby.getId(), me)).thenReturn(true);

        assertThatThrownBy(() -> service.joinGame(lobby.getId(), me))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("stop watching");
    }

    @Test
    void joiningAFullLobbyIsRefused() {
        GameEntity lobby = game(GameStatus.LOBBY, "2026-10-05T10:00:00Z");
        List<PlayerEntity> players = new ArrayList<>();
        players.add(player(lobby, UUID.randomUUID(), true));
        IntStream.range(0, Nation.values().length)
                .forEach(i -> players.add(player(lobby, UUID.randomUUID(), false)));
        when(gameRepository.findById(lobby.getId())).thenReturn(Optional.of(lobby));
        when(playerRepository.findByGameId(lobby.getId())).thenReturn(players);

        assertThatThrownBy(() -> service.joinGame(lobby.getId(), me))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Game is full");
    }

    @Test
    void resumingPushesTimersUnderWayBackByTheLengthOfThePause() {
        UUID gameId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        Instant pausedAt = Instant.now().minusSeconds(600);
        GameEntity game = GameEntity.builder().id(gameId).status(GameStatus.PAUSED)
                .pausedAt(pausedAt).pausedMillis(30_000).build();
        Instant completesAt = pausedAt.plusSeconds(45);   // was due 45 s after the pause began
        com.xmas.game.engine.entity.PendingActionEntity build = com.xmas.game.engine.entity.PendingActionEntity.builder()
                .id(UUID.randomUUID()).completesAt(completesAt)
                .status(com.xmas.game.engine.domain.PendingActionStatus.PENDING).build();
        when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
        when(gameRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(playerRepository.findById(adminId)).thenReturn(Optional.of(
                PlayerEntity.builder().id(adminId).gameId(gameId).admin(true).build()));
        when(pendingActionRepository.findByGameIdAndStatus(gameId,
                com.xmas.game.engine.domain.PendingActionStatus.PENDING)).thenReturn(List.of(build));

        service.resumeGame(gameId, adminId);

        long shiftedBy = build.getCompletesAt().toEpochMilli() - completesAt.toEpochMilli();
        assertThat(shiftedBy).isBetween(600_000L, 602_000L);   // the 10-minute pause, give or take test time
        assertThat(game.getStatus()).isEqualTo(GameStatus.RUNNING);
        assertThat(game.getPausedAt()).isNull();
        assertThat(game.getPausedMillis()).isEqualTo(30_000 + shiftedBy);
    }

    @Test
    void pausingStartsThePauseClock() {
        UUID gameId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        GameEntity game = GameEntity.builder().id(gameId).status(GameStatus.RUNNING).build();
        when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
        when(gameRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(playerRepository.findById(adminId)).thenReturn(Optional.of(
                PlayerEntity.builder().id(adminId).gameId(gameId).admin(true).build()));

        service.pauseGame(gameId, adminId);

        assertThat(game.getStatus()).isEqualTo(GameStatus.PAUSED);
        assertThat(game.getPausedAt()).isNotNull();
        assertThat(game.totalPausedMillis(game.getPausedAt().plusSeconds(5))).isEqualTo(5_000);
    }

    @Test
    void theGameMasterReadsEveryActionNewestFirst() {
        GameEntity running = game(GameStatus.RUNNING, "2026-10-05T09:00:00Z");
        PlayerEntity gm = player(running, me, true);
        PendingActionEntity build = PendingActionEntity.builder().id(UUID.randomUUID()).build();
        when(gameRepository.findById(running.getId())).thenReturn(Optional.of(running));
        when(playerRepository.findById(gm.getId())).thenReturn(Optional.of(gm));
        when(pendingActionRepository.findByGameIdNewestFirst(any(), any())).thenReturn(List.of(build));

        assertThat(service.activity(running.getId(), gm.getId(), 5000)).containsExactly(build);
        verify(pendingActionRepository).findByGameIdNewestFirst(running.getId(), PageRequest.of(0, 1000));
    }

    @Test
    void nationsMayNotReadEachOthersActions() {
        GameEntity running = game(GameStatus.RUNNING, "2026-10-05T09:00:00Z");
        PlayerEntity nation = player(running, me, false);
        when(gameRepository.findById(running.getId())).thenReturn(Optional.of(running));
        when(playerRepository.findById(nation.getId())).thenReturn(Optional.of(nation));

        assertThatThrownBy(() -> service.activity(running.getId(), nation.getId(), 50))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void incomingAttacksCountDownToLandingAndStandStillWhilePaused() {
        GameEntity running = game(GameStatus.RUNNING, "2026-10-05T09:00:00Z");
        PlayerEntity victim = player(running, me, false);
        UUID attacker = UUID.randomUUID();
        Instant pausedAt = Instant.parse("2026-10-05T10:00:00Z");
        running.setPausedAt(pausedAt);
        PendingActionEntity march = PendingActionEntity.builder().id(UUID.randomUUID()).actorPlayerId(attacker)
                .targetPlayerId(victim.getId()).actionType(com.xmas.game.actions.domain.ActionType.ATTACK)
                .quantity(1).completesAt(pausedAt.plusSeconds(42)).build();
        when(playerRepository.findById(victim.getId())).thenReturn(Optional.of(victim));
        when(gameRepository.findById(running.getId())).thenReturn(Optional.of(running));
        when(pendingActionRepository.findByTargetPlayerIdAndActionTypeInAndStatusOrderByCompletesAt(any(), any(), any()))
                .thenReturn(List.of(march));

        List<GameService.Incoming> incoming = service.incomingAttacks(victim.getId());

        assertThat(incoming).singleElement().satisfies(i -> {
            assertThat(i.id()).isEqualTo(march.getId());
            assertThat(i.actorPlayerId()).isEqualTo(attacker);
            assertThat(i.landsInMillis()).isEqualTo(42_000);
        });
    }
}
