package com.xmas.game.engine.specialweapon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.config.ResearchProperties;
import com.xmas.game.engine.config.SpecialWeaponProperties;
import com.xmas.game.engine.economy.BuildingDamageService;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.entity.PlayerSpecialWeaponsEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerProtectionRepository;
import com.xmas.game.engine.repository.PlayerEspionageRepository;
import com.xmas.game.engine.entity.PlayerEspionageEntity;
import com.xmas.game.engine.entity.PlayerProtectionEntity;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerSpecialWeaponsRepository;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import com.xmas.game.engine.palace.PalaceService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JpaSpecialWeaponResolverTest {

    @Test
    void undefendedStrikeLandsConsumesWarheadsAndDestroysAssets() {
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID gameId = UUID.randomUUID();

        PlayerRepository playerRepository = mock(PlayerRepository.class);
        PlayerSpecialWeaponsRepository specialRepo = mock(PlayerSpecialWeaponsRepository.class);
        PlayerMilitaryRepository militaryRepo = mock(PlayerMilitaryRepository.class);
        PlayerEconomyRepository economyRepo = mock(PlayerEconomyRepository.class);
        GameRepository gameRepo = mock(GameRepository.class);
        NewsService newsService = mock(NewsService.class);
        com.xmas.game.engine.research.ResearchModifierService researchModifierService =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(researchModifierService.warheadMultiplier(any())).thenReturn(1);
        when(researchModifierService.popularityDamageMultiplier(any())).thenReturn(1.0);
        RandomSource random = () -> 0.99; // never intercepted

        PlayerEntity attacker = PlayerEntity.builder().id(attackerId).gameId(gameId).nation(Nation.USA).build();
        PlayerEntity defender = PlayerEntity.builder().id(defenderId).gameId(gameId).nation(Nation.RUSSIA).build();
        PlayerSpecialWeaponsEntity arsenal = PlayerSpecialWeaponsEntity.builder()
                .playerId(attackerId).nukes(3).espionageSatellites(0).build();
        PlayerMilitaryEntity defenderMil = PlayerMilitaryEntity.builder()
                .playerId(defenderId).infantry(100).tanks(40).missileBatteries(50).airDefenseBatteries(0)
                .stealthBombers(20).specialOps(10).nuclearSubs(1).build();
        PlayerEconomyEntity defenderEco = PlayerEconomyEntity.builder()
                .playerId(defenderId).farms(10).factories(10).robotFactories(10).banks(10).build();

        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(attacker, defender));
        when(specialRepo.findById(attackerId)).thenReturn(Optional.of(arsenal));
        when(militaryRepo.findById(defenderId)).thenReturn(Optional.of(defenderMil));
        when(economyRepo.findById(defenderId)).thenReturn(Optional.of(defenderEco));
        when(gameRepo.findById(gameId)).thenReturn(Optional.empty());
        PlayerEspionageEntity defenderAgents = PlayerEspionageEntity.builder()
                .playerId(defenderId).spies(20).counterIntel(10).build();
        PlayerEspionageRepository espionageRepo = mock(PlayerEspionageRepository.class);
        when(espionageRepo.findById(defenderId)).thenReturn(Optional.of(defenderAgents));

        JpaSpecialWeaponResolver resolver = new JpaSpecialWeaponResolver(
                playerRepository, militaryRepo, economyRepo, gameRepo,
                random, new SpecialWeaponProperties(), new PopularityProperties(), researchModifierService, newsService,
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), mock(PalaceService.class),
                mock(PlayerProtectionRepository.class), espionageRepo, mock(com.xmas.game.engine.repository.PlayerRelationRepository.class));

        resolver.launch(attackerId, defenderId, 2, false);

        // 2 warheads land: strength min(1, 2 * 0.35) = 0.7. Each building is lost with chance
        // 0.7 x fragility; rolling 0.5, farms (0.175) and factories (0.42) survive while
        // banks (0.56) and robot factories (0.7) are destroyed.
        assertThat(defenderEco.getFarms()).isEqualTo(10);
        assertThat(defenderEco.getFactories()).isEqualTo(10);
        assertThat(defenderEco.getBanks()).isZero();
        assertThat(defenderEco.getRobotFactories()).isZero();
        assertThat(defenderMil.getInfantry()).isEqualTo(30);
        // Defensive drone units die like the troops, so no wall of them survives a strike untouched.
        assertThat(defenderMil.getMissileBatteries()).isEqualTo(15);
        // Stealth bombers and special ops lose half that: 35%.
        assertThat(defenderMil.getStealthBombers()).isEqualTo(13);
        assertThat(defenderMil.getSpecialOps()).isEqualTo(6);
        // A nuclear submarine at sea is never found.
        assertThat(defenderMil.getNuclearSubs()).isEqualTo(1);
        // Spies and secret police lose the same 70%.
        assertThat(defenderAgents.getSpies()).isEqualTo(6);
        assertThat(defenderAgents.getCounterIntel()).isEqualTo(3);
        verify(newsService).record(eq(gameId), any(), eq(NewsVisibility.PUBLIC), eq(attackerId), eq(defenderId),
                org.mockito.ArgumentMatchers.contains("35 defensive drone units"), any());
    }

    @Test
    void aFusionWarheadDestroysFarMoreAndHitsPopularityAndThePalaceHarder() {
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID bystanderId = UUID.randomUUID();
        UUID gameId = UUID.randomUUID();

        PlayerRepository playerRepository = mock(PlayerRepository.class);
        PlayerSpecialWeaponsRepository specialRepo = mock(PlayerSpecialWeaponsRepository.class);
        PlayerMilitaryRepository militaryRepo = mock(PlayerMilitaryRepository.class);
        PlayerEconomyRepository economyRepo = mock(PlayerEconomyRepository.class);
        GameRepository gameRepo = mock(GameRepository.class);
        NewsService newsService = mock(NewsService.class);
        PalaceService palaceService = mock(PalaceService.class);
        com.xmas.game.engine.research.ResearchModifierService researchModifierService =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(researchModifierService.warheadMultiplier(any())).thenReturn(1);
        when(researchModifierService.popularityDamageMultiplier(any())).thenReturn(1.0);

        PlayerEntity attacker = PlayerEntity.builder().id(attackerId).gameId(gameId).nation(Nation.USA).popularity(50).build();
        PlayerEntity defender = PlayerEntity.builder().id(defenderId).gameId(gameId).nation(Nation.RUSSIA).popularity(50).build();
        PlayerEntity bystander = PlayerEntity.builder().id(bystanderId).gameId(gameId).nation(Nation.INDIA).popularity(50).build();
        PlayerSpecialWeaponsEntity arsenal = PlayerSpecialWeaponsEntity.builder()
                .playerId(attackerId).nukes(3).fusionNukes(2).build();
        PlayerMilitaryEntity defenderMil = PlayerMilitaryEntity.builder()
                .playerId(defenderId).infantry(100).tanks(40).nuclearSubs(2).build();
        PlayerEconomyEntity defenderEco = PlayerEconomyEntity.builder()
                .playerId(defenderId).farms(10).factories(10).robotFactories(10).banks(10).build();

        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(attacker, defender, bystander));
        when(specialRepo.findById(attackerId)).thenReturn(Optional.of(arsenal));
        when(militaryRepo.findById(defenderId)).thenReturn(Optional.of(defenderMil));
        when(economyRepo.findById(defenderId)).thenReturn(Optional.of(defenderEco));
        when(gameRepo.findById(gameId)).thenReturn(Optional.empty());

        JpaSpecialWeaponResolver resolver = new JpaSpecialWeaponResolver(
                playerRepository, militaryRepo, economyRepo, gameRepo,
                () -> 0.99, new SpecialWeaponProperties(), new PopularityProperties(), researchModifierService, newsService,
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), palaceService,
                mock(PlayerProtectionRepository.class),
                mock(PlayerEspionageRepository.class), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class));

        resolver.launch(attackerId, defenderId, 1, true);

        // One fusion warhead: 85% of the ground forces go (one fission warhead takes 35%).
        assertThat(defenderMil.getInfantry()).isEqualTo(15);
        assertThat(defenderMil.getTanks()).isEqualTo(6);
        // Not even a fusion warhead finds a nuclear submarine (nor does the damage report mention it).
        assertThat(defenderMil.getNuclearSubs()).isEqualTo(2);
        // Victim -25 and attacker -15, plus -5 for everyone.
        assertThat(defender.getPopularity()).isEqualTo(20);
        assertThat(attacker.getPopularity()).isEqualTo(30);
        assertThat(bystander.getPopularity()).isEqualTo(45);
        verify(palaceService).onNuked(eq(defenderId), eq(2), any());
        verify(newsService).record(eq(gameId), any(), eq(NewsVisibility.PUBLIC), eq(attackerId), eq(defenderId),
                // The damage report: strength 0.85, every building rolls 0.5 (farms 0.04 survive, the rest fall).
                eq("USA launched 1 thermonuclear warhead(s) (1 incoming) at RUSSIA: 0 intercepted, 1 struck home."
                        + " Destroyed: 10 factories, 10 banks and 10 robot factories."
                        + " Killed: 85 infantry and 34 tanks."
                        + " RUSSIA's people lost 30 popularity."),
                any());
    }

    @Test
    void bunkersShelterTheirPeopleButNotTheAggressorsDisgrace() {
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID bystanderId = UUID.randomUUID();
        UUID gameId = UUID.randomUUID();

        PlayerRepository playerRepository = mock(PlayerRepository.class);
        PlayerSpecialWeaponsRepository specialRepo = mock(PlayerSpecialWeaponsRepository.class);
        PlayerMilitaryRepository militaryRepo = mock(PlayerMilitaryRepository.class);
        PlayerEconomyRepository economyRepo = mock(PlayerEconomyRepository.class);
        PlayerProtectionRepository protectionRepo = mock(PlayerProtectionRepository.class);
        com.xmas.game.engine.research.ResearchModifierService researchModifierService =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(researchModifierService.warheadMultiplier(any())).thenReturn(1);
        when(researchModifierService.popularityDamageMultiplier(any())).thenReturn(1.0);

        PlayerEntity attacker = PlayerEntity.builder().id(attackerId).gameId(gameId).nation(Nation.USA).popularity(50).build();
        PlayerEntity defender = PlayerEntity.builder().id(defenderId).gameId(gameId).nation(Nation.RUSSIA).popularity(50).build();
        PlayerEntity bystander = PlayerEntity.builder().id(bystanderId).gameId(gameId).nation(Nation.INDIA).popularity(50).build();
        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(attacker, defender, bystander));
        when(specialRepo.findById(attackerId)).thenReturn(Optional.of(
                PlayerSpecialWeaponsEntity.builder().playerId(attackerId).fusionNukes(1).build()));
        when(militaryRepo.findById(defenderId)).thenReturn(Optional.of(
                PlayerMilitaryEntity.builder().playerId(defenderId).build()));
        when(economyRepo.findById(defenderId)).thenReturn(Optional.of(
                PlayerEconomyEntity.builder().playerId(defenderId).build()));
        PlayerProtectionEntity attackerBunkers = PlayerProtectionEntity.builder().playerId(attackerId).bunkers(4).build();
        PlayerProtectionEntity defenderBunkers = PlayerProtectionEntity.builder().playerId(defenderId).bunkers(2).build();
        PlayerProtectionEntity bystanderBunkers = PlayerProtectionEntity.builder().playerId(bystanderId).bunkers(9).build();
        when(protectionRepo.findById(attackerId)).thenReturn(Optional.of(attackerBunkers));
        when(protectionRepo.findById(defenderId)).thenReturn(Optional.of(defenderBunkers));
        when(protectionRepo.findById(bystanderId)).thenReturn(Optional.of(bystanderBunkers));
        GameRepository gameRepo = mock(GameRepository.class);
        when(gameRepo.findById(gameId)).thenReturn(Optional.empty());

        new JpaSpecialWeaponResolver(playerRepository, militaryRepo, economyRepo, gameRepo,
                () -> 0.99, new SpecialWeaponProperties(), new PopularityProperties(), researchModifierService,
                mock(NewsService.class), new BuildingDamageService(new EconomyProperties(), () -> 0.5),
                mock(PalaceService.class), protectionRepo,
                mock(PlayerEspionageRepository.class), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class))
                .launch(attackerId, defenderId, 1, true);

        // Victim: (25 + 5) x (1 - 2 x 20%) = 18 instead of 30.
        assertThat(defender.getPopularity()).isEqualTo(32);
        // Attacker: 4 bunkers spare 80% of the 5 everyone loses (1 left), but none of its own -15.
        assertThat(attacker.getPopularity()).isEqualTo(34);
        // Bystander: 9 bunkers still shelter at most 80%: 5 x 0.2 = 1.
        assertThat(bystander.getPopularity()).isEqualTo(49);
        // The strike landed: the target loses one bunker, nobody else does.
        assertThat(defenderBunkers.getBunkers()).isEqualTo(1);
        assertThat(attackerBunkers.getBunkers()).isEqualTo(4);
        assertThat(bystanderBunkers.getBunkers()).isEqualTo(9);
    }

    @Test
    void aStrikeShotDownCostsOnlyTheAttackerPopularity() {
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID bystanderId = UUID.randomUUID();
        UUID gameId = UUID.randomUUID();
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        PlayerMilitaryRepository militaryRepo = mock(PlayerMilitaryRepository.class);
        PlayerEconomyRepository economyRepo = mock(PlayerEconomyRepository.class);
        com.xmas.game.engine.research.ResearchModifierService modifiers =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(modifiers.warheadMultiplier(any())).thenReturn(1);
        when(modifiers.popularityDamageMultiplier(any())).thenReturn(1.0);
        PlayerEntity attacker = PlayerEntity.builder().id(attackerId).gameId(gameId).nation(Nation.USA).popularity(50).build();
        PlayerEntity defender = PlayerEntity.builder().id(defenderId).gameId(gameId).nation(Nation.RUSSIA).popularity(50).build();
        PlayerEntity bystander = PlayerEntity.builder().id(bystanderId).gameId(gameId).nation(Nation.INDIA).popularity(50).build();
        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(attacker, defender, bystander));
        when(militaryRepo.findById(defenderId)).thenReturn(Optional.of(
                PlayerMilitaryEntity.builder().playerId(defenderId).airDefenseBatteries(20).build()));
        when(economyRepo.findById(defenderId)).thenReturn(Optional.of(PlayerEconomyEntity.builder().playerId(defenderId).build()));
        GameRepository gameRepo = mock(GameRepository.class);
        when(gameRepo.findById(gameId)).thenReturn(Optional.empty());

        // 20 batteries stop a warhead 87.8% of the time: a roll of 0.5 is shot down.
        new JpaSpecialWeaponResolver(playerRepository, militaryRepo, economyRepo, gameRepo,
                () -> 0.5, new SpecialWeaponProperties(), new PopularityProperties(), modifiers, mock(NewsService.class),
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), mock(PalaceService.class),
                mock(PlayerProtectionRepository.class), mock(PlayerEspionageRepository.class), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class))
                .launch(attackerId, defenderId, 1, false);

        assertThat(defender.getPopularity()).isEqualTo(50);
        assertThat(bystander.getPopularity()).isEqualTo(50);
        assertThat(attacker.getPopularity()).isEqualTo(40);   // its own -10 for launching, not the -3 everyone takes
    }

    // ----- Strikes in the air when a leader falls -----

    @Test
    void warheadsStillLandWhenTheirLauncherHasFallen() {
        for (boolean fusion : new boolean[] {false, true}) {
            Strike strike = strike(fusion, true, false);
            assertThat(strike.defenderMilitary().getInfantry()).as(fusion ? "fusion" : "fission").isLessThan(100);
            assertThat(strike.defender().getPopularity()).as(fusion ? "fusion" : "fission").isLessThan(80);
            // A fallen leader has no people left to answer to: only the living lose popularity.
            assertThat(strike.attacker().getPopularity()).as(fusion ? "fusion" : "fission").isEqualTo(80);
            verify(strike.news()).record(any(), any(), eq(NewsVisibility.PUBLIC), eq(strike.attacker().getId()),
                    eq(strike.defender().getId()), any(), any());
        }
    }

    @Test
    void warheadsStillLandOnANationThatHasAlreadyFallen() {
        for (boolean fusion : new boolean[] {false, true}) {
            Strike strike = strike(fusion, false, true);
            assertThat(strike.defenderMilitary().getInfantry()).as(fusion ? "fusion" : "fission").isLessThan(100);
            assertThat(strike.attacker().getPopularity()).as(fusion ? "fusion" : "fission").isLessThan(80);
            verify(strike.news()).record(any(), any(), eq(NewsVisibility.PUBLIC), eq(strike.attacker().getId()),
                    eq(strike.defender().getId()), any(), any());
        }
    }

    private record Strike(PlayerEntity attacker, PlayerEntity defender, PlayerMilitaryEntity defenderMilitary,
                          NewsService news) {
    }

    /** One undefended warhead landing, from and on leaders at 80% who may already have fallen. */
    private Strike strike(boolean fusion, boolean attackerFallen, boolean defenderFallen) {
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID gameId = UUID.randomUUID();
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        PlayerMilitaryRepository militaryRepo = mock(PlayerMilitaryRepository.class);
        PlayerEconomyRepository economyRepo = mock(PlayerEconomyRepository.class);
        NewsService news = mock(NewsService.class);
        com.xmas.game.engine.research.ResearchModifierService modifiers =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(modifiers.warheadMultiplier(any())).thenReturn(1);
        when(modifiers.popularityDamageMultiplier(any())).thenReturn(1.0);
        PlayerEntity attacker = PlayerEntity.builder().id(attackerId).gameId(gameId).nation(Nation.USA)
                .popularity(80).eliminated(attackerFallen).build();
        PlayerEntity defender = PlayerEntity.builder().id(defenderId).gameId(gameId).nation(Nation.RUSSIA)
                .popularity(80).eliminated(defenderFallen).build();
        PlayerMilitaryEntity defenderMilitary = PlayerMilitaryEntity.builder()
                .playerId(defenderId).infantry(100).tanks(40).build();
        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(attacker, defender));
        when(militaryRepo.findById(defenderId)).thenReturn(Optional.of(defenderMilitary));
        when(economyRepo.findById(defenderId)).thenReturn(Optional.of(PlayerEconomyEntity.builder()
                .playerId(defenderId).farms(10).factories(10).build()));
        GameRepository gameRepo = mock(GameRepository.class);
        when(gameRepo.findById(gameId)).thenReturn(Optional.empty());

        new JpaSpecialWeaponResolver(playerRepository, militaryRepo, economyRepo, gameRepo,
                () -> 0.99, new SpecialWeaponProperties(), new PopularityProperties(), modifiers, news,
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), mock(PalaceService.class),
                mock(PlayerProtectionRepository.class), mock(PlayerEspionageRepository.class), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class))
                .launch(attackerId, defenderId, 1, fusion);
        return new Strike(attacker, defender, defenderMilitary, news);
    }

    // ----- The launcher's worst case (the client refuses a launch that would topple the launcher with it) -----

    /** Propaganda Ministry levels 0..3, as configured. */
    private static List<Double> propagandaLevels() {
        List<Double> levels = new ArrayList<>(List.of(1.0));
        levels.addAll(new ResearchProperties().getPropagandaDamageMultiplier());
        return levels;
    }

    /** Settings other than the defaults, odd enough that rounding after Propaganda Ministry matters. */
    private static PopularityProperties tunedPopularity() {
        PopularityProperties tuned = new PopularityProperties();
        tuned.setNukeGlobalDrop(7);
        tuned.setNukeAttackerPenalty(21);
        tuned.setFusionGlobalDrop(9);
        tuned.setFusionAttackerPenalty(30);
        return tuned;
    }

    @Test
    void theWorstCaseFollowsPropagandaMinistryLevels() {
        // Defaults: fission 3 + 10 = 13, fusion 5 + 15 = 20, then x1, x0.8, x0.6, x0.4 (rounded).
        List<Double> levels = propagandaLevels();
        int[] fission = {13, 10, 8, 5};
        int[] fusion = {20, 16, 12, 8};
        for (int level = 0; level < levels.size(); level++) {
            JpaSpecialWeaponResolver resolver = worstCaseResolver(new PopularityProperties(), levels.get(level));
            assertThat(resolver.launcherWorstCase(UUID.randomUUID(), false)).as("fission, level %d", level)
                    .isEqualTo(fission[level]);
            assertThat(resolver.launcherWorstCase(UUID.randomUUID(), true)).as("fusion, level %d", level)
                    .isEqualTo(fusion[level]);
        }
    }

    @Test
    void theWorstCaseFollowsTheSettings() {
        JpaSpecialWeaponResolver resolver = worstCaseResolver(tunedPopularity(), 1.0);
        assertThat(resolver.launcherWorstCase(UUID.randomUUID(), false)).isEqualTo(7 + 21);
        assertThat(resolver.launcherWorstCase(UUID.randomUUID(), true)).isEqualTo(9 + 30);
    }

    /**
     * Whatever the settings, bunkers, Propaganda Ministry level, weapon and outcome, a strike never costs its
     * launcher more than the worst case reported to the client, and costs exactly that when it lands on a
     * launcher with no bunkers.
     */
    @Test
    void aStrikeNeverCostsTheLauncherMoreThanTheReportedWorstCase() {
        for (PopularityProperties settings : List.of(new PopularityProperties(), tunedPopularity())) {
            for (double propaganda : propagandaLevels()) {
                for (int bunkers : new int[] {0, 1, 2, 3, 4, 9}) {
                    for (boolean fusion : new boolean[] {false, true}) {
                        for (boolean lands : new boolean[] {true, false}) {
                            int reported = worstCaseResolver(settings, propaganda).launcherWorstCase(UUID.randomUUID(), fusion);
                            int lost = launcherLoss(settings, propaganda, bunkers, fusion, lands);
                            String scenario = "base worst case %d, propaganda x%s, %d bunkers, %s, %s".formatted(
                                    settings.strikeLauncherWorstCase(fusion), propaganda, bunkers,
                                    fusion ? "fusion" : "fission", lands ? "landed" : "intercepted");
                            assertThat(lost).as(scenario).isLessThanOrEqualTo(reported);
                            if (lands && bunkers == 0) {
                                assertThat(lost).as(scenario).isEqualTo(reported);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void aLaunchSendsBothSidesToDefconOneAtOnce() {
        PlayerRepository players = mock(PlayerRepository.class);
        UUID gameId = UUID.randomUUID();
        PlayerEntity attacker = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).defcon(4).build();
        PlayerEntity target = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).build();
        when(players.findById(attacker.getId())).thenReturn(java.util.Optional.of(attacker));
        when(players.findById(target.getId())).thenReturn(java.util.Optional.of(target));
        GameRepository games = mock(GameRepository.class);
        when(games.findById(gameId)).thenReturn(java.util.Optional.of(
                com.xmas.game.engine.entity.GameEntity.builder().id(gameId).build()));
        NewsService news = mock(NewsService.class);
        JpaSpecialWeaponResolver resolver = new JpaSpecialWeaponResolver(players, mock(PlayerMilitaryRepository.class),
                mock(PlayerEconomyRepository.class), games, () -> 0.5,
                new SpecialWeaponProperties(), new PopularityProperties(),
                mock(com.xmas.game.engine.research.ResearchModifierService.class), news,
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), mock(PalaceService.class),
                mock(PlayerProtectionRepository.class), mock(PlayerEspionageRepository.class),
                mock(com.xmas.game.engine.repository.PlayerRelationRepository.class));

        resolver.onLaunch(attacker.getId(), target.getId());

        assertThat(attacker.getDefcon()).isEqualTo(1);
        assertThat(target.getDefcon()).isEqualTo(1);
        org.mockito.Mockito.verify(news, org.mockito.Mockito.times(2)).record(any(), any(), any(), any(), any(), any(), any());

        resolver.onLaunch(attacker.getId(), target.getId());   // already at DEFCON 1: no more headlines
        org.mockito.Mockito.verify(news, org.mockito.Mockito.times(2)).record(any(), any(), any(), any(), any(), any(), any());
    }

    /** A resolver for launcherWorstCase alone: only the settings and the Propaganda Ministry multiplier matter. */
    private JpaSpecialWeaponResolver worstCaseResolver(PopularityProperties settings, double propaganda) {
        com.xmas.game.engine.research.ResearchModifierService modifiers =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(modifiers.popularityDamageMultiplier(any())).thenReturn(propaganda);
        return new JpaSpecialWeaponResolver(mock(PlayerRepository.class), mock(PlayerMilitaryRepository.class),
                mock(PlayerEconomyRepository.class), mock(GameRepository.class), () -> 0.5,
                new SpecialWeaponProperties(), settings, modifiers, mock(NewsService.class),
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), mock(PalaceService.class),
                mock(PlayerProtectionRepository.class), mock(PlayerEspionageRepository.class), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class));
    }

    /** Popularity a launcher at 90% loses to one strike of one warhead (stopped by 20 batteries when it must not land). */
    private int launcherLoss(PopularityProperties settings, double propaganda, int bunkers, boolean fusion, boolean lands) {
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID gameId = UUID.randomUUID();
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        PlayerMilitaryRepository militaryRepo = mock(PlayerMilitaryRepository.class);
        PlayerEconomyRepository economyRepo = mock(PlayerEconomyRepository.class);
        PlayerProtectionRepository protectionRepo = mock(PlayerProtectionRepository.class);
        com.xmas.game.engine.research.ResearchModifierService modifiers =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(modifiers.warheadMultiplier(any())).thenReturn(1);
        when(modifiers.popularityDamageMultiplier(any())).thenReturn(propaganda);
        PlayerEntity attacker = PlayerEntity.builder().id(attackerId).gameId(gameId).nation(Nation.USA).popularity(90).build();
        PlayerEntity defender = PlayerEntity.builder().id(defenderId).gameId(gameId).nation(Nation.RUSSIA).popularity(90).build();
        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(attacker, defender));
        when(militaryRepo.findById(defenderId)).thenReturn(Optional.of(
                PlayerMilitaryEntity.builder().playerId(defenderId).airDefenseBatteries(lands ? 0 : 20).build()));
        when(economyRepo.findById(defenderId)).thenReturn(Optional.of(PlayerEconomyEntity.builder().playerId(defenderId).build()));
        when(protectionRepo.findById(attackerId)).thenReturn(Optional.of(
                PlayerProtectionEntity.builder().playerId(attackerId).bunkers(bunkers).build()));
        GameRepository gameRepo = mock(GameRepository.class);
        when(gameRepo.findById(gameId)).thenReturn(Optional.empty());

        // 20 batteries stop a warhead 87.8% of the time: a roll of 0.5 is shot down, 0.99 never is.
        new JpaSpecialWeaponResolver(playerRepository, militaryRepo, economyRepo, gameRepo,
                () -> lands ? 0.99 : 0.5, new SpecialWeaponProperties(), settings, modifiers, mock(NewsService.class),
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), mock(PalaceService.class),
                protectionRepo, mock(PlayerEspionageRepository.class), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class))
                .launch(attackerId, defenderId, 1, fusion);
        return 90 - attacker.getPopularity();
    }

    @Test
    void aStrikeThatIsInterceptedLeavesTheBunkersStanding() {
        assertThat(bunkersLeftAfterStrike(0.99, 0, 3)).isEqualTo(2);   // landed: 3 -> 2
        assertThat(bunkersLeftAfterStrike(0.30, 5, 3)).isEqualTo(3);   // 5 batteries stop it (50%)
        assertThat(bunkersLeftAfterStrike(0.99, 0, 0)).isZero();       // nothing to lose
    }

    private int bunkersLeftAfterStrike(double roll, int batteries, int bunkers) {
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID gameId = UUID.randomUUID();
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        PlayerSpecialWeaponsRepository specialRepo = mock(PlayerSpecialWeaponsRepository.class);
        PlayerMilitaryRepository militaryRepo = mock(PlayerMilitaryRepository.class);
        PlayerEconomyRepository economyRepo = mock(PlayerEconomyRepository.class);
        PlayerProtectionRepository protectionRepo = mock(PlayerProtectionRepository.class);
        com.xmas.game.engine.research.ResearchModifierService modifiers =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(modifiers.warheadMultiplier(any())).thenReturn(1);
        when(modifiers.popularityDamageMultiplier(any())).thenReturn(1.0);
        PlayerEntity attacker = PlayerEntity.builder().id(attackerId).gameId(gameId).nation(Nation.USA).popularity(50).build();
        PlayerEntity defender = PlayerEntity.builder().id(defenderId).gameId(gameId).nation(Nation.RUSSIA).popularity(50).build();
        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(attacker, defender));
        when(specialRepo.findById(attackerId)).thenReturn(Optional.of(
                PlayerSpecialWeaponsEntity.builder().playerId(attackerId).nukes(1).build()));
        when(militaryRepo.findById(defenderId)).thenReturn(Optional.of(
                PlayerMilitaryEntity.builder().playerId(defenderId).airDefenseBatteries(batteries).build()));
        when(economyRepo.findById(defenderId)).thenReturn(Optional.of(PlayerEconomyEntity.builder().playerId(defenderId).build()));
        PlayerProtectionEntity shelter = PlayerProtectionEntity.builder().playerId(defenderId).bunkers(bunkers).build();
        when(protectionRepo.findById(defenderId)).thenReturn(Optional.of(shelter));
        GameRepository gameRepo = mock(GameRepository.class);
        when(gameRepo.findById(gameId)).thenReturn(Optional.empty());

        new JpaSpecialWeaponResolver(playerRepository, militaryRepo, economyRepo, gameRepo,
                () -> roll, new SpecialWeaponProperties(), new PopularityProperties(), modifiers, mock(NewsService.class),
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), mock(PalaceService.class), protectionRepo,
                mock(PlayerEspionageRepository.class), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class))
                .launch(attackerId, defenderId, 1, false);
        return shelter.getBunkers();
    }

    @Test
    void eachDefenceBatteryTakesItsOwnTenPercentShot() {
        assertThat(landedAgainst(3, 0.26)).isZero();   // 3 batteries: 1 - 0.9^3 = 27.1% interception
        assertThat(landedAgainst(3, 0.28)).isEqualTo(1);
        assertThat(landedAgainst(8, 0.56)).isZero();   // 8: 1 - 0.9^8 = 57.0%, no cap any more
        assertThat(landedAgainst(8, 0.58)).isEqualTo(1);
        assertThat(landedAgainst(20, 0.87)).isZero();  // 20: 87.8%
    }

    /** Warheads that land when one fission warhead meets this many batteries and the dice roll {@code roll}. */
    private int landedAgainst(int batteries, double roll) {
        UUID attackerId = UUID.randomUUID();
        UUID defenderId = UUID.randomUUID();
        UUID gameId = UUID.randomUUID();
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        PlayerSpecialWeaponsRepository specialRepo = mock(PlayerSpecialWeaponsRepository.class);
        PlayerMilitaryRepository militaryRepo = mock(PlayerMilitaryRepository.class);
        PlayerEconomyRepository economyRepo = mock(PlayerEconomyRepository.class);
        PalaceService palaceService = mock(PalaceService.class);
        com.xmas.game.engine.research.ResearchModifierService modifiers =
                mock(com.xmas.game.engine.research.ResearchModifierService.class);
        when(modifiers.warheadMultiplier(any())).thenReturn(1);
        when(modifiers.popularityDamageMultiplier(any())).thenReturn(1.0);
        PlayerEntity attacker = PlayerEntity.builder().id(attackerId).gameId(gameId).nation(Nation.USA).build();
        PlayerEntity defender = PlayerEntity.builder().id(defenderId).gameId(gameId).nation(Nation.IRAN).build();
        when(playerRepository.findById(attackerId)).thenReturn(Optional.of(attacker));
        when(playerRepository.findById(defenderId)).thenReturn(Optional.of(defender));
        when(playerRepository.findByGameId(gameId)).thenReturn(List.of(attacker, defender));
        when(specialRepo.findById(attackerId)).thenReturn(Optional.of(
                PlayerSpecialWeaponsEntity.builder().playerId(attackerId).nukes(1).build()));
        when(militaryRepo.findById(defenderId)).thenReturn(Optional.of(
                PlayerMilitaryEntity.builder().playerId(defenderId).airDefenseBatteries(batteries).build()));
        when(economyRepo.findById(defenderId)).thenReturn(Optional.of(PlayerEconomyEntity.builder().playerId(defenderId).build()));
        GameRepository gameRepo = mock(GameRepository.class);
        when(gameRepo.findById(gameId)).thenReturn(Optional.empty());
        new JpaSpecialWeaponResolver(playerRepository, militaryRepo, economyRepo, gameRepo,
                () -> roll, new SpecialWeaponProperties(), new PopularityProperties(), modifiers, mock(NewsService.class),
                new BuildingDamageService(new EconomyProperties(), () -> 0.5), palaceService,
                mock(PlayerProtectionRepository.class),
                mock(PlayerEspionageRepository.class), mock(com.xmas.game.engine.repository.PlayerRelationRepository.class))
                .launch(attackerId, defenderId, 1, false);
        org.mockito.ArgumentCaptor<Integer> landed = org.mockito.ArgumentCaptor.forClass(Integer.class);
        org.mockito.Mockito.verify(palaceService, org.mockito.Mockito.atMost(1)).onNuked(any(), landed.capture(), any());
        return landed.getAllValues().isEmpty() ? 0 : landed.getValue();
    }
}
