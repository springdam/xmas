package com.xmas.game.engine.diplomacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.config.ActionProperties;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.domain.RelationStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerRelationEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRelationRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.newsfeed.service.NewsService;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.un.UnService;
import com.xmas.game.engine.worldevent.WorldEventService;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JpaDiplomacyResolverTest {

    private final UUID gameId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();
    private final UUID targetId = UUID.randomUUID();

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final PlayerRelationRepository relationRepository = mock(PlayerRelationRepository.class);
    private final ResearchModifierService modifiers = mock(ResearchModifierService.class);
    private final PalaceService palace = mock(PalaceService.class);

    private PlayerEntity actor;
    private PlayerEntity target;
    private GameEntity game;
    private JpaDiplomacyResolver resolver;
    private final Map<UUID, Map<ActionType, Integer>> levels = new HashMap<>();

    /** Research kept in memory, like the engine's JPA gateway keeps it in the database. */
    private final ResearchGateway research = new ResearchGateway() {
        @Override
        public int level(UUID playerId, ActionType tech) {
            return levels.getOrDefault(playerId, Map.of()).getOrDefault(tech, 0);
        }

        @Override
        public void advanceResearch(UUID playerId, ActionType tech) {
            levels.computeIfAbsent(playerId, p -> new EnumMap<>(ActionType.class)).merge(tech, 1, Integer::sum);
        }
    };

    @BeforeEach
    void setUp() {
        actor = PlayerEntity.builder().id(actorId).gameId(gameId).nation(Nation.RUSSIA)
                .popularity(50).cash(1_000_000).build();
        target = PlayerEntity.builder().id(targetId).gameId(gameId).nation(Nation.DENMARK)
                .popularity(50).cash(0).build();
        when(playerRepository.findById(actorId)).thenReturn(Optional.of(actor));
        when(playerRepository.findById(targetId)).thenReturn(Optional.of(target));

        game = GameEntity.builder().id(gameId).currentTick(100).tickDurationMillis(5000)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).build();
        GameRepository gameRepository = mock(GameRepository.class);
        when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
        when(modifiers.paradePraiseDecay(any(), anyDouble())).thenAnswer(inv -> inv.getArgument(1));

        PopularityProperties properties = new PopularityProperties();
        UnService unService = mock(UnService.class);
        when(unService.boostFactor(any())).thenReturn(1.0);
        WorldEventService worldEventService = mock(WorldEventService.class);
        when(worldEventService.boostFactor(any())).thenReturn(1.0);
        ActionProperties actions = new ActionProperties();
        ActionProperties.Definition cryptography = new ActionProperties.Definition();
        cryptography.setCostCash(100_000);
        cryptography.setMaxLevel(2);
        actions.getDefinitions().put(ActionType.RESEARCH_CRYPTOGRAPHY, cryptography);
        ActionDefinitionCatalog catalog = new ActionDefinitionCatalog(actions);
        catalog.reload();
        resolver = new JpaDiplomacyResolver(playerRepository, relationRepository, gameRepository,
                properties, mock(NewsService.class), new PopularityBoostService(properties, modifiers, unService, worldEventService), palace,
                research, catalog, modifiers);
    }

    @Test
    void gainsStopAtOneHundredWithoutImperialCult() {
        actor.setPopularity(97);

        resolver.holdFeast(actorId);   // +6

        assertThat(actor.getPopularity()).isEqualTo(100);
    }

    @Test
    void imperialCultLetsGainsRiseToTheHigherCeiling() {
        when(modifiers.popularityCapBonus(actorId)).thenReturn(20);
        actor.setPopularity(97);

        resolver.holdFeast(actorId);   // +6: past 100
        assertThat(actor.getPopularity()).isEqualTo(103);

        actor.setPopularity(117);
        actor.setLastFeastTick(null);
        resolver.holdFeast(actorId);   // +6: stops at 120
        assertThat(actor.getPopularity()).isEqualTo(120);
    }

    @Test
    void praiseRespectsTheCeilingOfTheLeaderPraisedNotThePraiser() {
        when(modifiers.popularityCapBonus(actorId)).thenReturn(20);
        target.setPopularity(99);

        resolver.praiseLeader(actorId, targetId);   // the target has no Imperial Cult

        assertThat(target.getPopularity()).isEqualTo(100);
    }

    @Test
    void smallGift_transfersCashButEarnsNoPopularity() {
        resolver.sendMoney(actorId, targetId, 1);

        assertThat(target.getCash()).isEqualTo(1);
        assertThat(actor.getPopularity()).isEqualTo(50);
        assertThat(actor.getPopularityBoostCount()).isZero();
    }

    @Test
    void largeGifts_earnDiminishingPopularity() {
        resolver.sendMoney(actorId, targetId, 50_000);
        resolver.sendMoney(actorId, targetId, 50_000);
        resolver.sendMoney(actorId, targetId, 50_000);

        // +3, then +3*0.6 = +2, then +3*0.36 = +1
        assertThat(actor.getPopularity()).isEqualTo(56);
        assertThat(actor.getPopularityBoostCount()).isEqualTo(3);
    }

    @Test
    void aNationMaySendAtMost150kOnceEveryTenMinutes() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> resolver.assertCanSendMoney(actorId, 150_001))
                .hasMessage("You can send at most $150,000 at a time");
        resolver.assertCanSendMoney(actorId, 150_000);   // never sent anything

        resolver.sendMoney(actorId, targetId, 150_000);

        assertThat(actor.getLastSendMoneyTick()).isEqualTo(100);
        game.setCurrentTick(219);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> resolver.assertCanSendMoney(actorId, 10_000))
                .hasMessageContaining("send money again in 0m 05s");
        game.setCurrentTick(220);
        resolver.assertCanSendMoney(actorId, 10_000);   // 10 minutes later
    }

    @Test
    void transferTechnology_raisesTheTargetOneLevelAndTheGiverKeepsIt() {
        research.advanceResearch(actorId, ActionType.RESEARCH_CRYPTOGRAPHY);
        research.advanceResearch(actorId, ActionType.RESEARCH_CRYPTOGRAPHY);

        resolver.transferTechnology(actorId, targetId, ActionType.RESEARCH_CRYPTOGRAPHY, false);

        assertThat(research.level(targetId, ActionType.RESEARCH_CRYPTOGRAPHY)).isEqualTo(1);
        assertThat(research.level(actorId, ActionType.RESEARCH_CRYPTOGRAPHY)).isEqualTo(2);
    }

    @Test
    void transferTechnology_isWastedWhenTheTargetCaughtUpMeanwhile() {
        research.advanceResearch(actorId, ActionType.RESEARCH_CRYPTOGRAPHY);
        research.advanceResearch(targetId, ActionType.RESEARCH_CRYPTOGRAPHY);

        resolver.transferTechnology(actorId, targetId, ActionType.RESEARCH_CRYPTOGRAPHY, false);

        assertThat(research.level(targetId, ActionType.RESEARCH_CRYPTOGRAPHY)).isEqualTo(1);
    }

    @Test
    void transferTechnology_neverGoesPastTheTopLevel() {
        for (int i = 0; i < 3; i++) {
            research.advanceResearch(actorId, ActionType.RESEARCH_CRYPTOGRAPHY);   // beyond max, e.g. via an old save
        }
        research.advanceResearch(targetId, ActionType.RESEARCH_CRYPTOGRAPHY);
        research.advanceResearch(targetId, ActionType.RESEARCH_CRYPTOGRAPHY);

        resolver.transferTechnology(actorId, targetId, ActionType.RESEARCH_CRYPTOGRAPHY, false);

        assertThat(research.level(targetId, ActionType.RESEARCH_CRYPTOGRAPHY)).isEqualTo(2);
    }

    /** The two nations' relation, kept in memory by the mocked repository. */
    private PlayerRelationEntity relationInMemory() {
        UUID low = actorId.compareTo(targetId) <= 0 ? actorId : targetId;
        UUID high = low == actorId ? targetId : actorId;
        PlayerRelationEntity relation = PlayerRelationEntity.builder().id(UUID.randomUUID())
                .playerLow(low).playerHigh(high).status(RelationStatus.PEACE).updatedAt(Instant.now()).build();
        when(relationRepository.findByPlayerLowAndPlayerHigh(low, high)).thenReturn(Optional.of(relation));
        when(palace.longWar(any(), any())).thenReturn(true);   // as if the war had lasted 10 minutes
        return relation;
    }

    @Test
    void defconIsPostureOnly() {
        assertThat(resolver.defcon(actorId)).isEqualTo(5);

        resolver.setDefcon(actorId, 2);

        assertThat(resolver.defcon(actorId)).isEqualTo(2);
        assertThat(actor.getPopularity()).isEqualTo(50);
        assertThat(actor.getCash()).isEqualTo(1_000_000);   // the fee is the handler's; the level itself costs nothing
    }

    @Test
    void peaceAfterAWarNeverFoughtEarnsNothing() {
        relationInMemory();

        resolver.declareWar(actorId, targetId);
        resolver.declarePeace(targetId, actorId);

        assertThat(actor.getPopularity()).isEqualTo(47);    // war costs the declarer 3
        assertThat(target.getPopularity()).isEqualTo(50);   // no dividend: nobody fought
        org.mockito.Mockito.verify(palace, org.mockito.Mockito.never()).award(any(), any());
    }

    @Test
    void peaceAfterAFoughtWarPaysTheDividendAndThePalaceAward() {
        PlayerRelationEntity relation = relationInMemory();

        resolver.declareWar(actorId, targetId);
        relation.setBattleFought(true);   // what a battle or strike between them records
        resolver.declarePeace(targetId, actorId);

        assertThat(target.getPopularity()).isEqualTo(51);
        org.mockito.Mockito.verify(palace).award(org.mockito.ArgumentMatchers.eq(targetId), any());

        // A new war starts unfought: the next peace earns nothing until they fight again.
        resolver.declareWar(actorId, targetId);
        assertThat(relation.isBattleFought()).isFalse();
    }

    @Test
    void atWar_onlyWhenTheirRelationIsWar() {
        UUID low = actorId.compareTo(targetId) <= 0 ? actorId : targetId;
        UUID high = low == actorId ? targetId : actorId;
        assertThat(resolver.atWar(actorId, targetId)).isFalse();

        when(relationRepository.findByPlayerLowAndPlayerHigh(low, high)).thenReturn(Optional.of(
                PlayerRelationEntity.builder().playerLow(low).playerHigh(high).status(RelationStatus.WAR).build()));
        assertThat(resolver.atWar(actorId, targetId)).isTrue();
        assertThat(resolver.atWar(targetId, actorId)).isTrue();

        when(relationRepository.findByPlayerLowAndPlayerHigh(low, high)).thenReturn(Optional.of(
                PlayerRelationEntity.builder().playerLow(low).playerHigh(high).status(RelationStatus.PEACE).build()));
        assertThat(resolver.atWar(actorId, targetId)).isFalse();
    }

    @Test
    void aParadeStartsTheCooldown() {
        assertThatCode(() -> resolver.assertCanHoldParade(actorId)).doesNotThrowAnyException();
        resolver.holdParade(actorId);

        assertThat(actor.getPopularity()).isEqualTo(58);
        assertThat(actor.getLastParadeTick()).isEqualTo(100);
        // 36-tick cooldown at 5s a tick: 3 minutes until the next one
        assertThatThrownBy(() -> resolver.assertCanHoldParade(actorId))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("The next parade is possible in 3m 00s");

        game.setCurrentTick(136);
        assertThatCode(() -> resolver.assertCanHoldParade(actorId)).doesNotThrowAnyException();
    }

    @Test
    void tiredCrowdsRefuseAParadeThatWouldGainNothing() {
        actor.setPopularityBoostCount(6);   // 8 x 0.6^6 = 0.37 rounds to +0

        assertThatThrownBy(() -> resolver.assertCanHoldParade(actorId))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("crowds are tired");

        actor.setPopularityBoostCount(5);   // 8 x 0.6^5 = 0.62 rounds to +1
        assertThatCode(() -> resolver.assertCanHoldParade(actorId)).doesNotThrowAnyException();
    }

    @Test
    void afterThreeParadesOnlyAnElectionAllowsAnother() {
        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> resolver.assertCanHoldParade(actorId)).doesNotThrowAnyException();
            resolver.holdParade(actorId);
            game.setCurrentTick(game.getCurrentTick() + 36);   // past the cooldown
        }
        actor.setPopularityBoostCount(0);   // keep the crowds keen: only the election rule may stop this one

        assertThat(actor.getParadesSinceElection()).isEqualTo(3);
        assertThatThrownBy(() -> resolver.assertCanHoldParade(actorId))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("You have held 3 parades since your last election: hold an election first");

        resolver.holdElection(actorId);

        assertThat(actor.getParadesSinceElection()).isZero();
        assertThatCode(() -> resolver.assertCanHoldParade(actorId)).doesNotThrowAnyException();
    }

    @Test
    void aLeaderMayPraiseOnceEveryTenMinutesWhoeverTheyPraise() {
        resolver.assertCanPraise(actorId);   // never praised anyone
        resolver.praiseLeader(actorId, targetId);

        assertThat(actor.getLastPraiseTick()).isEqualTo(100);
        game.setCurrentTick(219);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> resolver.assertCanPraise(actorId))
                .hasMessageContaining("praise a leader again in 0m 05s");
        game.setCurrentTick(220);
        resolver.assertCanPraise(actorId);   // 10 minutes later
    }

    @Test
    void aFeastCostsTheMinimumPlusAShareOfTheTreasury() {
        assertThat(resolver.feastCost(actorId, 20_000)).isEqualTo(70_000);   // $20k + 5% of $1M
        actor.setCash(0);
        assertThat(resolver.feastCost(actorId, 20_000)).isEqualTo(20_000);   // the poor pay the minimum
    }

    @Test
    void aFeastLiftsPopularityThenWaitsForItsCooldown() {
        resolver.assertCanHoldFeast(actorId);   // never held one
        resolver.holdFeast(actorId);

        assertThat(actor.getPopularity()).isEqualTo(56);
        assertThat(actor.getLastFeastTick()).isEqualTo(100);
        game.setCurrentTick(219);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> resolver.assertCanHoldFeast(actorId))
                .hasMessageContaining("next feast is possible in 0m 05s");
        game.setCurrentTick(220);
        resolver.assertCanHoldFeast(actorId);   // 10 minutes later
    }
}
