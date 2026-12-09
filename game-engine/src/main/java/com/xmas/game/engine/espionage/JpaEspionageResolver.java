package com.xmas.game.engine.espionage;

import com.xmas.game.actions.espionage.EspionageResolver;
import com.xmas.game.actions.espionage.SpyOrder;
import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.config.EspionageProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.domain.Popularity;
import com.xmas.game.engine.economy.BuildingDamageService;
import com.xmas.game.engine.economy.IncomeService;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerEspionageEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.entity.PlayerResearchEntity;
import com.xmas.game.engine.protection.LeaderKillService;
import com.xmas.game.engine.protection.ProtectionService;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerEspionageRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerResearchRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.engine.space.SpaceIntelService;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.xmas.game.engine.palace.PalaceService;

@Slf4j
@Component
@RequiredArgsConstructor
public class JpaEspionageResolver implements EspionageResolver {

    private final PlayerRepository playerRepository;
    private final PlayerEspionageRepository espionageRepository;
    private final PlayerEconomyRepository economyRepository;
    private final PlayerMilitaryRepository militaryRepository;
    private final PlayerResearchRepository researchRepository;
    private final GameRepository gameRepository;
    private final RandomSource random;
    private final EspionageProperties properties;
    private final PopularityProperties popularityProperties;
    private final ResearchModifierService researchModifierService;
    private final ResearchGateway researchGateway;
    private final ProtectionService protectionService;
    private final LeaderKillService leaderKillService;
    private final NewsService newsService;
    private final BuildingDamageService buildingDamageService;
    private final IncomeService incomeService;
    private final PalaceService palaceService;
    private final SpaceIntelService spaceIntelService;

    @Override
    @Transactional
    public void performHeist(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        Attempt attempt = attempt(actorId, targetId, order.spies(), 0.0, 0.0);
        if (!attempt.isSuccess()) {
            recordFailure(actor, target, "a heist", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        long incomeCap = Math.round(incomeService.perTick(targetId, economy(targetId), target.getPopularity())
                * properties.getHeistMaxIncomeTicks());
        long stolen = Math.min(Math.round(target.getCash() * properties.getHeistCashFraction()), incomeCap);
        target.setCash(target.getCash() - stolen);
        target.setPopularity(Popularity.lose(target.getPopularity(), victimPenalty(target, popularityProperties.getHeistVictimPenalty())));
        target.markAttackedBy(actorId, currentTick(target));
        actor.setCash(actor.getCash() + stolen);
        playerRepository.save(actor);
        playerRepository.save(target);
        record(actor, target, "%s pulled off a heist against %s, stealing $%d.".formatted(
                actor.getNation(), target.getNation(), stolen));
    }

    @Override
    @Transactional
    public void performSabotage(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        Attempt attempt = attempt(actorId, targetId, order.spies(), 0.0, 0.0);
        if (!attempt.isSuccess()) {
            recordFailure(actor, target, "sabotage", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        PlayerMilitaryEntity military = military(targetId);
        int infantryLost = scaled(military.getInfantry(), properties.getSabotageFraction());
        int tanksLost = scaled(military.getTanks(), properties.getSabotageFraction());
        military.setInfantry(military.getInfantry() - infantryLost);
        military.setTanks(military.getTanks() - tanksLost);
        militaryRepository.save(military);
        target.setPopularity(Popularity.lose(target.getPopularity(), victimPenalty(target, popularityProperties.getSabotageVictimPenalty())));
        target.markAttackedBy(actorId, currentTick(target));
        playerRepository.save(target);
        palaceService.onSabotaged(targetId);
        record(actor, target, "%s sabotaged %s's forces, destroying %d infantry and %s.".formatted(
                actor.getNation(), target.getNation(), infantryLost, count(tanksLost, "tank", "tanks")));
    }

    @Override
    @Transactional
    public void vandalizePalace(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        Attempt attempt = attempt(actorId, targetId, order.spies(), 0.0, 0.0);
        if (!attempt.isSuccess()) {
            recordFailure(actor, target, "palace vandalism", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        target.markAttackedBy(actorId, currentTick(target));
        playerRepository.save(target);
        palaceService.onVandalized(targetId);
        record(actor, target, "%s's agents vandalized %s's palace.".formatted(actor.getNation(), target.getNation()));
    }

    @Override
    @Transactional
    public void toppleMonument(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        Attempt attempt = attempt(actorId, targetId, order.spies(), 0.0, 0.0);
        if (!attempt.isSuccess()) {
            recordFailure(actor, target, "toppling a monument", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        PlayerEconomyEntity economy = economy(targetId);
        if (economy.getMonuments() < 1) {
            record(actor, target, "%s's agents found no monument left standing in %s.".formatted(
                    actor.getNation(), target.getNation()));
            return;
        }
        economy.setMonuments(economy.getMonuments() - 1);
        economyRepository.save(economy);
        int before = target.getPopularity();
        target.setPopularity(Popularity.lose(before,
                victimPenalty(target, popularityProperties.getMonumentToppledPenalty())));
        target.markAttackedBy(actorId, currentTick(target));
        playerRepository.save(target);
        record(actor, target, "%s's agents toppled a monument in %s (-%d popularity, %d left standing).".formatted(
                actor.getNation(), target.getNation(), before - target.getPopularity(), economy.getMonuments()));
    }

    @Override
    @Transactional
    public void performCyberAttack(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        Attempt attempt = attempt(actorId, targetId, order.spies(), 0.0, 0.0);
        if (!attempt.isSuccess()) {
            recordFailure(actor, target, "a cyber attack", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        PlayerEconomyEntity economy = economy(targetId);
        BuildingDamageService.Losses losses = buildingDamageService.strike(economy, properties.getCyberFraction());
        economyRepository.save(economy);
        target.setPopularity(Popularity.lose(target.getPopularity(), victimPenalty(target, popularityProperties.getCyberVictimPenalty())));
        target.markAttackedBy(actorId, currentTick(target));
        playerRepository.save(target);
        record(actor, target, "%s's cyber attack crippled %s's economy, destroying %s."
                .formatted(actor.getNation(), target.getNation(), BuildingDamageService.describe(losses)));
    }

    @Override
    @Transactional
    public void stealTechnology(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        Attempt attempt = attempt(actorId, targetId, order.spies(), 0.0, 0.0);
        if (!attempt.isSuccess()) {
            recordFailure(actor, target, "technology theft", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        // One level of one tech the target is ahead in, picked at random.
        List<ActionType> ahead = researchRepository.findByPlayerId(targetId).stream()
                .filter(r -> r.getLevel() > researchGateway.level(actorId, r.getResearchType()))
                .map(PlayerResearchEntity::getResearchType)
                .sorted()
                .toList();
        if (ahead.isEmpty()) {
            record(actor, target, "%s infiltrated %s but found no new technology to steal.".formatted(
                    actor.getNation(), target.getNation()));
            return;
        }
        ActionType stolen = ahead.get(Math.min(ahead.size() - 1, (int) (random.nextDouble() * ahead.size())));
        researchGateway.advanceResearch(actorId, stolen);
        record(actor, target, "%s stole %s (level %d) from %s.".formatted(
                actor.getNation(), stolen, researchGateway.level(actorId, stolen), target.getNation()));
    }

    @Override
    @Transactional
    public void gatherIntelligence(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        Attempt attempt = attempt(actorId, targetId, order.spies(), 0.0, 0.0);
        if (!attempt.isSuccess()) {
            recordFailure(actor, target, "an intelligence operation", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        // A clean success: the target never learns. Clarity sets how tight the ranges are.
        newsService.record(actor.getGameId(), NewsType.ESPIONAGE, NewsVisibility.ACTOR_ONLY, actorId, targetId,
                buildReport(target, targetId, attempt.getSuccessChance()), gameTime(actor));
    }

    @Override
    @Transactional
    public void infiltrateSpaceProgram(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        Attempt attempt = attempt(actorId, targetId, order.spies(), 0.0, 0.0);
        if (!attempt.isSuccess()) {
            recordFailure(actor, target, "an infiltration of the space programme", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        // Like recon, a clean success goes unnoticed. Watching the pad from orbit sharpens the report.
        double clarity = attempt.getSuccessChance()
                + (spaceIntelService.hasSatelliteIntel(actorId, targetId) ? properties.getSatelliteSpaceIntelBonus() : 0.0);
        newsService.record(actor.getGameId(), NewsType.ESPIONAGE, NewsVisibility.ACTOR_ONLY, actorId, targetId,
                spaceIntelService.report(target, Math.min(1.0, clarity), properties.getReconMaxUncertainty(), random),
                gameTime(actor));
    }

    private String buildReport(PlayerEntity target, UUID targetId, double clarity) {
        double fraction = properties.getReconMaxUncertainty() * (1 - clarity);
        PlayerMilitaryEntity mil = military(targetId);
        PlayerEconomyEntity eco = economy(targetId);
        StringBuilder techs = new StringBuilder();
        for (PlayerResearchEntity r : researchRepository.findByPlayerId(targetId)) {
            if (random.nextDouble() < clarity) {
                techs.append(techs.isEmpty() ? "" : ", ").append(r.getResearchType()).append(" L").append(r.getLevel());
            }
        }
        return ("INTEL on %s (%.0f%% confidence) — Army: infantry %s, tanks %s, stealth bombers %s, special ops %s, "
                + "nuke defence %s, defensive drone units %s. Economy: farms %s, factories %s, robot factories %s, "
                + "banks %s, monuments %s. Tech detected: %s.").formatted(
                target.getNation(), clarity * 100,
                range(mil.getInfantry(), fraction), range(mil.getTanks(), fraction),
                range(mil.getStealthBombers(), fraction), range(mil.getSpecialOps(), fraction),
                range(mil.getAirDefenseBatteries(), fraction), range(mil.getMissileBatteries(), fraction),
                range(eco.getFarms(), fraction), range(eco.getFactories(), fraction),
                range(eco.getRobotFactories(), fraction), range(eco.getBanks(), fraction), range(eco.getMonuments(), fraction),
                techs.isEmpty() ? "none" : techs.toString());
    }

    private String range(int value, double fraction) {
        int halfWidth = (int) Math.round(value * fraction);
        return Math.max(0, value - halfWidth) + "-" + (value + halfWidth);
    }

    @Override
    @Transactional
    public void assassinateLeader(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        int threshold = popularityProperties.getVulnerabilityThreshold();
        boolean vulnerable = target.getPopularity() < threshold;
        // The less popular the leader, the easier the kill: just under the threshold it is a long shot.
        double exposure = vulnerable ? assassinationExposure(target.getPopularity(), threshold) : 1.0;
        Attempt attempt = attempt(actorId, targetId, order.spies(), protectionService.defenseScore(targetId), 0.0, exposure);
        boolean success = vulnerable && attempt.isSuccess();

        if (!success) {
            recordFailure(actor, target, "an assassination", attempt.getSpiesCaught(), order.falseFlag());
            return;
        }
        leaderKillService.attemptKill(actor, target, NewsType.ESPIONAGE, "assassination");
    }

    /**
     * How exposed a vulnerable leader is: 1 - popularity / (threshold + 1). At 0% popularity the spies' odds
     * stand; with a threshold of 25, a leader at 24% leaves them under 8% of their usual chance.
     */
    static double assassinationExposure(int popularity, int threshold) {
        return Math.max(0.0, 1.0 - (double) popularity / (threshold + 1));
    }

    /** The outcome of one spy operation. */
    @Value
    private static class Attempt {
        boolean success;
        int spiesCaught;
        double successChance;
    }

    /**
     * Rolls a spy operation: attack (spies, Cryptography, extra agents) against defense
     * (counter-intel, Counter-Intelligence Doctrine, extra protection). On failure each of
     * the actor's spies may be caught; they are removed here.
     */
    @Override
    @Transactional
    public void stokeInsurgency(UUID actorId, UUID targetId, SpyOrder order) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        PlayerEspionageEntity actorEsp = espionage(actorId);
        PlayerEspionageEntity targetEsp = espionage(targetId);
        int spies = Math.min(order.spies(), actorEsp.getSpies());   // only the spies sent take to the streets
        int police = targetEsp.getCounterIntel();
        if (police == 0) {
            record(actor, target, "%s stoked an insurgency in %s, but it had no secret police to fight.".formatted(
                    actor.getNation(), target.getNation()));
            return;
        }
        // A street battle by headcount: each side's losses scale with the other side's share, so on
        // average both lose k x spies x police / (spies + police). A wall bleeds as fast as the spies.
        double k = properties.getInsurgencyCasualtyScale();
        double spyShare = (double) spies / (spies + police);
        int policeKilled = Math.min(police, (int) Math.round(police * k * spyShare * (0.5 + random.nextDouble())));
        int spiesLost = Math.min(spies, (int) Math.round(spies * k * (1 - spyShare) * (0.5 + random.nextDouble())));
        targetEsp.setCounterIntel(police - policeKilled);
        target.markAttackedBy(actorId, currentTick(target));
        playerRepository.save(target);
        actorEsp.setSpies(actorEsp.getSpies() - spiesLost);
        espionageRepository.save(targetEsp);
        espionageRepository.save(actorEsp);
        record(actor, target, "%s stoked an insurgency in %s: the mob killed %s of the secret police%s.".formatted(
                actor.getNation(), target.getNation(), count(policeKilled, "officer", "officers"),
                spiesLost == 0 ? ", and every spy got away"
                        : " and %s died in the fighting".formatted(count(spiesLost, "spy", "spies"))));
    }

    private Attempt attempt(UUID actorId, UUID targetId, int sent, double extraDefense, double extraAttack) {
        return attempt(actorId, targetId, sent, extraDefense, extraAttack, 1.0);
    }

    /**
     * As above, with the success chance multiplied by {@code chanceFactor} (capture odds are unchanged). Only the
     * spies sent take part (fewer if some were lost since the order), and only they can be caught.
     */
    private Attempt attempt(UUID actorId, UUID targetId, int sent, double extraDefense, double extraAttack,
                            double chanceFactor) {
        PlayerEspionageEntity actorEsp = espionage(actorId);
        int spies = Math.min(sent, actorEsp.getSpies());
        double attack = spies * researchModifierService.espionageMultiplier(actorId) + extraAttack;
        double defense = espionage(targetId).getCounterIntel()
                * researchModifierService.counterIntelMultiplier(targetId) + extraDefense;
        double chance = CovertOdds.successChance(attack, defense, properties.getBaseResistance()) * chanceFactor;
        if (random.nextDouble() < chance) {
            return new Attempt(true, 0, chance);
        }
        int caught = CovertOdds.spiesCaught(spies,
                CovertOdds.captureChance(attack, defense, properties.getSpyCaptureRate()), random);
        if (caught > 0) {
            actorEsp.setSpies(actorEsp.getSpies() - caught);
            espionageRepository.save(actorEsp);
        }
        return new Attempt(false, caught, chance);
    }

    private void record(PlayerEntity actor, PlayerEntity target, String headline) {
        newsService.record(actor.getGameId(), NewsType.ESPIONAGE, NewsVisibility.INVOLVED_ONLY,
                actor.getId(), target.getId(), headline, gameTime(actor));
        log.info("Espionage by {} against {} succeeded", actor.getId(), target.getId());
    }

    /**
     * News for a failed operation. Caught spies give the attacker away; if nobody was caught
     * the target only learns that someone tried, and the attacker hears it went unnoticed.
     */
    private void recordFailure(PlayerEntity actor, PlayerEntity target, String operation, int spiesCaught,
                               boolean falseFlag) {
        Instant when = gameTime(actor);
        if (spiesCaught > 0 && falseFlag) {
            // The planted evidence points at a handful of nations, perhaps the true sender among them.
            String suspects = orList(suspects(actor, target).stream().map(p -> String.valueOf(p.getNation())).toList());
            newsService.record(actor.getGameId(), NewsType.ESPIONAGE, NewsVisibility.INVOLVED_ONLY,
                    null, target.getId(),
                    "%s's secret police caught %s attempting %s. The evidence points to %s.".formatted(
                            target.getNation(), count(spiesCaught, "spy", "spies"), operation, suspects),
                    when);
            newsService.record(actor.getGameId(), NewsType.ESPIONAGE, NewsVisibility.ACTOR_ONLY,
                    actor.getId(), target.getId(),
                    "%s against %s failed and %s caught, but your false flag held: they suspect %s.".formatted(
                            capitalize(operation), target.getNation(),
                            spiesCaught == 1 ? "1 of your spies was" : spiesCaught + " of your spies were", suspects),
                    when);
            return;
        }
        if (spiesCaught > 0) {
            newsService.record(actor.getGameId(), NewsType.ESPIONAGE, NewsVisibility.INVOLVED_ONLY,
                    actor.getId(), target.getId(),
                    "%s's secret police caught %s from %s attempting %s.".formatted(target.getNation(),
                            count(spiesCaught, "spy", "spies"), actor.getNation(), operation),
                    when);
            return;
        }
        newsService.record(actor.getGameId(), NewsType.ESPIONAGE, NewsVisibility.INVOLVED_ONLY,
                null, target.getId(),
                "Foreign agents attempted %s against %s and failed.".formatted(operation, target.getNation()),
                when);
        newsService.record(actor.getGameId(), NewsType.ESPIONAGE, NewsVisibility.ACTOR_ONLY,
                actor.getId(), target.getId(),
                "%s against %s failed. None of your spies were caught.".formatted(
                        capitalize(operation), target.getNation()),
                when);
    }

    /**
     * Up to falseFlagSuspects nations a false flag points at: drawn at random from every nation still in the game
     * except the target, so the true sender may or may not be among them. In nation order, which gives nothing away.
     */
    private List<PlayerEntity> suspects(PlayerEntity actor, PlayerEntity target) {
        List<PlayerEntity> pool = new java.util.ArrayList<>(playerRepository.findByGameId(actor.getGameId()).stream()
                .filter(p -> !p.isAdmin() && !p.isEliminated() && !p.getId().equals(target.getId()))
                .toList());
        List<PlayerEntity> picked = new java.util.ArrayList<>();
        while (!pool.isEmpty() && picked.size() < properties.getFalseFlagSuspects()) {
            picked.add(pool.remove(Math.min(pool.size() - 1, (int) (random.nextDouble() * pool.size()))));
        }
        picked.sort(java.util.Comparator.comparing(p -> String.valueOf(p.getNation())));
        return picked;
    }

    /** "A", "A or B", "A, B or C". */
    private static String orList(List<String> names) {
        if (names.size() <= 1) {
            return names.isEmpty() ? "nobody" : names.get(0);
        }
        return String.join(", ", names.subList(0, names.size() - 1)) + " or " + names.get(names.size() - 1);
    }

    /** "1 tank", "3 tanks". */
    private static String count(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    private static String capitalize(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private int scaled(int units, double fraction) {
        return Math.min(units, (int) Math.round(units * fraction));
    }

    private int victimPenalty(PlayerEntity target, int basePenalty) {
        return target.popularityLoss(
                (int) Math.round(basePenalty * researchModifierService.popularityDamageMultiplier(target.getId())));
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

    private PlayerEspionageEntity espionage(UUID playerId) {
        return espionageRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player espionage not found: " + playerId));
    }

    private PlayerMilitaryEntity military(UUID playerId) {
        return militaryRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player military not found: " + playerId));
    }

    private PlayerEconomyEntity economy(UUID playerId) {
        return economyRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player economy not found: " + playerId));
    }
}
