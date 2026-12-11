package com.xmas.game.engine.specialweapon;

import com.xmas.game.actions.specialweapon.SpecialWeaponResolver;
import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.config.SpecialWeaponProperties;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.economy.BuildingDamageService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.xmas.game.engine.palace.PalaceService;

@Slf4j
@Component
@RequiredArgsConstructor
public class JpaSpecialWeaponResolver implements SpecialWeaponResolver {

    private final PlayerRepository playerRepository;
    private final PlayerMilitaryRepository militaryRepository;
    private final PlayerEconomyRepository economyRepository;
    private final GameRepository gameRepository;
    private final RandomSource random;
    private final SpecialWeaponProperties properties;
    private final PopularityProperties popularityProperties;
    private final ResearchModifierService researchModifierService;
    private final NewsService newsService;
    private final BuildingDamageService buildingDamageService;
    private final PalaceService palaceService;
    private final com.xmas.game.engine.repository.PlayerProtectionRepository protectionRepository;
    private final com.xmas.game.engine.repository.PlayerEspionageRepository espionageRepository;
    private final com.xmas.game.engine.repository.PlayerRelationRepository relationRepository;

    /** Both sides of a nuclear launch go to DEFCON 1 the moment the warheads fly (free, and told to the world). */
    @Override
    @Transactional
    public void onLaunch(UUID actorId, UUID targetId) {
        for (PlayerEntity player : List.of(player(actorId), player(targetId))) {
            if (player.getDefcon() == 1) {
                continue;
            }
            player.setDefcon(1);
            playerRepository.save(player);
            newsService.record(player.getGameId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, player.getId(), null,
                    "%s goes to DEFCON 1 as nuclear warheads fly: nuclear war is imminent.".formatted(player.getNation()),
                    gameTime(player));
        }
    }

    @Override
    @Transactional
    public void launch(UUID actorId, UUID targetId, int warheads, boolean fusion) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        PlayerMilitaryEntity targetMilitary = military(targetId);
        PlayerEconomyEntity targetEconomy = economy(targetId);

        double interception = properties.interception(targetMilitary.getAirDefenseBatteries());

        int effectiveWarheads = warheads * researchModifierService.warheadMultiplier(actorId);
        int landed = 0;
        for (int i = 0; i < effectiveWarheads; i++) {
            if (random.nextDouble() >= interception) {
                landed++;
            }
        }

        double perWarhead = fusion ? properties.getFusionDestructionPerWarhead() : properties.getDestructionPerWarhead();
        double destruction = Math.min(1.0, landed * perWarhead);
        List<String> killed = new ArrayList<>();
        BuildingDamageService.Losses buildings = applyDestruction(targetEconomy, targetMilitary, destruction, killed);
        killAgents(targetId, destruction, killed);
        economyRepository.save(targetEconomy);
        militaryRepository.save(targetMilitary);
        int popularityLost = applyStrikePopularity(actor.getGameId(), actorId, targetId, fusion, landed > 0);
        boolean bunkerLost = false;
        if (landed > 0) {
            palaceService.onNuked(targetId, landed * (fusion ? properties.getFusionPalaceDamageMultiplier() : 1),
                    actor.getNation());
            // The bunkers sheltered the people from this strike; one of them does not survive it.
            bunkerLost = destroyOneBunker(targetId);
        }

        int intercepted = effectiveWarheads - landed;
        // The damage report, one sentence per kind of loss (the target's impact card shows each on its own line).
        StringBuilder report = new StringBuilder();
        if (buildings != null && buildings.any()) {
            report.append(" Destroyed: %s.".formatted(BuildingDamageService.describe(buildings)));
        }
        if (!killed.isEmpty()) {
            report.append(" Killed: %s.".formatted(andList(killed)));
        }
        if (popularityLost > 0) {
            report.append(" %s's people lost %d popularity.".formatted(target.getNation(), popularityLost));
        }
        if (bunkerLost) {
            report.append(" One of %s's bunkers was destroyed.".formatted(target.getNation()));
        }
        relationRepository.recordBattle(actorId, targetId);
        newsService.record(actor.getGameId(), NewsType.ATTACK, NewsVisibility.PUBLIC, actorId, targetId,
                "%s launched %d %swarhead(s) (%d incoming) at %s: %d intercepted, %d struck home.%s".formatted(
                        actor.getNation(), warheads, fusion ? "thermonuclear " : "", effectiveWarheads,
                        target.getNation(), intercepted, landed, report),
                gameTime(actor));
        log.info("Special weapon strike {} -> {}: {} of {} landed", actorId, targetId, landed, warheads);
    }

    /**
     * The most popularity one strike can cost this launcher, whatever happens to it: everything
     * {@link #applyStrikePopularity} charges an attacker with no bunker left, after Propaganda Ministry. The client
     * uses it to refuse a launch that would topple the launcher's own government.
     */
    public int launcherWorstCase(UUID attackerId, boolean fusion) {
        return (int) Math.round(popularityProperties.strikeLauncherWorstCase(fusion)
                * researchModifierService.popularityDamageMultiplier(attackerId));
    }

    /**
     * A strike that lands shakes every nation, the target most; the attacker always pays for launching. If every
     * warhead was shot down, nobody but the attacker loses anything. Returns what the target lost.
     */
    private int applyStrikePopularity(java.util.UUID gameId, java.util.UUID attackerId, java.util.UUID defenderId,
                                      boolean fusion, boolean struck) {
        int defenderLost = 0;
        for (PlayerEntity player : playerRepository.findByGameId(gameId)) {
            if (player.isAdmin() || player.isEliminated()) {
                continue;
            }
            if (!struck && !player.getId().equals(attackerId)) {
                continue;   // all shot down: no fallout, no fear
            }
            // What the people suffer (fallout and fear) can be sheltered in bunkers; an aggressor's disgrace cannot.
            // PopularityProperties.strikeLauncherWorstCase must stay the attacker's maximum here: the client uses it
            // to stop a leader launching a strike that would topple their own government.
            double sheltered = !struck ? 0 : popularityProperties.strikeGlobalDrop(fusion);
            if (struck && player.getId().equals(defenderId)) {
                sheltered += popularityProperties.strikeVictimPenalty(fusion);
            }
            double drop = sheltered * (1 - bunkerShield(player.getId()));
            if (player.getId().equals(attackerId)) {
                drop += popularityProperties.strikeAttackerPenalty(fusion);
            }
            int effectiveDrop = (int) Math.round(drop * researchModifierService.popularityDamageMultiplier(player.getId()));
            int before = player.getPopularity();
            player.setPopularity(com.xmas.game.engine.domain.Popularity.lose(before, player.popularityLoss(effectiveDrop)));
            if (player.getId().equals(defenderId)) {
                defenderLost = before - player.getPopularity();
                if (struck) {
                    player.markAttackedBy(attackerId, currentTick(player));
                }
            }
            playerRepository.save(player);
        }
        return defenderLost;
    }

    /** A strike that lands costs its target one secret bunker (bystanders keep theirs). True if one was lost. */
    private boolean destroyOneBunker(UUID playerId) {
        return protectionRepository.findById(playerId)
                .filter(p -> p.getBunkers() > 0)
                .map(p -> {
                    p.setBunkers(p.getBunkers() - 1);
                    protectionRepository.save(p);
                    return true;
                })
                .orElse(false);
    }

    /** Share of nuke popularity loss this nation's secret bunkers shelter it from. */
    private double bunkerShield(UUID playerId) {
        int bunkers = protectionRepository.findById(playerId).map(p -> p.getBunkers()).orElse(0);
        return Math.min(properties.getBunkerMaxPopularityShield(), bunkers * properties.getBunkerPopularityShield());
    }

    /**
     * Buildings roll against the blast by fragility; ground forces and defensive drone units (missile batteries in the
     * code) lose a straight fraction, bombers and special ops a hardened share of it. Returns the buildings
     * lost (null if nothing landed) and adds the units killed to {@code killed}.
     */
    private BuildingDamageService.Losses applyDestruction(PlayerEconomyEntity economy, PlayerMilitaryEntity military,
                                                          double fraction, List<String> killed) {
        if (fraction <= 0) {
            return null;
        }
        BuildingDamageService.Losses buildings = buildingDamageService.strike(economy, military, fraction);
        double hardened = fraction * properties.getHardenedUnitLossShare();
        int infantry = military.getInfantry();
        int tanks = military.getTanks();
        int bombers = military.getStealthBombers();
        int ops = military.getSpecialOps();
        int drones = military.getMissileBatteries();
        military.setInfantry(reduce(infantry, fraction));
        military.setTanks(reduce(tanks, fraction));
        military.setStealthBombers(reduce(bombers, hardened));
        military.setSpecialOps(reduce(ops, hardened));
        military.setMissileBatteries(reduce(drones, fraction));
        addKilled(killed, infantry - military.getInfantry(), "infantry", "infantry");
        addKilled(killed, tanks - military.getTanks(), "tank", "tanks");
        addKilled(killed, bombers - military.getStealthBombers(), "stealth bomber", "stealth bombers");
        addKilled(killed, ops - military.getSpecialOps(), "special ops unit", "special ops");
        addKilled(killed, drones - military.getMissileBatteries(), "defensive drone unit", "defensive drone units");
        return buildings;
    }

    private static void addKilled(List<String> killed, int n, String one, String many) {
        if (n > 0) {
            killed.add(n + " " + (n == 1 ? one : many));
        }
    }

    /** "a", "a and b", "a, b and c". */
    private static String andList(List<String> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }

    /** Spies and secret police die in the blast like the troops do: the same share. Adds them to {@code killed}. */
    private void killAgents(UUID playerId, double fraction, List<String> killed) {
        if (fraction <= 0) {
            return;
        }
        espionageRepository.findById(playerId).ifPresent(espionage -> {
            int spies = espionage.getSpies();
            int police = espionage.getCounterIntel();
            espionage.setSpies(reduce(spies, fraction));
            espionage.setCounterIntel(reduce(police, fraction));
            espionageRepository.save(espionage);
            addKilled(killed, spies - espionage.getSpies(), "spy", "spies");
            addKilled(killed, police - espionage.getCounterIntel(), "secret police officer", "secret police");
        });
    }

    private int reduce(int units, double fraction) {
        return units - Math.min(units, (int) Math.round(units * fraction));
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


    private PlayerMilitaryEntity military(UUID playerId) {
        return militaryRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player military not found: " + playerId));
    }

    private PlayerEconomyEntity economy(UUID playerId) {
        return economyRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player economy not found: " + playerId));
    }
}
