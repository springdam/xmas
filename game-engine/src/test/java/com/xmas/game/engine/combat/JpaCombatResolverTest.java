package com.xmas.game.engine.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.combat.config.CombatProperties;
import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.combat.service.CombatCalculator;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.economy.IncomeService;
import com.xmas.game.engine.config.WarProperties;
import com.xmas.game.engine.config.NationProperties;
import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.economy.BuildingDamageService;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.newsfeed.service.NewsService;
import com.xmas.game.engine.palace.PalaceService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JpaCombatResolverTest {

    @Test
    void aSeizedPlotTakesAnEconomyBuildingFirstAndOnlyThenANukeDefenceBattery() {
        PlayerMilitaryEntity military = PlayerMilitaryEntity.builder().airDefenseBatteries(2).build();
        PlayerEconomyEntity withFarms = PlayerEconomyEntity.builder().farms(3).build();

        // 3 farms + 2 batteries on 4 plots: the plot taken had a farm on it.
        assertThat(JpaCombatResolver.clearPlot(withFarms, military, 4)).isEqualTo("farm");
        assertThat(military.getAirDefenseBatteries()).isEqualTo(2);

        PlayerEconomyEntity bare = PlayerEconomyEntity.builder().researchLabs(1).build();
        // A lab and 2 batteries on 2 plots: never the lab, so a battery.
        assertThat(JpaCombatResolver.clearPlot(bare, military, 2)).isEqualTo("nuke defence battery");
        assertThat(military.getAirDefenseBatteries()).isEqualTo(1);
        assertThat(bare.getResearchLabs()).isEqualTo(1);

        // Land to spare: nothing on the plot.
        assertThat(JpaCombatResolver.clearPlot(bare, military, 5)).isNull();
    }

    private final UUID gameId = UUID.randomUUID();
    private final UUID attackerId = UUID.randomUUID();
    private final UUID defenderId = UUID.randomUUID();

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final PlayerMilitaryRepository militaryRepository = mock(PlayerMilitaryRepository.class);
    private final PlayerEconomyRepository economyRepository = mock(PlayerEconomyRepository.class);
    private final NewsService newsService = mock(NewsService.class);
    private final PlayerEconomyEntity defenderEco = PlayerEconomyEntity.builder()
            .playerId(defenderId).farms(5).factories(5).robotFactories(5).banks(5).build();

    private final PlayerEconomyEntity attackerEco = PlayerEconomyEntity.builder().playerId(attackerId).build();
    private final IncomeService income = mock(IncomeService.class);
    private PopularityProperties popularityProperties = new PopularityProperties();
    private double propagandaMultiplier = 1.0;

    private final PlayerEntity attacker = PlayerEntity.builder()
            .id(attackerId).gameId(gameId).nation(Nation.USA).popularity(50).build();
    private final PlayerEntity defender = PlayerEntity.builder()
            .id(defenderId).gameId(gameId).nation(Nation.DENMARK).popularity(50).build();

    /** A resolver whose dice always come up {@code roll}; the attacker fields {@code infantry}, the defender nothing. */
    private JpaCombatResolver resolver(double roll, int infantry) {
        return resolver(roll, infantry, 0, 0.99);
    }

    /** As above, with a defending army and the roll each building makes against destruction. */
    private JpaCombatResolver resolver(double roll, int infantry, int defenderInfantry, double buildingRoll) {
        RandomSource random = () -> roll;
        when(economyRepository.findById(defenderId)).thenReturn(Optional.of(defenderEco));
        when(economyRepository.findById(attackerId)).thenReturn(Optional.of(attackerEco));
        when(income.perTick(any(), any(), anyInt())).thenReturn(5_000L);
        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(militaryRepository.findById(attackerId)).thenReturn(Optional.of(PlayerMilitaryEntity.builder()
                .playerId(attackerId).infantry(infantry).build()));
        when(militaryRepository.findById(defenderId)).thenReturn(Optional.of(PlayerMilitaryEntity.builder()
                .playerId(defenderId).infantry(defenderInfantry).build()));

        GameRepository gameRepository = mock(GameRepository.class);
        when(gameRepository.findById(gameId)).thenReturn(Optional.empty());
        ResearchModifierService modifiers = mock(ResearchModifierService.class);
        when(modifiers.combatMultiplier(any())).thenReturn(1.0);
        when(modifiers.combatDefenseMultiplier(any())).thenReturn(1.0);
        when(modifiers.popularityDamageMultiplier(any())).thenReturn(propagandaMultiplier);

        return new JpaCombatResolver(playerRepository, militaryRepository, gameRepository,
                new CombatCalculator(new CombatProperties(), random), modifiers,
                popularityProperties,
                newsService, economyRepository,
                new BuildingDamageService(new EconomyProperties(), () -> buildingRoll), new EconomyProperties(),
                mock(PalaceService.class), income, new NationProperties(), new WarProperties(), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class));
    }

    @Test
    void aWinDestroyingThirtyPercentTakesAPlotOfLand() {
        // No defenders: the attacker holds all the power, and a roll of 0 wins with 1.0 x 0.6 x 0.5 = 30% destroyed.
        resolver(0.0, 50).resolveAttack(attackerId, defenderId, 100);

        assertThat(defenderEco.getLandChange()).isEqualTo(-1);
        assertThat(attackerEco.getLandChange()).isEqualTo(1);
    }

    @Test
    void landChangesHandsWhateverEitherSideAlreadyHas() {
        defenderEco.setLandChange(-25);   // down to 15 plots: once below the old floor of 30
        attackerEco.setLandChange(30);    // up to 70 plots: once above the old ceiling of 50

        resolver(0.0, 50).resolveAttack(attackerId, defenderId, 100);

        assertThat(defenderEco.getLandChange()).isEqualTo(-26);
        assertThat(attackerEco.getLandChange()).isEqualTo(31);
    }

    @Test
    void aNationWithNoLandLeftHasNoneToLose() {
        defenderEco.setLandChange(-40);   // 40 - 40 = no plots at all

        resolver(0.0, 50).resolveAttack(attackerId, defenderId, 100);

        assertThat(defenderEco.getLandChange()).isEqualTo(-40);
        assertThat(attackerEco.getLandChange()).isZero();
    }

    @Test
    void everyLostBattleCostsAtLeastFivePopularity_howeverOftenTheDefenderHasLost() {
        JpaCombatResolver resolver = resolver(0.5, 50);

        for (int battle = 1; battle <= 5; battle++) {
            resolver.resolveAttack(attackerId, defenderId, 100);
            assertThat(defender.getPopularity()).isEqualTo(50 - 5 * battle);   // war strain no longer softens it
        }
        assertThat(defender.getWarStrain()).isEqualTo(5);
    }

    @Test
    void propagandaMinistryCannotPushALostBattleUnderFivePopularity() {
        propagandaMultiplier = 0.4;   // level 3
        JpaCombatResolver resolver = resolver(0.5, 50);

        resolver.resolveAttack(attackerId, defenderId, 100);

        assertThat(defender.getPopularity()).isEqualTo(45);
    }

    @Test
    void aLargerPenaltyThanTheMinimumIsKept() {
        PopularityProperties popularity = new PopularityProperties();
        popularity.setAttackVictimPenalty(9);
        popularityProperties = popularity;
        JpaCombatResolver resolver = resolver(0.5, 50);

        resolver.resolveAttack(attackerId, defenderId, 100);

        assertThat(defender.getPopularity()).isEqualTo(41);
    }

    @Test
    void anArmyStillFightsWhenItsLeaderHasFallen() {
        JpaCombatResolver resolver = resolver(0.5, 50);
        attacker.setEliminated(true);

        resolver.resolveAttack(attackerId, defenderId, 100);

        assertThat(defender.getPopularity()).isEqualTo(45);   // the battle was won all the same
        verify(newsService).record(any(), any(), any(), eq(attackerId), eq(defenderId),
                org.mockito.ArgumentMatchers.startsWith("USA attacked DENMARK"), any());
    }

    @Test
    void anArmyStillStrikesANationThatHasAlreadyFallen() {
        defender.setEliminated(true);
        int buildingsBefore = defenderEco.getFarms() + defenderEco.getFactories()
                + defenderEco.getRobotFactories() + defenderEco.getBanks();

        resolver(0.5, 50, 0, 0.0).resolveAttack(attackerId, defenderId, 100);

        assertThat(defenderEco.getFarms() + defenderEco.getFactories() + defenderEco.getRobotFactories()
                + defenderEco.getBanks()).isLessThan(buildingsBefore);
        verify(newsService).record(any(), any(), any(), eq(attackerId), eq(defenderId),
                org.mockito.ArgumentMatchers.startsWith("USA attacked DENMARK"), any());
    }

    @Test
    void nuclearSubsNeitherFightNorDieInBattle() {
        JpaCombatResolver resolver = resolver(0.5, 50, 0, 0.0);
        PlayerMilitaryEntity attackerArmy = militaryRepository.findById(attackerId).orElseThrow();
        PlayerMilitaryEntity defenderArmy = militaryRepository.findById(defenderId).orElseThrow();
        attackerArmy.setNuclearSubs(1);
        defenderArmy.setNuclearSubs(1);

        resolver.resolveAttack(attackerId, defenderId, 100);

        // The defender's sub didn't defend it: it lost as if it had no army at all...
        assertThat(defender.getPopularity()).isEqualTo(45);
        // ...and both subs are still at sea.
        assertThat(attackerArmy.getNuclearSubs()).isEqualTo(1);
        assertThat(defenderArmy.getNuclearSubs()).isEqualTo(1);
    }

    @Test
    void aDefenderLosesTheSameShareOfItsDronesAsOfItsArmy() {
        PlayerMilitaryEntity military = PlayerMilitaryEntity.builder().missileBatteries(10).build();

        assertThat(JpaCombatResolver.loseDrones(military, 0.3)).isEqualTo(3);
        assertThat(military.getMissileBatteries()).isEqualTo(7);
        assertThat(JpaCombatResolver.loseDrones(military, 0.0)).isZero();
        assertThat(JpaCombatResolver.loseDrones(military, 1.0)).isEqualTo(7);
        assertThat(military.getMissileBatteries()).isZero();
    }

    @Test
    void aWallOfDronesFallsWhenTheDefenderIsBeaten() {
        JpaCombatResolver resolver = resolver(0.0, 500, 0, 0.99);
        PlayerMilitaryEntity defenderArmy = militaryRepository.findById(defenderId).orElseThrow();
        defenderArmy.setMissileBatteries(40);

        resolver.resolveAttack(attackerId, defenderId, 100);

        // 500 infantry against 40 drones (400 defence): the attacker wins and destroys some of them.
        assertThat(defenderArmy.getMissileBatteries()).isBetween(1, 39);
        int lost = 40 - defenderArmy.getMissileBatteries();
        verify(newsService).record(any(), any(), any(), eq(attackerId), eq(defenderId),
                org.mockito.ArgumentMatchers.contains("ops / %d drones; attacker lost".formatted(lost)), any());
    }

    @Test
    void aBattleWithoutDronesSaysNothingOfThem() {
        resolver(0.5, 50).resolveAttack(attackerId, defenderId, 100);

        verify(newsService).record(any(), any(), any(), eq(attackerId), eq(defenderId),
                org.mockito.ArgumentMatchers.argThat((String h) -> !h.contains("drones")), any());
    }

    @Test
    void onlyTheShareOfTheArmySentFightsAndCanBeLost() {
        // 100 infantry, half sent against 100 defenders: whatever happens, the 50 at home survive.
        JpaCombatResolver resolver = resolver(0.99, 100, 100, 0.99);
        PlayerMilitaryEntity army = militaryRepository.findById(attackerId).orElseThrow();

        resolver.resolveAttack(attackerId, defenderId, 50);

        assertThat(army.getInfantry()).isGreaterThanOrEqualTo(50);
        verify(newsService).record(any(), any(), any(), eq(attackerId), eq(defenderId),
                org.mockito.ArgumentMatchers.startsWith("USA attacked DENMARK with 50% of its army"), any());
    }

    @Test
    void theBattleNewsSaysHowMuchPopularityTheDefenderLost() {
        resolver(0.5, 50).resolveAttack(attackerId, defenderId, 100);

        verify(newsService).record(any(), any(), any(), eq(attackerId), eq(defenderId),
                org.mockito.ArgumentMatchers.contains(" DENMARK's people lose faith in their leader (-5 popularity)."),
                any());
    }

    @Test
    void aRepelledAttackCostsTheDefenderNothingAndSaysNothingOfIt() {
        resolver(0.5, 1, 100, 0.99).resolveAttack(attackerId, defenderId, 100);

        assertThat(defender.getPopularity()).isEqualTo(50);
        verify(newsService).record(any(), any(), any(), eq(attackerId), eq(defenderId),
                org.mockito.ArgumentMatchers.argThat(h -> h.contains("was repelled") && !h.contains("lose faith")),
                any());
    }

    @Test
    void aBeatenDefenderLosesTheMostFragileBuildingsFirst() {
        // Undefended: attacker share 1, roll 0.5 -> 60% of forces lost -> strike strength 0.6 x 0.3 = 0.18.
        // Each building rolls 0.15: robot factories (0.18) fall; banks (0.144), factories (0.108)
        // and farms (0.009) stand.
        resolver(0.5, 50, 0, 0.15).resolveAttack(attackerId, defenderId, 100);

        assertThat(defenderEco.getRobotFactories()).isZero();
        assertThat(defenderEco.getBanks()).isEqualTo(5);
        assertThat(defenderEco.getFactories()).isEqualTo(5);
        assertThat(defenderEco.getFarms()).isEqualTo(5);
    }

    @Test
    void aCloserDefeatCostsFewerBuildings() {
        // 50 infantry vs 10 defending: attacker share 50/62 = 0.81, still a win at roll 0.5, but only
        // 48% of forces lost -> strength 0.145. With the same 0.15 building roll as the rout above,
        // the robot factories (0.145) now survive.
        resolver(0.5, 50, 10, 0.15).resolveAttack(attackerId, defenderId, 100);

        assertThat(defenderEco.getRobotFactories()).isEqualTo(5);
        assertThat(defenderEco.getBanks()).isEqualTo(5);
    }

    @Test
    void aDefenderWhoHoldsLosesNoBuildings() {
        // 1 infantry against 100: the attack is repelled.
        resolver(0.5, 1, 100, 0.0).resolveAttack(attackerId, defenderId, 100);

        assertThat(defenderEco.getRobotFactories()).isEqualTo(5);
        assertThat(defenderEco.getFarms()).isEqualTo(5);
    }

    @Test
    void aCrushingWinPlundersCashAndSeizesAPlotWithItsBuilding() {
        defender.setCash(1_000_000);
        attacker.setCash(0);
        JpaCombatResolver resolver = resolver(0.5, 200);   // no defenders: every defender is lost

        resolver.resolveAttack(attackerId, defenderId, 100);

        // 10% of $1M x 100% lost = $100k, capped at 12 ticks x $5k income = $60k
        assertThat(attacker.getCash()).isEqualTo(60_000);
        assertThat(defender.getCash()).isEqualTo(940_000);
        assertThat(attackerEco.getLandChange()).isEqualTo(1);
        assertThat(defenderEco.getLandChange()).isEqualTo(-1);
        // 20 buildings on 39 plots: nothing to clear
        assertThat(defenderEco.getFactories()).isEqualTo(5);
    }
}
