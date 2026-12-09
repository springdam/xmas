package com.xmas.game.engine.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.config.PalaceProperties;
import com.xmas.game.engine.config.ResearchProperties;
import com.xmas.game.engine.config.ScoreProperties;
import com.xmas.game.engine.entity.AllianceMemberEntity;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEspionageEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.entity.PlayerResearchEntity;
import com.xmas.game.engine.entity.PlayerSpacePartEntity;
import com.xmas.game.engine.entity.PlayerSpecialWeaponsEntity;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.repository.AllianceMemberRepository;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerEspionageRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerResearchRepository;
import com.xmas.game.engine.repository.PlayerSpacePartRepository;
import com.xmas.game.engine.repository.PlayerSpecialWeaponsRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ScoreServiceTest {

    private final UUID id = UUID.randomUUID();
    private final PalaceService palaceService = mock(PalaceService.class);
    private final ActionDefinitionCatalog catalog = mock(ActionDefinitionCatalog.class);
    private final PlayerEconomyRepository economy = mock(PlayerEconomyRepository.class);
    private final PlayerMilitaryRepository military = mock(PlayerMilitaryRepository.class);
    private final PlayerSpecialWeaponsRepository weapons = mock(PlayerSpecialWeaponsRepository.class);
    private final PlayerEspionageRepository espionage = mock(PlayerEspionageRepository.class);
    private final PlayerResearchRepository research = mock(PlayerResearchRepository.class);
    private final PlayerSpacePartRepository space = mock(PlayerSpacePartRepository.class);
    private final ResearchProperties researchProperties = new ResearchProperties();
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final GameRepository games = mock(GameRepository.class);
    private final AllianceMemberRepository members = mock(AllianceMemberRepository.class);
    private final ScoreService service = new ScoreService(palaceService, new PalaceProperties(), researchProperties,
            catalog, economy, military, weapons, espionage, research, space, new ScoreProperties(), players, games,
            members);

    /** Round prices so each part of the score is easy to read. */
    private static final Map<ActionType, Long> PRICES = Map.ofEntries(
            Map.entry(ActionType.RECRUIT_INFANTRY, 1_000L),
            Map.entry(ActionType.RECRUIT_TANK, 10_000L),
            Map.entry(ActionType.BUILD_NUCLEAR_SUB, 500_000L),
            Map.entry(ActionType.BUILD_NUKE, 100_000L),
            Map.entry(ActionType.BUILD_ESPIONAGE_SATELLITE, 200_000L),
            Map.entry(ActionType.BUILD_FARM, 5_000L),
            Map.entry(ActionType.BUILD_BANK, 20_000L),
            Map.entry(ActionType.BUILD_MONUMENT, 40_000L),
            Map.entry(ActionType.RECLAIM_LAND, 50_000L),
            Map.entry(ActionType.SPACE_LAUNCH_TOWER, 300_000L),
            Map.entry(ActionType.SPACE_ENGINES, 400_000L),
            Map.entry(ActionType.HIRE_SPIES, 6_000L),
            Map.entry(ActionType.HIRE_COUNTER_INTEL, 3_000L));

    @BeforeEach
    void prices() {
        when(catalog.getDefinition(any())).thenAnswer(call -> {
            ActionType type = call.getArgument(0);
            if (type == ActionType.RESEARCH_ADVANCED_FARMING) {
                return ActionDefinition.builder().actionType(type).costCash(100_000L)
                        .levelCosts(List.of(100_000L, 200_000L, 400_000L)).maxLevel(3).build();
            }
            if (type == ActionType.RESEARCH_CRYPTOGRAPHY) {
                return ActionDefinition.builder().actionType(type).costCash(80_000L).maxLevel(1).build();
            }
            if (!PRICES.containsKey(type)) {
                throw new BadRequestException("Action not available: " + type);
            }
            return ActionDefinition.builder().actionType(type).costCash(PRICES.get(type)).build();
        });
        researchProperties.setResearchLabPrices(List.of(75_000L, 150_000L, 300_000L));
        when(research.findByPlayerId(id)).thenReturn(List.of());
        when(space.findByPlayerId(id)).thenReturn(List.of());
    }

    @Test
    void aNewNationScoresNothing() {
        assertThat(service.score(id)).isZero();
    }

    @Test
    void thePalaceCountsTwoAndAHalfTimesItsValue() {
        when(palaceService.value(id)).thenReturn(70_000L);

        assertThat(service.breakdown(id).palace()).isEqualTo(175_000L);
        assertThat(service.score(id)).isEqualTo(175_000L);
    }

    @Test
    void everyCompletedResearchLevelCountsAtItsPrice() {
        when(research.findByPlayerId(id)).thenReturn(List.of(
                tech(ActionType.RESEARCH_ADVANCED_FARMING, 2), tech(ActionType.RESEARCH_CRYPTOGRAPHY, 1)));

        // Farming levels 1 and 2 ($100k + $200k), cryptography once ($80k).
        assertThat(service.breakdown(id).research()).isEqualTo(380_000L);
    }

    @Test
    void theArmyCountsEveryUnitTypeIncludingSubsWarheadsAndSatellites() {
        when(military.findById(id)).thenReturn(Optional.of(PlayerMilitaryEntity.builder()
                .playerId(id).infantry(10).tanks(2).nuclearSubs(1).build()));
        when(weapons.findById(id)).thenReturn(Optional.of(PlayerSpecialWeaponsEntity.builder()
                .playerId(id).nukes(2).espionageSatellites(1).build()));

        // 10 x $1k + 2 x $10k + one $500k sub + 2 x $100k warheads + one $200k satellite.
        assertThat(service.breakdown(id).army()).isEqualTo(930_000L);
    }

    @Test
    void buildingsLabsAndLandGainedCount() {
        when(economy.findById(id)).thenReturn(Optional.of(PlayerEconomyEntity.builder().playerId(id)
                .farms(4).banks(1).monuments(1).researchLabs(3).landReclaimed(2).landChange(1).build()));

        ScoreService.Breakdown score = service.breakdown(id);

        // 4 x $5k farms + a $20k bank + a $40k monument; the first lab came free, the 2nd and 3rd cost $75k + $150k.
        assertThat(score.buildings()).isEqualTo(305_000L);
        // Two plots reclaimed and one won in battle, at $50k a plot.
        assertThat(score.land()).isEqualTo(150_000L);
    }

    @Test
    void landLostInBattleNeverScoresBelowZero() {
        when(economy.findById(id)).thenReturn(Optional.of(PlayerEconomyEntity.builder().playerId(id)
                .landReclaimed(1).landChange(-3).build()));

        assertThat(service.breakdown(id).land()).isZero();
    }

    @Test
    void marsPartsSpiesAndPoliceCount() {
        when(space.findByPlayerId(id)).thenReturn(List.of(part(ActionType.SPACE_LAUNCH_TOWER),
                part(ActionType.SPACE_ENGINES)));
        when(espionage.findById(id)).thenReturn(Optional.of(PlayerEspionageEntity.builder()
                .playerId(id).spies(5).counterIntel(10).build()));

        ScoreService.Breakdown score = service.breakdown(id);

        assertThat(score.space()).isEqualTo(700_000L);
        assertThat(score.intelligence()).isEqualTo(60_000L);
        assertThat(score.total()).isEqualTo(760_000L);
    }

    @Test
    void theMarsWinnerAndItsAlliesGetAMillionButNotOtherNations() {
        UUID gameId = UUID.randomUUID();
        UUID winner = UUID.randomUUID();
        UUID ally = UUID.randomUUID();
        UUID rival = UUID.randomUUID();
        UUID loner = UUID.randomUUID();
        UUID alliance = UUID.randomUUID();
        for (UUID player : List.of(id, winner, ally, rival, loner)) {
            when(players.findById(player)).thenReturn(Optional.of(
                    PlayerEntity.builder().id(player).gameId(gameId).build()));
            when(space.findByPlayerId(player)).thenReturn(List.of());
            when(research.findByPlayerId(player)).thenReturn(List.of());
        }
        GameEntity game = GameEntity.builder().id(gameId).build();
        when(games.findById(gameId)).thenReturn(Optional.of(game));
        when(members.findByPlayerId(winner)).thenReturn(Optional.of(member(winner, alliance)));
        when(members.findByPlayerId(ally)).thenReturn(Optional.of(member(ally, alliance)));
        when(members.findByPlayerId(rival)).thenReturn(Optional.of(member(rival, UUID.randomUUID())));

        assertThat(service.breakdown(winner).marsVictory()).as("undecided game").isZero();

        game.setWinnerPlayerId(winner);
        assertThat(service.breakdown(winner).marsVictory()).isEqualTo(1_000_000L);
        assertThat(service.breakdown(ally).marsVictory()).isEqualTo(1_000_000L);
        assertThat(service.breakdown(rival).marsVictory()).isZero();
        assertThat(service.breakdown(loner).marsVictory()).isZero();
    }

    @Test
    void aMarsWinnerOutsideAnyAllianceStillGetsTheBonusAlone() {
        UUID gameId = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        for (UUID player : List.of(id, other)) {
            when(players.findById(player)).thenReturn(Optional.of(
                    PlayerEntity.builder().id(player).gameId(gameId).build()));
            when(space.findByPlayerId(player)).thenReturn(List.of());
            when(research.findByPlayerId(player)).thenReturn(List.of());
        }
        when(games.findById(gameId)).thenReturn(Optional.of(GameEntity.builder().id(gameId).winnerPlayerId(id).build()));

        assertThat(service.score(id)).isEqualTo(1_000_000L);
        assertThat(service.score(other)).isZero();
    }

    @Test
    void beingInAnAllianceOfTwoOrMoreIsWorthHalfAMillion() {
        UUID alliance = UUID.randomUUID();
        AllianceMemberEntity me = member(id, alliance);
        when(members.findByPlayerId(id)).thenReturn(Optional.of(me));
        when(members.findByAllianceId(alliance)).thenReturn(List.of(me));

        assertThat(service.breakdown(id).alliance()).as("a founder alone").isZero();

        when(members.findByAllianceId(alliance)).thenReturn(List.of(me, member(UUID.randomUUID(), alliance)));
        assertThat(service.breakdown(id).alliance()).isEqualTo(500_000L);
        assertThat(service.score(id)).isEqualTo(500_000L);
    }

    @Test
    void everyNationBroughtDownIsWorthAMillion() {
        UUID gameId = UUID.randomUUID();
        when(players.findById(id)).thenReturn(Optional.of(PlayerEntity.builder().id(id).gameId(gameId).defeats(2).build()));
        when(games.findById(gameId)).thenReturn(Optional.of(GameEntity.builder().id(gameId).build()));

        assertThat(service.breakdown(id).defeats()).isEqualTo(2_000_000L);
        assertThat(service.score(id)).isEqualTo(2_000_000L);
    }

    @Test
    void anAssetWhoseActionIsMissingFromTheCatalogAddsNothing() {
        when(military.findById(id)).thenReturn(Optional.of(PlayerMilitaryEntity.builder()
                .playerId(id).stealthBombers(3).build()));

        assertThat(service.breakdown(id).army()).isZero();
    }

    private PlayerResearchEntity tech(ActionType type, int level) {
        return PlayerResearchEntity.builder().id(UUID.randomUUID()).playerId(id).researchType(type).level(level).build();
    }

    private AllianceMemberEntity member(UUID player, UUID alliance) {
        return AllianceMemberEntity.builder().id(UUID.randomUUID()).playerId(player).allianceId(alliance).build();
    }

    private PlayerSpacePartEntity part(ActionType type) {
        return PlayerSpacePartEntity.builder().id(UUID.randomUUID()).playerId(id).part(type).build();
    }
}
