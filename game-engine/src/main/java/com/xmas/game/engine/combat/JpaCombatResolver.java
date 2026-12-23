package com.xmas.game.engine.combat;

import com.xmas.game.actions.combat.CombatResolver;
import com.xmas.game.combat.domain.CombatForce;
import com.xmas.game.combat.domain.CombatOutcome;
import com.xmas.game.combat.domain.UnitType;
import com.xmas.game.combat.service.CombatCalculator;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.economy.IncomeService;
import com.xmas.game.engine.config.WarProperties;
import com.xmas.game.engine.config.NationProperties;
import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.domain.Popularity;
import com.xmas.game.engine.economy.BuildingDamageService;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.xmas.game.engine.palace.PalaceService;

@Slf4j
@Component
@RequiredArgsConstructor
public class JpaCombatResolver implements CombatResolver {

    private final PlayerRepository playerRepository;
    private final PlayerMilitaryRepository militaryRepository;
    private final GameRepository gameRepository;
    private final CombatCalculator combatCalculator;
    private final ResearchModifierService researchModifierService;
    private final PopularityProperties popularityProperties;
    private final NewsService newsService;
    private final PlayerEconomyRepository economyRepository;
    private final BuildingDamageService buildingDamageService;
    private final EconomyProperties economyProperties;
    private final PalaceService palaceService;
    private final IncomeService incomeService;
    private final NationProperties nationProperties;
    private final WarProperties warProperties;
    private final com.xmas.game.engine.repository.PlayerRelationRepository relationRepository;

    @Override
    @Transactional
    public void announceAttack(UUID attackerPlayerId, UUID defenderPlayerId) {
        PlayerEntity attacker = player(attackerPlayerId);
        PlayerEntity defender = player(defenderPlayerId);
        newsService.record(attacker.getGameId(), NewsType.ATTACK, NewsVisibility.PUBLIC,
                attackerPlayerId, defenderPlayerId,
                "%s's forces are on the move against %s.".formatted(attacker.getNation(), defender.getNation()),
                gameTime(attacker));
    }

    @Override
    @Transactional
    public void resolveAttack(UUID attackerPlayerId, UUID defenderPlayerId, int armyShare) {
        PlayerEntity attacker = player(attackerPlayerId);
        PlayerEntity defender = player(defenderPlayerId);
        PlayerMilitaryEntity attackerMil = military(attackerPlayerId);
        PlayerMilitaryEntity defenderMil = military(defenderPlayerId);

        double attackerMultiplier = researchModifierService.combatMultiplier(attackerPlayerId);
        double defenderMultiplier = researchModifierService.combatDefenseMultiplier(defenderPlayerId);
        // Only the share sent goes into battle (and only it can be lost); the rest stays home.
        double share = Math.max(0, Math.min(100, armyShare)) / 100.0;
        CombatOutcome outcome = combatCalculator.resolve(
                attackingForce(attackerMil, share), force(defenderMil), attackerMultiplier, defenderMultiplier);
        relationRepository.recordBattle(attackerPlayerId, defenderPlayerId);

        applyLosses(attackerMil, outcome, true);
        applyLosses(defenderMil, outcome, false);
        int dronesLost = loseDrones(defenderMil, outcome.getDefenderLossFraction());
        militaryRepository.save(attackerMil);
        militaryRepository.save(defenderMil);
        BuildingDamageService.Losses buildingsLost = null;
        int popularityLost = 0;
        String spoils = "";
        if (outcome.isAttackerVictory()) {
            // A beaten defender's economy takes damage in proportion to how badly they lost.
            PlayerEconomyEntity economy = economy(defenderPlayerId);
            buildingsLost = buildingDamageService.strike(economy, defenderMil,
                    outcome.getDefenderLossFraction() * economyProperties.getBattleDamageScale());
            economyRepository.save(economy);
            militaryRepository.save(defenderMil);
            // Repeated defeats hurt less (the public is braced for bad news) and Propaganda Ministry softens
            // the blow, but a lost battle always costs at least the minimum.
            double decayed = popularityProperties.getAttackVictimPenalty()
                    * Math.pow(popularityProperties.getAttackPenaltyDecay(), defender.getWarStrain());
            int loss = Math.max(popularityProperties.getAttackVictimMinPenalty(), (int) Math.round(
                    decayed * researchModifierService.popularityDamageMultiplier(defenderPlayerId)));
            int before = defender.getPopularity();
            defender.setPopularity(Popularity.lose(before, defender.popularityLoss(loss)));
            popularityLost = before - defender.getPopularity();
            defender.setWarStrain(defender.getWarStrain() + 1);
            defender.markAttackedBy(attackerPlayerId, currentTick(defender));
            palaceService.recordAttackVictory(attackerPlayerId);
            palaceService.onBattleLost(defenderPlayerId, outcome.getDefenderLossFraction(), attacker.getNation());
            spoils = takeSpoils(attacker, defender, economy, defenderMil, outcome.getDefenderLossFraction());
            playerRepository.save(defender);
            playerRepository.save(attacker);
        }

        newsService.record(attacker.getGameId(), NewsType.ATTACK, NewsVisibility.PUBLIC,
                attackerPlayerId, defenderPlayerId,
                headline(attacker, defender, outcome, dronesLost, buildingsLost, popularityLost, armyShare) + spoils,
                gameTime(attacker));
        log.info("Attack {} -> {} resolved (attackerVictory={})",
                attackerPlayerId, defenderPlayerId, outcome.isAttackerVictory());
    }

    /**
     * What the winner takes home: plunder in proportion to how badly the defender lost, capped at a
     * minute of the defender's income, and one plot of land for a convincing win (while the loser has any).
     */
    private String takeSpoils(PlayerEntity attacker, PlayerEntity defender, PlayerEconomyEntity defenderEconomy,
                              PlayerMilitaryEntity defenderMil, double lossFraction) {
        StringBuilder text = new StringBuilder();
        long cap = Math.round(incomeService.perTick(defender.getId(), defenderEconomy, defender.getPopularity())
                * warProperties.getPlunderMaxIncomeTicks());
        long plunder = Math.max(0, Math.min(Math.round(defender.getCash() * warProperties.getPlunderShare() * lossFraction), cap));
        if (plunder > 0) {
            defender.setCash(defender.getCash() - plunder);
            attacker.setCash(attacker.getCash() + plunder);
            text.append(" %s plundered $%d.".formatted(attacker.getNation(), plunder));
        }
        if (lossFraction >= warProperties.getLandCaptureLossFraction()) {
            PlayerEconomyEntity attackerEconomy = economy(attacker.getId());
            int start = nationProperties.getStart().getLand();
            int defenderLand = defenderEconomy.land(start);
            if (defenderLand > 0) {
                defenderEconomy.setLandChange(defenderEconomy.getLandChange() - 1);
                attackerEconomy.setLandChange(attackerEconomy.getLandChange() + 1);
                String lostBuilding = clearPlot(defenderEconomy, defenderMil, defenderLand - 1);
                economyRepository.save(defenderEconomy);
                militaryRepository.save(defenderMil);
                economyRepository.save(attackerEconomy);
                text.append(" %s seized a plot of land from %s%s.".formatted(attacker.getNation(), defender.getNation(),
                        lostBuilding == null ? "" : ", and the " + lostBuilding + " on it"));
            }
        }
        return text.toString();
    }

    /**
     * If the loser now has more buildings than land, the plot taken had one on it: their most numerous kind of
     * economy building, or failing those an ICBM/nuke defence battery.
     */
    static String clearPlot(PlayerEconomyEntity economy, PlayerMilitaryEntity military, int land) {
        int buildings = economy.getFarms() + economy.getFactories() + economy.getRobotFactories() + economy.getBanks()
                + economy.getResearchLabs()    // labs stand on land too, but a plot taken never takes a lab
                + military.getAirDefenseBatteries();
        if (buildings <= land) {
            return null;
        }
        int most = Math.max(Math.max(economy.getFarms(), economy.getFactories()),
                Math.max(economy.getRobotFactories(), economy.getBanks()));
        if (most == 0) {
            if (military.getAirDefenseBatteries() == 0) {
                return null;
            }
            military.setAirDefenseBatteries(military.getAirDefenseBatteries() - 1);
            return "nuke defence battery";
        }
        if (economy.getFactories() == most) {
            economy.setFactories(most - 1);
            return "factory";
        }
        if (economy.getBanks() == most) {
            economy.setBanks(most - 1);
            return "bank";
        }
        if (economy.getFarms() == most) {
            economy.setFarms(most - 1);
            return "farm";
        }
        economy.setRobotFactories(most - 1);
        return "robot factory";
    }

    private void applyLosses(PlayerMilitaryEntity mil, CombatOutcome outcome, boolean attackerSide) {
        mil.setInfantry(mil.getInfantry() - lost(outcome, attackerSide, UnitType.INFANTRY));
        mil.setTanks(mil.getTanks() - lost(outcome, attackerSide, UnitType.TANK));
        mil.setStealthBombers(mil.getStealthBombers() - lost(outcome, attackerSide, UnitType.STEALTH_BOMBER));
        mil.setSpecialOps(mil.getSpecialOps() - lost(outcome, attackerSide, UnitType.SPECIAL_OPS));
    }

    /**
     * The defender's drones (missile batteries in the code) fight at home, so they fall like the rest of its army: the
     * same share, won or lost, so no stack of them makes a nation untouchable. Returns how many were lost.
     */
    static int loseDrones(PlayerMilitaryEntity mil, double lossFraction) {
        int drones = mil.getMissileBatteries();
        int lost = Math.min(drones, (int) Math.round(drones * Math.max(0, lossFraction)));
        mil.setMissileBatteries(drones - lost);
        return lost;
    }

    private int lost(CombatOutcome outcome, boolean attackerSide, UnitType type) {
        return attackerSide ? outcome.attackerLost(type) : outcome.defenderLost(type);
    }

    private String headline(PlayerEntity attacker, PlayerEntity defender, CombatOutcome outcome, int dronesLost,
                            BuildingDamageService.Losses buildingsLost, int popularityLost, int armyShare) {
        String ruins = buildingsLost == null || !buildingsLost.any() ? ""
                : " Destroyed in %s: %s.".formatted(defender.getNation(), BuildingDamageService.describe(buildingsLost));
        String morale = popularityLost <= 0 ? ""
                : " %s's people lose faith in their leader (-%d popularity).".formatted(defender.getNation(), popularityLost);
        return "%s attacked %s%s%s. Defender lost %d inf / %d tanks / %d bombers / %d ops%s; attacker lost %d inf / %d tanks / %d bombers / %d ops."
                .formatted(
                        attacker.getNation(), defender.getNation(),
                        armyShare < 100 ? " with %d%% of its army".formatted(armyShare) : "",
                        outcome.isAttackerVictory() ? " and broke through" : " but was repelled",
                        outcome.defenderLost(UnitType.INFANTRY), outcome.defenderLost(UnitType.TANK),
                        outcome.defenderLost(UnitType.STEALTH_BOMBER), outcome.defenderLost(UnitType.SPECIAL_OPS),
                        dronesLost > 0 ? " / %d drones".formatted(dronesLost) : "",
                        outcome.attackerLost(UnitType.INFANTRY), outcome.attackerLost(UnitType.TANK),
                        outcome.attackerLost(UnitType.STEALTH_BOMBER), outcome.attackerLost(UnitType.SPECIAL_OPS))
                + ruins + morale;
    }

    /** The share of each attacking unit type that marches (defensive drone units, missile batteries in the code, defend at home and never march). */
    private CombatForce attackingForce(PlayerMilitaryEntity mil, double share) {
        return CombatForce.builder()
                .infantry((int) Math.round(mil.getInfantry() * share))
                .tanks((int) Math.round(mil.getTanks() * share))
                .stealthBombers((int) Math.round(mil.getStealthBombers() * share))
                .specialOps((int) Math.round(mil.getSpecialOps() * share))
                .missileBatteries(0)
                .build();
    }

    private CombatForce force(PlayerMilitaryEntity mil) {
        return CombatForce.builder()
                .infantry(mil.getInfantry())
                .tanks(mil.getTanks())
                .stealthBombers(mil.getStealthBombers())
                .specialOps(mil.getSpecialOps())
                .missileBatteries(mil.getMissileBatteries())
                .build();
    }

    /** The game's tick now (0 if the game can't be found), for marking who struck whom and when. */
    private long currentTick(PlayerEntity player) {
        return gameRepository.findById(player.getGameId()).map(GameEntity::getCurrentTick).orElse(0L);
    }

    private Instant gameTime(PlayerEntity player) {
        return gameRepository.findById(player.getGameId())
                .map(GameEntity::getGameTime)
                .orElse(Instant.now());
    }

    private PlayerEntity player(UUID playerId) {
        return playerRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player not found: " + playerId));
    }

    private PlayerEconomyEntity economy(UUID playerId) {
        return economyRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player economy not found: " + playerId));
    }

    private PlayerMilitaryEntity military(UUID playerId) {
        return militaryRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player military not found: " + playerId));
    }
}
