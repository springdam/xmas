package com.xmas.game.engine.economy;

import static org.assertj.core.api.Assertions.assertThat;

import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import org.junit.jupiter.api.Test;

class BuildingDamageServiceTest {

    private PlayerEconomyEntity economy() {
        return PlayerEconomyEntity.builder().farms(10).factories(10).robotFactories(10).banks(10).build();
    }

    @Test
    void sturdyBuildingsSurviveWhereFragileOnesFall() {
        // strength 0.5: farms 0.025, factories 0.3, banks 0.4, robot factories 0.5; every roll is 0.35
        PlayerEconomyEntity economy = economy();
        BuildingDamageService.Losses losses =
                new BuildingDamageService(new EconomyProperties(), () -> 0.35).strike(economy, 0.5);

        assertThat(losses.getFarms()).isZero();
        assertThat(losses.getFactories()).isZero();
        assertThat(losses.getBanks()).isEqualTo(10);
        assertThat(losses.getRobotFactories()).isEqualTo(10);
        assertThat(economy.getBanks()).isZero();
        assertThat(economy.getFarms()).isEqualTo(10);
    }

    @Test
    void monumentsAreSturdierThanFactoriesButNotFarms() {
        // strength 0.5: monuments 0.15 (fragility 0.3), factories 0.3, farms 0.025; every roll is 0.1
        PlayerEconomyEntity economy = economy();
        economy.setMonuments(4);
        BuildingDamageService.Losses losses =
                new BuildingDamageService(new EconomyProperties(), () -> 0.1).strike(economy, 0.5);

        assertThat(losses.getMonuments()).isEqualTo(4);
        assertThat(losses.getFarms()).isZero();
        assertThat(economy.getMonuments()).isZero();

        PlayerEconomyEntity standing = economy();
        standing.setMonuments(4);
        new BuildingDamageService(new EconomyProperties(), () -> 0.2).strike(standing, 0.5);
        assertThat(standing.getMonuments()).isEqualTo(4);       // 0.2 >= 0.15
        assertThat(standing.getFactories()).isZero();           // 0.2 < 0.3
    }

    @Test
    void radarsAreAsFragileAsRobotFactories() {
        // strength 0.5: radars 0.5 (fragility 1.0), banks 0.4; every roll is 0.45
        PlayerEconomyEntity economy = economy();
        economy.setEarlyWarningRadars(2);
        BuildingDamageService.Losses losses =
                new BuildingDamageService(new EconomyProperties(), () -> 0.45).strike(economy, 0.5);

        assertThat(losses.getRadars()).isEqualTo(2);
        assertThat(economy.getEarlyWarningRadars()).isZero();
        assertThat(economy.getBanks()).isEqualTo(10);   // 0.45 >= 0.4
        assertThat(BuildingDamageService.describe(losses)).isEqualTo("10 robot factories and 2 radars");
    }

    @Test
    void describesLostMonuments() {
        assertThat(BuildingDamageService.describe(new BuildingDamageService.Losses(0, 0, 1, 0, 2)))
                .isEqualTo("1 robot factory and 2 monuments");
    }

    @Test
    void nukeDefenceBatteriesAreHardenedButBattlesAndNukesCanStillTakeThemOut() {
        // strength 0.5: batteries 0.1 (fragility 0.2), farms 0.025, factories 0.3
        com.xmas.game.engine.entity.PlayerMilitaryEntity military =
                com.xmas.game.engine.entity.PlayerMilitaryEntity.builder().airDefenseBatteries(6).build();
        PlayerEconomyEntity economy = economy();
        BuildingDamageService.Losses spared =
                new BuildingDamageService(new EconomyProperties(), () -> 0.15).strike(economy, military, 0.5);

        assertThat(spared.getAirDefenseBatteries()).isZero();          // 0.15 >= 0.1
        assertThat(spared.getFactories()).isEqualTo(10);               // 0.15 < 0.3
        assertThat(military.getAirDefenseBatteries()).isEqualTo(6);

        BuildingDamageService.Losses hit =
                new BuildingDamageService(new EconomyProperties(), () -> 0.05).strike(economy(), military, 0.5);

        assertThat(hit.getAirDefenseBatteries()).isEqualTo(6);         // 0.05 < 0.1
        assertThat(military.getAirDefenseBatteries()).isZero();
        assertThat(BuildingDamageService.describe(new BuildingDamageService.Losses(0, 0, 0, 0, 0, 0, 2)))
                .isEqualTo("2 nuke defence batteries");
    }

    @Test
    void sabotageAndDisastersNeverReachNukeDefenceBatteries() {
        // The economy-only strike (cyber attacks) leaves the batteries alone, whatever the roll.
        PlayerEconomyEntity economy = economy();
        BuildingDamageService.Losses losses =
                new BuildingDamageService(new EconomyProperties(), () -> 0.0).strike(economy, 1.0);

        assertThat(losses.getAirDefenseBatteries()).isZero();
    }

    @Test
    void chanceIsCappedAtCertainDestruction() {
        PlayerEconomyEntity economy = economy();
        new BuildingDamageService(new EconomyProperties(), () -> 0.99).strike(economy, 25.0);

        assertThat(economy.getRobotFactories()).isZero();   // 25 x 1.0 capped at 1
        assertThat(economy.getFarms()).isZero();            // 25 x 0.05 capped at 1
    }

    @Test
    void describesLossesInPlainEnglish() {
        assertThat(BuildingDamageService.describe(new BuildingDamageService.Losses(0, 2, 1, 1)))
                .isEqualTo("2 factories, 1 bank and 1 robot factory");
        assertThat(BuildingDamageService.describe(new BuildingDamageService.Losses(1, 0, 0, 0)))
                .isEqualTo("1 farm");
        assertThat(BuildingDamageService.describe(new BuildingDamageService.Losses(0, 0, 0, 0)))
                .isEqualTo("no buildings");
    }
}
