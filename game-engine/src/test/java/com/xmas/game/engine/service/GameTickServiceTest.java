package com.xmas.game.engine.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.ActionHandler;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.actions.service.ActionHandlerRegistry;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.config.UpkeepProperties;
import com.xmas.game.engine.economy.IncomeService;
import com.xmas.game.engine.economy.YieldFactors;
import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PendingActionEntity;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.military.UpkeepService;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRelationRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.newsfeed.service.NewsService;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.un.UnService;
import com.xmas.game.engine.worldevent.WorldEventService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GameTickServiceTest {

    private GameRepository gameRepository;
    private PlayerRepository playerRepository;
    private PlayerEconomyRepository economyRepository;
    private PlayerRelationRepository relationRepository;
    private PendingActionRepository pendingActionRepository;
    private ActionHandlerRegistry handlerRegistry;
    private ActionDefinitionCatalog definitionCatalog;
    private ResearchModifierService researchModifierService;
    private NewsService newsService;
    private PlayerMilitaryRepository militaryRepository;
    private final com.xmas.game.engine.score.DefeatCreditService defeatCreditService =
            mock(com.xmas.game.engine.score.DefeatCreditService.class);
    private final com.xmas.game.engine.repository.PlayerEspionageRepository espionageRepository =
            mock(com.xmas.game.engine.repository.PlayerEspionageRepository.class);
    private final com.xmas.game.engine.specialweapon.LastStandService lastStandService =
            mock(com.xmas.game.engine.specialweapon.LastStandService.class);
    private UnService unService;
    private WorldEventService worldEventService;
    private GameTickService tickService;

    @BeforeEach
    void setUp() {
        gameRepository = mock(GameRepository.class);
        playerRepository = mock(PlayerRepository.class);
        economyRepository = mock(PlayerEconomyRepository.class);
        relationRepository = mock(PlayerRelationRepository.class);
        pendingActionRepository = mock(PendingActionRepository.class);
        handlerRegistry = mock(ActionHandlerRegistry.class);
        definitionCatalog = mock(ActionDefinitionCatalog.class);
        researchModifierService = mock(ResearchModifierService.class);
        newsService = mock(NewsService.class);
        militaryRepository = mock(PlayerMilitaryRepository.class);
        when(researchModifierService.economyMultiplier(any())).thenReturn(1.0);
        when(researchModifierService.factoryIncomeMultiplier(any())).thenReturn(1.0);
        when(researchModifierService.bankIncomeMultiplier(any())).thenReturn(1.0);
        when(researchModifierService.warEconomyMultiplier(any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(1.0);
        unService = mock(UnService.class);
        when(unService.incomeFactor(any(), any())).thenReturn(1.0);
        worldEventService = mock(WorldEventService.class);
        when(worldEventService.incomeFactor(any(), any())).thenReturn(1.0);
        when(worldEventService.yieldFactors(any(), any())).thenReturn(YieldFactors.NONE);
        IncomeService incomeService = new IncomeService(new EconomyProperties(), researchModifierService,
                new PopularityProperties(), relationRepository);
        tickService = new GameTickService(gameRepository, playerRepository, economyRepository,
                pendingActionRepository, incomeService, handlerRegistry,
                definitionCatalog, researchModifierService, new PopularityProperties(), newsService,
                militaryRepository, new UpkeepService(new UpkeepProperties()), mock(PalaceService.class), unService,
                worldEventService, new GameClockProperties(), lastStandService, espionageRepository,
                mock(com.xmas.game.engine.alliance.AllianceService.class), defeatCreditService);
    }

    @Test
    void tick_advancesClockAndPaysIncome() {
        UUID gameId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING)
                .currentTick(4).gameTime(Instant.parse("2026-01-01T00:00:00Z"))
                .tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(playerId).gameId(gameId).accountId(UUID.randomUUID())
                .cash(100).popularity(50).admin(false).joinedAt(Instant.now())
                .build();
        PlayerEconomyEntity economy = PlayerEconomyEntity.builder()
                .playerId(playerId).farms(2).factories(1).robotFactories(0).banks(0)
                .build();

        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(economyRepository.findById(playerId)).thenReturn(Optional.of(economy));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());

        tickService.tick();

        // base 125 + farms 2*60 + factories 1*190 = 435
        assertThat(player.getCash()).isEqualTo(535);
        assertThat(game.getCurrentTick()).isEqualTo(5);
        assertThat(game.getGameTime()).isEqualTo(Instant.parse("2026-01-01T00:00:05Z"));
    }

    @Test
    void tick_paysInterestOnTheTreasuryForEveryBank() {
        UUID gameId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING)
                .currentTick(4).gameTime(Instant.parse("2026-01-01T00:00:00Z"))
                .tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(playerId).gameId(gameId).accountId(UUID.randomUUID())
                .cash(300_000).popularity(50).admin(false).joinedAt(Instant.now())
                .build();
        PlayerEconomyEntity economy = PlayerEconomyEntity.builder()
                .playerId(playerId).farms(2).factories(1).robotFactories(0).banks(10)
                .build();

        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(economyRepository.findById(playerId)).thenReturn(Optional.of(economy));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());

        tickService.tick();

        // 10 banks: 0.5% a minute on $300,000 is $1,500 a minute, $125 per 5-second tick;
        // income: base 125 + farms 2*60 + factory 190 + banks 10*310 = 3,535
        assertThat(player.getCash()).isEqualTo(300_000 + 125 + 3_535);

        // 20 banks on $5,000,000 would earn $50,000 a minute: capped at $25,000 ($2,083 a tick)
        economy.setBanks(20);
        player.setCash(5_000_000);
        tickService.tick();
        assertThat(player.getCash()).isEqualTo(5_000_000 + 2_083 + 6_635);
    }

    @Test
    void tick_cutsSanctionedIncomeAndClosesDueUnVotes() {
        UUID gameId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING)
                .currentTick(4).gameTime(Instant.parse("2026-01-01T00:00:00Z"))
                .tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(playerId).gameId(gameId).accountId(UUID.randomUUID())
                .cash(100).popularity(50).admin(false).joinedAt(Instant.now())
                .build();
        PlayerEconomyEntity economy = PlayerEconomyEntity.builder()
                .playerId(playerId).farms(2).factories(1).robotFactories(0).banks(0)
                .build();
        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(economyRepository.findById(playerId)).thenReturn(Optional.of(economy));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());
        when(unService.incomeFactor(game, playerId)).thenReturn(0.7);

        tickService.tick();

        // 435 income x 0.7 = 304.5, rounded
        assertThat(player.getCash()).isEqualTo(100 + 305);
        verify(unService).onTick(game);

        // A market crash on top of the sanctions: 435 x 0.7 x 0.75 = 228.4, rounded
        when(worldEventService.incomeFactor(game, playerId)).thenReturn(0.75);
        tickService.tick();
        assertThat(player.getCash()).isEqualTo(100 + 305 + 228);

        // A heatwave too: farms yield 5% less, 125 + 114 + 190 = 429 x 0.7 x 0.75 = 225.2, rounded
        when(worldEventService.yieldFactors(game, playerId)).thenReturn(new YieldFactors(0.95, 1, 1, 1));
        tickService.tick();
        assertThat(player.getCash()).isEqualTo(100 + 305 + 228 + 225);
    }

    @Test
    void tick_lowPopularityAloneNoLongerTopplesAnyone() {
        UUID gameId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING).currentTick(1)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(playerId).gameId(gameId).accountId(UUID.randomUUID())
                .cash(100).popularity(10).admin(false).eliminated(false).joinedAt(Instant.now())
                .build();

        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());

        tickService.tick();

        assertThat(player.isEliminated()).isFalse();   // 10% is dangerous (assassins), but there are no coups
        verify(newsService, never()).record(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void tick_contentedPeopleGrowRestlessTowardsFifty() {
        UUID gameId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING).currentTick(59)   // this tick is 60: both clocks strike
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity adored = nation(gameId, 80), liked = nation(gameId, 60), middling = nation(gameId, 50);

        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(adored, liked, middling));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());

        tickService.tick();

        assertThat(adored.getPopularity()).isEqualTo(79);     // above 75: every 30 ticks
        assertThat(liked.getPopularity()).isEqualTo(59);      // above 50: every 60 ticks
        assertThat(middling.getPopularity()).isEqualTo(50);   // at 50 it doesn't fall by itself
    }

    private static PlayerEntity nation(UUID gameId, int popularity) {
        return PlayerEntity.builder()
                .id(UUID.randomUUID()).gameId(gameId).accountId(UUID.randomUUID())
                .cash(100).popularity(popularity).admin(false).eliminated(false).joinedAt(Instant.now())
                .build();
    }

    @Test
    void tick_zeroPopularityTopplesTheGovernment() {
        UUID gameId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING).currentTick(1)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(playerId).gameId(gameId).accountId(UUID.randomUUID()).nation(Nation.IRAN)
                .cash(100).popularity(0).admin(false).eliminated(false).joinedAt(Instant.now())
                .build();
        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());

        tickService.tick();

        assertThat(player.isEliminated()).isTrue();
        verify(newsService).record(eq(gameId), any(), any(), eq(playerId), isNull(),
                eq("IRAN's people rose up and toppled their leader: popularity hit zero."), any());
        // A nuclear submarine at sea gets its chance as the government falls.
        verify(lastStandService).onDefeat(game, player);
        // Whoever dealt the last blow, if recently, gets the credit.
        verify(defeatCreditService).credit(game, player, null);
    }

    @Test
    void tick_industryBeyondWhatFarmsFeedEarnsHalf() {
        UUID gameId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING).currentTick(1)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(playerId).gameId(gameId).accountId(UUID.randomUUID())
                .cash(0).popularity(50).joinedAt(Instant.now())
                .build();
        // 1 farm feeds 3: both robot factories first, then 1 of the 2 factories.
        PlayerEconomyEntity economy = PlayerEconomyEntity.builder()
                .playerId(playerId).farms(1).factories(2).robotFactories(2).banks(0)
                .build();

        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(economyRepository.findById(playerId)).thenReturn(Optional.of(economy));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());

        tickService.tick();

        // base 125 + farm 60 + robots 2*500 + fed factory 190 + unfed factory 190*0.5 = 1470
        assertThat(player.getCash()).isEqualTo(1_470);
    }

    /** One running game with one player who has the given cash, 2 farms and the given army. */
    private PlayerEntity armedPlayer(long cash, PlayerMilitaryEntity.PlayerMilitaryEntityBuilder army) {
        UUID gameId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING).currentTick(1)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(playerId).gameId(gameId).accountId(UUID.randomUUID())
                .cash(cash).popularity(50).joinedAt(Instant.now())
                .build();
        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(economyRepository.findById(playerId)).thenReturn(Optional.of(
                PlayerEconomyEntity.builder().playerId(playerId).farms(2).build()));
        when(militaryRepository.findById(playerId)).thenReturn(Optional.of(army.playerId(playerId).build()));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());
        return player;
    }

    @Test
    void tick_paysArmyUpkeepFromIncome() {
        PlayerEntity player = armedPlayer(10_000,
                PlayerMilitaryEntity.builder().infantry(10).tanks(5).stealthBombers(2).specialOps(1));

        tickService.tick();

        // income 125 + 2*60 = 245; upkeep 10*5 + 5*20 + 2*60 + 1*35 = 305
        assertThat(player.getCash()).isEqualTo(9_940);
    }

    @Test
    void tick_aNuclearSubIsCostlyToKeep() {
        PlayerEntity player = armedPlayer(10_000, PlayerMilitaryEntity.builder().nuclearSubs(1));

        tickService.tick();

        // income 245; upkeep 400 for the sub
        assertThat(player.getCash()).isEqualTo(9_845);
    }

    @Test
    void tick_aSubmarineAtSeaNeverDeserts() {
        PlayerEntity player = armedPlayer(0, PlayerMilitaryEntity.builder().infantry(500).nuclearSubs(1));
        PlayerMilitaryEntity military = militaryRepository.findById(player.getId()).orElseThrow();

        tickService.tick();

        assertThat(player.getCash()).isZero();
        assertThat(military.getInfantry()).isEqualTo(450);
        assertThat(military.getNuclearSubs()).isEqualTo(1);
    }

    @Test
    void tick_spiesAndSecretPoliceCostUpkeepToo() {
        PlayerEntity player = armedPlayer(10_000, PlayerMilitaryEntity.builder().infantry(10));
        when(espionageRepository.findById(player.getId())).thenReturn(Optional.of(
                com.xmas.game.engine.entity.PlayerEspionageEntity.builder()
                        .playerId(player.getId()).spies(4).counterIntel(2).build()));

        tickService.tick();

        // income 245; upkeep 10*5 for the infantry + 6*50 for the agents = 350
        assertThat(player.getCash()).isEqualTo(9_895);
    }

    @Test
    void tick_unpaidSpiesAndPoliceQuit() {
        PlayerEntity player = armedPlayer(0, PlayerMilitaryEntity.builder().infantry(500));
        com.xmas.game.engine.entity.PlayerEspionageEntity espionage =
                com.xmas.game.engine.entity.PlayerEspionageEntity.builder()
                        .playerId(player.getId()).spies(20).counterIntel(5).build();
        when(espionageRepository.findById(player.getId())).thenReturn(Optional.of(espionage));

        tickService.tick();

        assertThat(player.getCash()).isZero();
        assertThat(espionage.getSpies()).isEqualTo(18);
        assertThat(espionage.getCounterIntel()).isEqualTo(4);   // 10% of 5, rounded up
        verify(espionageRepository).save(espionage);
        verify(newsService).record(any(), eq(com.xmas.game.newsfeed.domain.NewsType.ATTACK),
                eq(com.xmas.game.newsfeed.domain.NewsVisibility.ACTOR_ONLY), eq(player.getId()), isNull(),
                eq("Unpaid upkeep: 50 infantry deserted. 2 spies and 1 secret police officer quit."), any());
    }

    @Test
    void tick_unpaidArmyDeserts() {
        PlayerMilitaryEntity.PlayerMilitaryEntityBuilder army =
                PlayerMilitaryEntity.builder().infantry(500).tanks(40).stealthBombers(3);
        PlayerEntity player = armedPlayer(0, army);
        PlayerMilitaryEntity military = militaryRepository.findById(player.getId()).orElseThrow();

        tickService.tick();

        // income 245 < upkeep 2500 + 800 + 180: broke, 10% of each type (rounded up) walks off
        assertThat(player.getCash()).isZero();
        assertThat(military.getInfantry()).isEqualTo(450);
        assertThat(military.getTanks()).isEqualTo(36);
        assertThat(military.getStealthBombers()).isEqualTo(2);
    }

    @Test
    void tick_paradeStrengthRecoversEveryTenMinutes() {
        UUID gameId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING).currentTick(118)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(UUID.randomUUID()).gameId(gameId).accountId(UUID.randomUUID())
                .cash(0).popularity(50).popularityBoostCount(3).joinedAt(Instant.now())
                .build();
        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());

        tickService.tick(); // tick 119
        assertThat(player.getPopularityBoostCount()).isEqualTo(3);
        tickService.tick(); // tick 120: one step back every 120 ticks
        assertThat(player.getPopularityBoostCount()).isEqualTo(2);
    }

    @Test
    void tick_warStrainRecoversOnlyOnRecoveryTicks() {
        UUID gameId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING).currentTick(58)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        PlayerEntity player = PlayerEntity.builder()
                .id(playerId).gameId(gameId).accountId(UUID.randomUUID())
                .cash(0).popularity(50).warStrain(2).joinedAt(Instant.now())
                .build();

        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(player));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of());

        tickService.tick(); // tick 59
        assertThat(player.getWarStrain()).isEqualTo(2);
        tickService.tick(); // tick 60: recovery happens every 60 ticks
        assertThat(player.getWarStrain()).isEqualTo(1);
    }

    @Test
    void tick_resolvesDueActionAndMarksCompleted() {
        UUID gameId = UUID.randomUUID();
        GameEntity game = GameEntity.builder()
                .id(gameId).status(GameStatus.RUNNING).currentTick(0)
                .gameTime(Instant.now()).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        UUID actor = UUID.randomUUID();
        PendingActionEntity pending = PendingActionEntity.builder()
                .id(UUID.randomUUID()).actorPlayerId(actor).actionType(ActionType.BUILD_FACTORY)
                .quantity(1).startedAt(Instant.now()).completesAt(Instant.now().minusSeconds(1))
                .status(PendingActionStatus.PENDING)
                .build();
        ActionHandler handler = mock(ActionHandler.class);

        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of());
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of(pending));
        when(handlerRegistry.get(ActionType.BUILD_FACTORY)).thenReturn(handler);
        when(definitionCatalog.getDefinition(ActionType.BUILD_FACTORY))
                .thenReturn(ActionDefinition.builder().actionType(ActionType.BUILD_FACTORY).build());

        tickService.tick();

        verify(handler).onComplete(any(ActionContext.class));
        assertThat(pending.getStatus()).isEqualTo(PendingActionStatus.COMPLETED);
    }

    @Test
    void tick_leavesAPausedGamesDueActionsWaiting() {
        UUID runningId = UUID.randomUUID();
        GameEntity running = GameEntity.builder()
                .id(runningId).status(GameStatus.RUNNING).currentTick(0)
                .gameTime(Instant.now()).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        UUID pausedId = UUID.randomUUID();
        GameEntity paused = GameEntity.builder()
                .id(pausedId).status(GameStatus.PAUSED).currentTick(0)
                .gameTime(Instant.now()).tickDurationMillis(5000).createdAt(Instant.now())
                .build();
        UUID actor = UUID.randomUUID();
        PlayerEntity player = PlayerEntity.builder().id(actor).gameId(pausedId).build();
        PendingActionEntity pending = PendingActionEntity.builder()
                .id(UUID.randomUUID()).actorPlayerId(actor).actionType(ActionType.BUILD_FACTORY)
                .quantity(1).startedAt(Instant.now()).completesAt(Instant.now().minusSeconds(1))
                .status(PendingActionStatus.PENDING)
                .build();
        ActionHandler handler = mock(ActionHandler.class);

        // Another game is running, so the tick runs and sees this paused game's due action.
        when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(running));
        when(playerRepository.findByGameId(runningId)).thenReturn(List.of());
        when(playerRepository.findById(actor)).thenReturn(Optional.of(player));
        when(gameRepository.findById(pausedId)).thenReturn(Optional.of(paused));
        when(pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                .thenReturn(List.of(pending));
        when(handlerRegistry.get(ActionType.BUILD_FACTORY)).thenReturn(handler);

        tickService.tick();

        verify(handler, never()).onComplete(any(ActionContext.class));
        assertThat(pending.getStatus()).isEqualTo(PendingActionStatus.PENDING);
    }

    /**
     * Armies and warheads already on their way still arrive when their sender is toppled, even in the very tick
     * it happens, and when their target has already fallen: the tick completes them rather than cancelling them.
     */
    @Test
    void tick_attacksAndStrikesInFlightStillLandAfterADefeat() {
        for (ActionType type : List.of(ActionType.ATTACK, ActionType.SPECIAL_WEAPON_ATTACK,
                ActionType.THERMONUCLEAR_STRIKE)) {
            UUID gameId = UUID.randomUUID();
            GameEntity game = GameEntity.builder()
                    .id(gameId).status(GameStatus.RUNNING).currentTick(0)
                    .gameTime(Instant.now()).tickDurationMillis(5000).createdAt(Instant.now())
                    .build();
            // The sender's people topple them this tick; the target fell earlier.
            PlayerEntity sender = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId)
                    .nation(Nation.USA).popularity(0).build();
            PlayerEntity target = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId)
                    .nation(Nation.DENMARK).popularity(0).eliminated(true).build();
            PendingActionEntity inFlight = PendingActionEntity.builder()
                    .id(UUID.randomUUID()).actorPlayerId(sender.getId()).targetPlayerId(target.getId())
                    .actionType(type).quantity(2)
                    .startedAt(Instant.now().minusSeconds(120)).completesAt(Instant.now().minusSeconds(1))
                    .status(PendingActionStatus.PENDING)
                    .build();
            ActionHandler handler = mock(ActionHandler.class);

            when(gameRepository.findByStatus(GameStatus.RUNNING)).thenReturn(List.of(game));
            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            when(playerRepository.findByGameId(gameId)).thenReturn(List.of(sender, target));
            when(playerRepository.findById(sender.getId())).thenReturn(Optional.of(sender));
            when(playerRepository.findById(target.getId())).thenReturn(Optional.of(target));
            when(pendingActionRepository
                    .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(eq(PendingActionStatus.PENDING), any()))
                    .thenReturn(List.of(inFlight));
            when(handlerRegistry.get(type)).thenReturn(handler);
            when(definitionCatalog.getDefinition(type))
                    .thenReturn(ActionDefinition.builder().actionType(type).build());

            tickService.tick();

            assertThat(sender.isEliminated()).as("%s: the sender fell this tick", type).isTrue();
            org.mockito.ArgumentCaptor<ActionContext> landed = org.mockito.ArgumentCaptor.forClass(ActionContext.class);
            verify(handler).onComplete(landed.capture());
            assertThat(landed.getValue().getActorPlayerId()).as(type.name()).isEqualTo(sender.getId());
            assertThat(landed.getValue().getTargetPlayerId()).as(type.name()).isEqualTo(target.getId());
            assertThat(landed.getValue().getQuantity()).as(type.name()).isEqualTo(2);
            assertThat(inFlight.getStatus()).as(type.name()).isEqualTo(PendingActionStatus.COMPLETED);
        }
    }

    // ---- Unrest and monuments ----

    private GameEntity atTick(long tick) {
        return GameEntity.builder().id(UUID.randomUUID()).currentTick(tick).build();
    }

    private PlayerEntity withPopularity(int popularity) {
        return PlayerEntity.builder().id(UUID.randomUUID()).popularity(popularity).build();
    }

    @Test
    void withoutMonumentsPopularitySettlesAtFiftyFromAboveOnly() {
        PlayerEntity content = withPopularity(60);
        tickService.unrest(atTick(60), content, 0);
        assertThat(content.getPopularity()).isEqualTo(59);          // one point every 5 minutes above 50

        PlayerEntity unhappy = withPopularity(40);
        tickService.unrest(atTick(240), unhappy, 0);
        assertThat(unhappy.getPopularity()).isEqualTo(40);          // nothing lifts it
    }

    @Test
    void monumentsRaiseTheRestPointSoUnrestStartsHigher() {
        PlayerEntity player = withPopularity(60);
        tickService.unrest(atTick(60), player, 3);                  // rest point 65
        assertThat(player.getPopularity()).isEqualTo(60);

        PlayerEntity restless = withPopularity(70);
        tickService.unrest(atTick(60), restless, 3);
        assertThat(restless.getPopularity()).isEqualTo(69);
    }

    @Test
    void aboveSeventyFiveTheFastUnrestStillApplies() {
        PlayerEntity player = withPopularity(90);
        tickService.unrest(atTick(30), player, 5);                  // rest point capped at 75
        assertThat(player.getPopularity()).isEqualTo(89);
    }

    @Test
    void aboveOneHundredUnrestTakesOnePointNotTheExcess() {
        PlayerEntity worshipped = withPopularity(115);              // only possible with Imperial Cult
        tickService.unrest(atTick(30), worshipped, 0);
        assertThat(worshipped.getPopularity()).isEqualTo(114);
    }

    @Test
    void belowTheRestPointMonumentsPullPopularityBackUp() {
        PlayerEntity one = withPopularity(40);
        tickService.unrest(atTick(120), one, 1);                    // one monument: every 240 ticks
        assertThat(one.getPopularity()).isEqualTo(40);
        tickService.unrest(atTick(240), one, 1);
        assertThat(one.getPopularity()).isEqualTo(41);

        PlayerEntity five = withPopularity(40);
        tickService.unrest(atTick(48), five, 5);                    // five: every 48 ticks (4 minutes)
        assertThat(five.getPopularity()).isEqualTo(41);
    }

    @Test
    void atTheRestPointNothingMoves() {
        PlayerEntity player = withPopularity(60);
        tickService.unrest(atTick(240), player, 2);                 // rest point 60
        assertThat(player.getPopularity()).isEqualTo(60);
    }
}
