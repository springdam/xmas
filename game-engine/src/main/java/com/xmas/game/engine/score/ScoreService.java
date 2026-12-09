package com.xmas.game.engine.score;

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
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The leaderboard score: what a nation has built up, priced at today's catalog prices. The palace counts
 * {@code game.palace.score-weight} times its value (2.5); everything else counts once: completed research (every level
 * reached), the army (every unit type, warheads and satellites included), buildings, land gained beyond the start,
 * the parts of the Mars rocket built so far, and spies plus counter-intelligence agents. Cash never counts.
 *
 * <p>Once a nation launches for Mars and wins, it and every other nation in its alliance also get
 * {@code game.score.mars-alliance-bonus} ($1M). Alliances are frozen once the game ends, so the alliance counts as
 * it stood at the launch. Every nation in an alliance of two or more also gets
 * {@code game.score.alliance-member-bonus} ($500k) for as long as it stays in, and every nation it brought down is
 * worth {@code game.score.defeat-bonus} ($1M; see {@link DefeatCreditService}).
 */
@Service
@RequiredArgsConstructor
public class ScoreService {

    private final PalaceService palaceService;
    private final PalaceProperties palaceProperties;
    private final ResearchProperties researchProperties;
    private final ActionDefinitionCatalog catalog;
    private final PlayerEconomyRepository economyRepository;
    private final PlayerMilitaryRepository militaryRepository;
    private final PlayerSpecialWeaponsRepository specialWeaponsRepository;
    private final PlayerEspionageRepository espionageRepository;
    private final PlayerResearchRepository researchRepository;
    private final PlayerSpacePartRepository spacePartRepository;
    private final ScoreProperties scoreProperties;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final AllianceMemberRepository allianceMemberRepository;

    /** The score, part by part. */
    public record Breakdown(long palace, long research, long army, long buildings, long land, long space,
                            long intelligence, long alliance, long defeats, long marsVictory) {

        public long total() {
            return palace + research + army + buildings + land + space + intelligence + alliance + defeats
                    + marsVictory;
        }
    }

    @Transactional(readOnly = true)
    public long score(UUID playerId) {
        return breakdown(playerId).total();
    }

    @Transactional(readOnly = true)
    public Breakdown breakdown(UUID playerId) {
        PlayerEconomyEntity economy = economyRepository.findById(playerId).orElse(null);
        PlayerEntity player = playerRepository.findById(playerId).orElse(null);
        return new Breakdown(
                Math.round(palaceService.value(playerId) * palaceProperties.getScoreWeight()),
                research(researchRepository.findByPlayerId(playerId)),
                army(militaryRepository.findById(playerId).orElse(null),
                        specialWeaponsRepository.findById(playerId).orElse(null)),
                buildings(economy),
                land(economy),
                space(spacePartRepository.findByPlayerId(playerId)),
                intelligence(espionageRepository.findById(playerId).orElse(null)),
                alliance(playerId),
                player == null ? 0 : player.getDefeats() * scoreProperties.getDefeatBonus(),
                marsVictory(player));
    }

    /** The bonus for belonging to an alliance, once it has at least one other member. */
    private long alliance(UUID playerId) {
        boolean allied = allianceMemberRepository.findByPlayerId(playerId)
                .map(member -> allianceMemberRepository.findByAllianceId(member.getAllianceId()).size() > 1)
                .orElse(false);
        return allied ? scoreProperties.getAllianceMemberBonus() : 0;
    }

    /** The bonus for the Mars winner and its allies; nothing while the game is undecided. */
    private long marsVictory(PlayerEntity player) {
        if (player == null) {
            return 0;
        }
        UUID playerId = player.getId();
        UUID winnerId = gameRepository.findById(player.getGameId())
                .map(GameEntity::getWinnerPlayerId)
                .orElse(null);
        if (winnerId == null) {
            return 0;
        }
        if (winnerId.equals(playerId)) {
            return scoreProperties.getMarsAllianceBonus();
        }
        Optional<UUID> winnersAlliance = allianceMemberRepository.findByPlayerId(winnerId)
                .map(AllianceMemberEntity::getAllianceId);
        boolean ally = winnersAlliance.isPresent() && Objects.equals(winnersAlliance,
                allianceMemberRepository.findByPlayerId(playerId).map(AllianceMemberEntity::getAllianceId));
        return ally ? scoreProperties.getMarsAllianceBonus() : 0;
    }

    /** Each tech at the price of every level reached. */
    private long research(List<PlayerResearchEntity> techs) {
        long total = 0;
        for (PlayerResearchEntity tech : techs) {
            ActionDefinition definition = definition(tech.getResearchType());
            if (definition == null) {
                continue;
            }
            for (int level = 1; level <= tech.getLevel(); level++) {
                total += definition.costForLevel(level);
            }
        }
        return total;
    }

    private long army(PlayerMilitaryEntity military, PlayerSpecialWeaponsEntity weapons) {
        long total = 0;
        if (military != null) {
            total += price(ActionType.RECRUIT_INFANTRY, military.getInfantry())
                    + price(ActionType.RECRUIT_TANK, military.getTanks())
                    + price(ActionType.BUILD_MISSILE_BATTERY, military.getMissileBatteries())
                    + price(ActionType.BUILD_AIR_DEFENSE_BATTERY, military.getAirDefenseBatteries())
                    + price(ActionType.BUILD_STEALTH_BOMBER, military.getStealthBombers())
                    + price(ActionType.RECRUIT_SPECIAL_OPS, military.getSpecialOps())
                    + price(ActionType.BUILD_NUCLEAR_SUB, military.getNuclearSubs());
        }
        if (weapons != null) {
            total += price(ActionType.BUILD_NUKE, weapons.getNukes())
                    + price(ActionType.BUILD_FUSION_NUKE, weapons.getFusionNukes())
                    + price(ActionType.BUILD_ESPIONAGE_SATELLITE, weapons.getEspionageSatellites());
        }
        return total;
    }

    /** Economy buildings, monuments and radars; research labs at their rising prices (the first one is free). */
    private long buildings(PlayerEconomyEntity economy) {
        if (economy == null) {
            return 0;
        }
        long total = price(ActionType.BUILD_FARM, economy.getFarms())
                + price(ActionType.BUILD_FACTORY, economy.getFactories())
                + price(ActionType.BUILD_ROBOT_FACTORY, economy.getRobotFactories())
                + price(ActionType.BUILD_BANK, economy.getBanks())
                + price(ActionType.BUILD_MONUMENT, economy.getMonuments())
                + price(ActionType.BUILD_EARLY_WARNING_RADAR, economy.getEarlyWarningRadars());
        List<Long> labPrices = researchProperties.getResearchLabPrices();
        for (int lab = 2; lab <= economy.getResearchLabs() && !labPrices.isEmpty(); lab++) {
            total += labPrices.get(Math.min(lab - 2, labPrices.size() - 1));
        }
        return total;
    }

    /** Plots gained beyond the start, reclaimed from the sea or won in battle, at the price of reclaiming one. */
    private long land(PlayerEconomyEntity economy) {
        if (economy == null) {
            return 0;
        }
        return price(ActionType.RECLAIM_LAND, Math.max(0, economy.getLandReclaimed() + economy.getLandChange()));
    }

    private long space(List<PlayerSpacePartEntity> parts) {
        return parts.stream().mapToLong(part -> price(part.getPart(), 1)).sum();
    }

    private long intelligence(PlayerEspionageEntity espionage) {
        if (espionage == null) {
            return 0;
        }
        return price(ActionType.HIRE_SPIES, espionage.getSpies())
                + price(ActionType.HIRE_COUNTER_INTEL, espionage.getCounterIntel());
    }

    private long price(ActionType type, int count) {
        if (count <= 0) {
            return 0;
        }
        ActionDefinition definition = definition(type);
        return definition == null ? 0 : definition.getCostCash() * count;
    }

    /** Null for an action this server doesn't offer (it then adds nothing). */
    private ActionDefinition definition(ActionType type) {
        try {
            return catalog.getDefinition(type);
        } catch (BadRequestException e) {
            return null;
        }
    }
}
