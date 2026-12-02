package com.xmas.game.engine.worldevent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.config.WorldEventProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.WorldEventType;
import com.xmas.game.engine.economy.YieldFactors;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerEspionageEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.entity.WorldEventEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerEspionageRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.WorldEventRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorldEventServiceTest {

    private final UUID gameId = UUID.randomUUID();
    private final Map<UUID, WorldEventEntity> events = new LinkedHashMap<>();
    private final Map<UUID, PlayerEntity> players = new LinkedHashMap<>();
    private final NewsService newsService = mock(NewsService.class);
    private final Map<UUID, PlayerEconomyEntity> economies = new LinkedHashMap<>();
    private final Map<UUID, PlayerMilitaryEntity> armies = new LinkedHashMap<>();
    private final Map<UUID, PlayerEspionageEntity> spies = new LinkedHashMap<>();
    private final WorldEventProperties properties = new WorldEventProperties();
    private double roll = 0.0;

    private GameEntity game;
    private PlayerEntity admin;
    private PlayerEntity usa;
    private PlayerEntity iran;
    private PlayerEntity india;
    private WorldEventService service;

    @BeforeEach
    void setUp() {
        game = GameEntity.builder().id(gameId).status(GameStatus.RUNNING).currentTick(100)
                .gameTime(Instant.parse("2026-12-24T18:00:00Z")).tickDurationMillis(5000).build();
        admin = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).admin(true).build();
        players.put(admin.getId(), admin);
        usa = nation(Nation.USA, 400_000, 60);
        iran = nation(Nation.IRAN, 50_000, 40);
        india = nation(Nation.INDIA, 200_000, 3);

        GameRepository gameRepository = mock(GameRepository.class);
        when(gameRepository.findById(gameId)).thenAnswer(i -> Optional.of(game));
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        when(playerRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(players.get(i.<UUID>getArgument(0))));
        when(playerRepository.findByGameId(gameId)).thenAnswer(i -> new ArrayList<>(players.values()));
        when(playerRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        WorldEventRepository eventRepository = mock(WorldEventRepository.class);
        when(eventRepository.save(any())).thenAnswer(i -> {
            WorldEventEntity e = i.getArgument(0);
            events.put(e.getId(), e);
            return e;
        });
        when(eventRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(events.get(i.<UUID>getArgument(0))));
        when(eventRepository.findByGameIdOrderByStartedTickDesc(gameId)).thenAnswer(i -> events.values().stream()
                .sorted(Comparator.comparingLong(WorldEventEntity::getStartedTick).reversed()).toList());

        PlayerEconomyRepository economyRepository = mock(PlayerEconomyRepository.class);
        when(economyRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(economies.get(i.<UUID>getArgument(0))));
        PlayerMilitaryRepository militaryRepository = mock(PlayerMilitaryRepository.class);
        when(militaryRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(armies.get(i.<UUID>getArgument(0))));
        PlayerEspionageRepository espionageRepository = mock(PlayerEspionageRepository.class);
        when(espionageRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(spies.get(i.<UUID>getArgument(0))));

        service = new WorldEventService(eventRepository, playerRepository, gameRepository, economyRepository,
                militaryRepository, espionageRepository, () -> roll, properties, newsService, headlines,
                mock(com.xmas.game.engine.research.ResearchModifierService.class));
    }

    /** Two real-world headlines for the tests: one mixed and timed, one a one-off fine. */
    private final HeadlineCatalog headlines = new HeadlineCatalog(java.util.List.of(
            HeadlineCatalog.parse(java.util.Map.of("key", "drought-and-chips", "title", "Drought and chips",
                    "theme", "Weather & climate", "headline", "A drought, but a chip glut.",
                    "effects", java.util.Map.of(
                            "yield", java.util.Map.of("farms", -0.10, "robotFactories", 0.05),
                            "price", java.util.Map.of("ARMY", 0.10),
                            "time", java.util.Map.of("research", -0.10)))),
            HeadlineCatalog.parse(java.util.Map.of("key", "global-fine", "title", "Global fine",
                    "theme", "Finance", "headline", "Regulators fine everyone.",
                    "effects", java.util.Map.of("popularity", -2, "cash", java.util.Map.of("amount", -10000))))));

    @Test
    void onlyTheAdminOfARunningGameStartsEvents() {
        assertThatThrownBy(() -> service.start(gameId, usa.getId(), WorldEventType.PANDEMIC, null, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("admin");

        game.setStatus(GameStatus.PAUSED);
        assertThatThrownBy(() -> service.start(gameId, admin.getId(), WorldEventType.PANDEMIC, null, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("running");
    }

    @Test
    void christmasTruceStopsStrikesAndDoublesParades() {
        service.start(gameId, admin.getId(), WorldEventType.CHRISTMAS_TRUCE, null, null);

        assertThat(service.forbids(game, ActionType.ATTACK)).contains("Not during the Christmas Truce (10 minutes left)");
        assertThat(service.forbids(game, ActionType.THERMONUCLEAR_STRIKE)).isPresent();
        assertThat(service.forbids(game, ActionType.HOLD_PARADE)).isEmpty();
        assertThat(service.boostFactor(usa)).isEqualTo(2.0);
        verify(newsService).record(eq(gameId), eq(NewsType.WORLD), eq(NewsVisibility.PUBLIC), isNull(), isNull(),
                contains("Christmas Truce"), any());

        game.setCurrentTick(220);
        assertThat(service.forbids(game, ActionType.ATTACK)).isEmpty();
        assertThat(service.boostFactor(usa)).isEqualTo(1.0);
    }

    @Test
    void marketCrashTakesCashAndCutsIncome() {
        service.start(gameId, admin.getId(), WorldEventType.MARKET_CRASH, null, null);

        assertThat(usa.getCash()).isEqualTo(360_000);
        assertThat(iran.getCash()).isEqualTo(45_000);
        assertThat(service.incomeFactor(game, usa.getId())).isEqualTo(0.75);
        assertThat(admin.getCash()).isZero();
    }

    @Test
    void santasGiftGoesToThePoorestUnlessANationIsNamed() {
        WorldEventEntity gift = service.start(gameId, admin.getId(), WorldEventType.SANTAS_GIFT, null, null);
        assertThat(gift.getTargetPlayerId()).isEqualTo(iran.getId());
        assertThat(iran.getCash()).isEqualTo(150_000);
        assertThat(gift.inForce(game.getCurrentTick())).isFalse();

        // A one-off: Santa can come again at once, this time to a named nation.
        service.start(gameId, admin.getId(), WorldEventType.SANTAS_GIFT, usa.getId(), null);
        assertThat(usa.getCash()).isEqualTo(500_000);
    }

    @Test
    void pandemicCostsPopularityAndBansParades() {
        service.start(gameId, admin.getId(), WorldEventType.PANDEMIC, null, null);

        assertThat(usa.getPopularity()).isEqualTo(55);
        assertThat(india.getPopularity()).isZero();
        assertThat(service.forbids(game, ActionType.HOLD_PARADE)).isPresent();
        assertThat(service.forbids(game, ActionType.ATTACK)).isEmpty();
    }

    @Test
    void anEventInForceCannotStartTwiceButCanBeEndedEarly() {
        WorldEventEntity truce = service.start(gameId, admin.getId(), WorldEventType.CHRISTMAS_TRUCE, null, null);
        assertThatThrownBy(() -> service.start(gameId, admin.getId(), WorldEventType.CHRISTMAS_TRUCE, null, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already under way");

        game.setCurrentTick(130);
        service.end(gameId, truce.getId(), admin.getId());
        assertThat(service.forbids(game, ActionType.ATTACK)).isEmpty();
        assertThatThrownBy(() -> service.end(gameId, truce.getId(), admin.getId()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already over");

        service.start(gameId, admin.getId(), WorldEventType.CHRISTMAS_TRUCE, null, null);
        assertThat(service.overview(gameId).events()).hasSize(2);
    }

    @Test
    void onlyTargetableEventsNameANation() {
        assertThatThrownBy(() -> service.start(gameId, admin.getId(), WorldEventType.PANDEMIC, usa.getId(), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("cannot name a nation");
        assertThatThrownBy(() -> service.start(gameId, admin.getId(), WorldEventType.SANTAS_GIFT, admin.getId(), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("standing nation");
    }

    @Test
    void theGameMasterPicksFiveTenOrFifteenMinutes() {
        WorldEventEntity truce = service.start(gameId, admin.getId(), WorldEventType.CHRISTMAS_TRUCE, null, 5);
        assertThat(truce.getEffectiveUntilTick()).isEqualTo(100 + 5 * 12);
        WorldEventEntity boom = service.start(gameId, admin.getId(), WorldEventType.ECONOMIC_BOOM, null, 15);
        assertThat(boom.getEffectiveUntilTick()).isEqualTo(100 + 15 * 12);
        WorldEventEntity crash = service.start(gameId, admin.getId(), WorldEventType.MARKET_CRASH, null, null);
        assertThat(crash.getEffectiveUntilTick()).isEqualTo(100 + 10 * 12);

        assertThatThrownBy(() -> service.start(gameId, admin.getId(), WorldEventType.PANDEMIC, null, 7))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("5, 10 or 15 minutes");
        assertThatThrownBy(() -> service.start(gameId, admin.getId(), WorldEventType.EARTHQUAKE, null, 5))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("no duration");
    }

    @Test
    void boomAndGoldRushRaiseIncomeAndStackWithACrash() {
        service.start(gameId, admin.getId(), WorldEventType.ECONOMIC_BOOM, null, null);
        service.start(gameId, admin.getId(), WorldEventType.GOLD_RUSH, iran.getId(), null);

        assertThat(service.incomeFactor(game, usa.getId())).isEqualTo(1.5);
        assertThat(service.incomeFactor(game, iran.getId())).isEqualTo(3.0);

        service.start(gameId, admin.getId(), WorldEventType.MARKET_CRASH, null, null);
        assertThat(service.incomeFactor(game, usa.getId())).isEqualTo(1.125);
    }

    @Test
    void aGoldRushWithoutANamedNationStrikesARandomOne() {
        roll = 0.99;
        WorldEventEntity rush = service.start(gameId, admin.getId(), WorldEventType.GOLD_RUSH, null, null);
        assertThat(rush.getTargetPlayerId()).isEqualTo(india.getId());
    }

    @Test
    void bansCoverTheirActionsAndNothingElse() {
        service.start(gameId, admin.getId(), WorldEventType.GREAT_BLIZZARD, null, null);
        service.start(gameId, admin.getId(), WorldEventType.INTERNET_BLACKOUT, null, null);
        service.start(gameId, admin.getId(), WorldEventType.STEEL_SHORTAGE, null, null);
        service.start(gameId, admin.getId(), WorldEventType.NUCLEAR_SUMMIT, null, null);
        service.start(gameId, admin.getId(), WorldEventType.BANK_HOLIDAY, null, null);

        assertThat(service.forbids(game, ActionType.SPACE_LAUNCH)).get().asString().contains("Great Blizzard");
        assertThat(service.forbids(game, ActionType.PERFORM_SABOTAGE)).get().asString().contains("Internet Blackout");
        assertThat(service.forbids(game, ActionType.GATHER_INTELLIGENCE)).isEmpty();
        assertThat(service.forbids(game, ActionType.RECRUIT_TANK)).get().asString().contains("Steel Shortage");
        assertThat(service.forbids(game, ActionType.THERMONUCLEAR_STRIKE)).get().asString().contains("Nuclear Summit");
        assertThat(service.forbids(game, ActionType.ATTACK)).isEmpty();
        assertThat(service.forbids(game, ActionType.SEND_MONEY)).get().asString().contains("Bank Holiday");
        assertThat(service.forbids(game, ActionType.BUILD_FARM)).isEmpty();

        assertThat(service.types()).filteredOn(t -> t.type() == WorldEventType.BANK_HOLIDAY).singleElement()
                .satisfies(t -> assertThat(t.forbids()).containsExactlyInAnyOrder(ActionType.SEND_MONEY, ActionType.PERFORM_HEIST));
    }

    @Test
    void anEarthquakeFlattensAQuarterOfEachKindOfBuilding() {
        economies.put(usa.getId(), PlayerEconomyEntity.builder().playerId(usa.getId())
                .farms(8).factories(7).robotFactories(2).banks(4).build());

        service.start(gameId, admin.getId(), WorldEventType.EARTHQUAKE, usa.getId(), null);

        PlayerEconomyEntity left = economies.get(usa.getId());
        assertThat(left.getFarms()).isEqualTo(6);
        assertThat(left.getFactories()).isEqualTo(6);
        assertThat(left.getRobotFactories()).isEqualTo(2);
        assertThat(left.getBanks()).isEqualTo(3);
        verify(newsService).record(eq(gameId), eq(NewsType.WORLD), eq(NewsVisibility.PUBLIC), isNull(), eq(usa.getId()),
                contains("2 farms, 1 factory and 1 bank"), any());
    }

    @Test
    void popularityEventsHitTheRightLeaders() {
        service.start(gameId, admin.getId(), WorldEventType.ROYAL_SCANDAL, null, null);
        assertThat(usa.getPopularity()).isEqualTo(45);   // the most popular leader

        service.start(gameId, admin.getId(), WorldEventType.CHRISTMAS_MIRACLE, null, null);
        assertThat(usa.getPopularity()).isEqualTo(55);
        assertThat(india.getPopularity()).isEqualTo(13);
    }

    @Test
    void aMutinyStrikesTheBiggestArmy() {
        armies.put(usa.getId(), PlayerMilitaryEntity.builder().playerId(usa.getId()).infantry(100).tanks(10).build());
        armies.put(iran.getId(), PlayerMilitaryEntity.builder().playerId(iran.getId()).infantry(400).tanks(3).specialOps(4).build());

        WorldEventEntity mutiny = service.start(gameId, admin.getId(), WorldEventType.MUTINY, null, null);

        assertThat(mutiny.getTargetPlayerId()).isEqualTo(iran.getId());
        assertThat(armies.get(iran.getId()).getInfantry()).isEqualTo(300);
        assertThat(armies.get(iran.getId()).getTanks()).isEqualTo(3);
        assertThat(armies.get(iran.getId()).getSpecialOps()).isEqualTo(3);
        assertThat(armies.get(usa.getId()).getInfantry()).isEqualTo(100);
    }

    @Test
    void robinHoodRobsTheRichestForThePoorest() {
        WorldEventEntity robbery = service.start(gameId, admin.getId(), WorldEventType.ROBIN_HOOD, null, null);

        assertThat(usa.getCash()).isEqualTo(320_000);
        assertThat(iran.getCash()).isEqualTo(130_000);
        assertThat(robbery.getTargetPlayerId()).isEqualTo(iran.getId());
        assertThatThrownBy(() -> service.start(gameId, admin.getId(), WorldEventType.ROBIN_HOOD, usa.getId(), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("cannot name a nation");
    }

    @Test
    void aSpyScandalUnmasksHalfOfEverySpyRing() {
        spies.put(usa.getId(), PlayerEspionageEntity.builder().playerId(usa.getId()).spies(9).counterIntel(4).build());
        spies.put(iran.getId(), PlayerEspionageEntity.builder().playerId(iran.getId()).spies(1).build());

        service.start(gameId, admin.getId(), WorldEventType.SPY_SCANDAL, null, null);

        assertThat(spies.get(usa.getId()).getSpies()).isEqualTo(5);
        assertThat(spies.get(usa.getId()).getCounterIntel()).isEqualTo(4);
        assertThat(spies.get(iran.getId()).getSpies()).isEqualTo(1);
    }

    @Test
    void minorEventsNudgeOneKindOfBuildingAndLastFifteenMinutesByDefault() {
        WorldEventEntity harvest = service.start(gameId, admin.getId(), WorldEventType.BUMPER_HARVEST, null, null);
        assertThat(harvest.getEffectiveUntilTick()).isEqualTo(100 + 15 * 12);
        service.start(gameId, admin.getId(), WorldEventType.HEATWAVE, null, 5);
        service.start(gameId, admin.getId(), WorldEventType.AI_BOOM, null, null);
        service.start(gameId, admin.getId(), WorldEventType.TECH_SELLOFF, null, null);

        YieldFactors factors = service.yieldFactors(game, usa.getId());
        assertThat(factors.farms()).isCloseTo(1.05 * 0.95, within(1e-9));
        assertThat(factors.factories()).isEqualTo(1.0);
        assertThat(factors.robotFactories()).isCloseTo(1.05, within(1e-9));
        assertThat(factors.banks()).isCloseTo(0.95, within(1e-9));
        assertThat(service.incomeFactor(game, usa.getId())).isEqualTo(1.0);

        game.setCurrentTick(100 + 5 * 12);   // the 5-minute heatwave is over
        assertThat(service.yieldFactors(game, usa.getId()).farms()).isCloseTo(1.05, within(1e-9));
    }

    @Test
    void theTycoonsAffairHitsOneNation() {
        WorldEventEntity affair = service.start(gameId, admin.getId(), WorldEventType.TYCOON_SPY_AFFAIR, iran.getId(), null);

        assertThat(affair.getTargetPlayerId()).isEqualTo(iran.getId());
        assertThat(iran.getPopularity()).isEqualTo(37);
        assertThat(service.yieldFactors(game, iran.getId()).robotFactories()).isCloseTo(0.95, within(1e-9));
        assertThat(service.yieldFactors(game, usa.getId())).isEqualTo(YieldFactors.NONE);
    }

    @Test
    void smallOneOffsAndBans() {
        service.start(gameId, admin.getId(), WorldEventType.REBATE_CHECKS, null, null);
        assertThat(usa.getCash()).isEqualTo(410_000);
        assertThat(admin.getCash()).isZero();

        service.start(gameId, admin.getId(), WorldEventType.VIRAL_MOMENT, india.getId(), null);
        service.start(gameId, admin.getId(), WorldEventType.GAFFE, usa.getId(), null);
        assertThat(india.getPopularity()).isEqualTo(6);
        assertThat(usa.getPopularity()).isEqualTo(57);

        service.start(gameId, admin.getId(), WorldEventType.AI_HOTLINE, null, null);
        service.start(gameId, admin.getId(), WorldEventType.EMAIL_OUTAGE, null, null);
        assertThat(service.forbids(game, ActionType.DECLARE_WAR)).get().asString().contains("AI Hotline");
        assertThat(service.forbids(game, ActionType.GATHER_INTELLIGENCE)).get().asString().contains("Email Outage");
        assertThat(service.forbids(game, ActionType.INFILTRATE_SPACE_PROGRAM)).get().asString().contains("Email Outage");
        assertThat(service.forbids(game, ActionType.ATTACK)).isEmpty();
    }

    @Test
    void everyTimedEventHasABannerAndADefaultDuration() {
        assertThat(service.types()).hasSize(WorldEventType.values().length - 1).allSatisfy(t -> {   // all but HEADLINE
            if (t.type().isTimed()) {
                assertThat(t.banner()).isNotBlank();
                assertThat(t.defaultMinutes()).isEqualTo(t.type().isMinor() ? 15 : 10);
            } else {
                assertThat(t.banner()).isNull();
                assertThat(t.defaultMinutes()).isZero();
            }
            assertThat(t.description()).isNotBlank();
        });
    }

    private PlayerEntity nation(Nation nation, long cash, int popularity) {
        PlayerEntity player = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).nation(nation)
                .cash(cash).popularity(popularity).build();
        players.put(player.getId(), player);
        return player;
    }

    @Test
    void aMixedHeadlineChangesYieldsPricesAndTimesWhileItLasts() {
        service.startHeadline(gameId, admin.getId(), "drought-and-chips", 5);

        YieldFactors yields = service.yieldFactors(game, usa.getId());
        assertThat(yields.farms()).isCloseTo(0.90, within(1e-9));
        assertThat(yields.robotFactories()).isCloseTo(1.05, within(1e-9));
        assertThat(service.priceFactor(game, com.xmas.game.actions.domain.ActionCategory.ARMY)).isCloseTo(1.10, within(1e-9));
        assertThat(service.priceFactor(game, com.xmas.game.actions.domain.ActionCategory.ECONOMY)).isEqualTo(1.0);
        assertThat(service.timeFactor(game, true)).isCloseTo(0.90, within(1e-9));
        assertThat(service.timeFactor(game, false)).isEqualTo(1.0);

        game.setCurrentTick(100 + 5 * properties.getTicksPerMinute());   // five minutes later
        assertThat(service.yieldFactors(game, usa.getId())).isEqualTo(YieldFactors.NONE);
    }

    @Test
    void aOneOffHeadlineHitsEveryNationAtOnceAndHasNoDuration() {
        assertThatThrownBy(() -> service.startHeadline(gameId, admin.getId(), "global-fine", 5))
                .hasMessageContaining("happens at once");

        service.startHeadline(gameId, admin.getId(), "global-fine", null);

        assertThat(usa.getCash()).isEqualTo(390_000);
        assertThat(usa.getPopularity()).isEqualTo(58);
        assertThat(iran.getPopularity()).isEqualTo(38);
    }

    @Test
    void theStrengthScalesEveryHeadlineEffect() {
        properties.setHeadlineStrength(0.5);
        service.startHeadline(gameId, admin.getId(), "drought-and-chips", 10);

        assertThat(service.yieldFactors(game, usa.getId()).farms()).isCloseTo(0.95, within(1e-9));
        assertThat(service.headlines().get(0).summary(0.5)).isEqualTo(
                "Farms −5% · Robot factories +3% · Army 5% dearer · Research 5% faster");
    }

    @Test
    void headlinesAreNotListedWithTheClassicEventsAndCantStartWithoutAKey() {
        assertThat(service.types()).noneMatch(t -> t.type() == WorldEventType.HEADLINE);
        assertThatThrownBy(() -> service.start(gameId, admin.getId(), WorldEventType.HEADLINE, null, 5))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.startHeadline(gameId, admin.getId(), "nope", 5))
                .hasMessageContaining("No headline");
    }
}
