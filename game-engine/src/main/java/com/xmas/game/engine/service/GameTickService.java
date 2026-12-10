package com.xmas.game.engine.service;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.ActionHandler;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.actions.service.ActionHandlerRegistry;
import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.domain.Popularity;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PendingActionEntity;
import com.xmas.game.engine.economy.IncomeService;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerEspionageEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.military.UpkeepService;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerEspionageRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.un.UnService;
import com.xmas.game.engine.worldevent.WorldEventService;

@Slf4j
@Service
@RequiredArgsConstructor
public class GameTickService {

    private final GameRepository gameRepository;
    private final PlayerRepository playerRepository;
    private final PlayerEconomyRepository economyRepository;
    private final PendingActionRepository pendingActionRepository;
    private final IncomeService incomeService;
    private final ActionHandlerRegistry handlerRegistry;
    private final ActionDefinitionCatalog definitionCatalog;
    private final ResearchModifierService researchModifierService;
    private final PopularityProperties popularityProperties;
    private final NewsService newsService;
    private final PlayerMilitaryRepository militaryRepository;
    private final UpkeepService upkeepService;
    private final PalaceService palaceService;
    private final UnService unService;
    private final WorldEventService worldEventService;
    private final GameClockProperties clockProperties;
    private final com.xmas.game.engine.specialweapon.LastStandService lastStandService;
    private final PlayerEspionageRepository espionageRepository;
    private final com.xmas.game.engine.alliance.AllianceService allianceService;
    private final com.xmas.game.engine.score.DefeatCreditService defeatCreditService;

    @Transactional
    public void tick() {
        List<GameEntity> running = gameRepository.findByStatus(GameStatus.RUNNING);
        if (running.isEmpty()) {
            return;
        }
        for (GameEntity game : running) {
            advance(game);
            processPlayers(game);
            unService.onTick(game);
            allianceService.onTick(game);   // fallen nations leave their alliance
        }
        resolveDueActions();
    }

    private void advance(GameEntity game) {
        // The game's speed follows the clock: timers shown to players and action durations use this.
        if (game.getTickDurationMillis() != clockProperties.getTickMillis()) {
            log.info("Game {} now ticks every {} ms (was {})", game.getId(), clockProperties.getTickMillis(),
                    game.getTickDurationMillis());
            game.setTickDurationMillis(clockProperties.getTickMillis());
        }
        game.setCurrentTick(game.getCurrentTick() + 1);
        game.setGameTime(game.getGameTime().plusMillis(game.getTickDurationMillis()));
        gameRepository.save(game);
    }

    /**
     * The people settle at a rest point (50, raised 5 per monument). Above it, contented people grow
     * restless and popularity drifts down, faster the higher it is. Below it, monuments pull it back
     * up, faster the more there are; without monuments it stays where it is.
     */
    void unrest(GameEntity game, PlayerEntity player, int monuments) {
        int pop = player.getPopularity();
        int rest = popularityProperties.restPoint(monuments);
        long tick = game.getCurrentTick();
        if (pop > popularityProperties.getHighUnrestAbove() || pop > rest) {
            long every = pop > popularityProperties.getHighUnrestAbove()
                    ? popularityProperties.getHighUnrestTicks() : popularityProperties.getUnrestTicks();
            if (tick % every == 0) {
                player.setPopularity(Popularity.lose(pop, 1));
            }
        } else if (pop < rest && monuments > 0) {
            long every = Math.max(1, popularityProperties.getMonumentRecoveryTicks() / monuments);
            if (tick % every == 0) {
                player.setPopularity(Popularity.change(pop, 1, researchModifierService.popularityCapBonus(player.getId())));
            }
        }
    }

    private void processPlayers(GameEntity game) {
        for (PlayerEntity player : playerRepository.findByGameId(game.getId())) {
            if (player.isAdmin() || player.isEliminated()) {
                continue;
            }
            if (player.getPopularity() <= Popularity.MIN) {
                // No one left to support the leader.
                overthrow(game, player, "%s's people rose up and toppled their leader: popularity hit zero.");
                continue;
            }
            PlayerEconomyEntity economy = economyRepository.findById(player.getId()).orElse(null);
            unrest(game, player, economy == null ? 0 : economy.getMonuments());
            palaceService.onTick(game, player);
            if (player.getPopularityBoostCount() > 0
                    && game.getCurrentTick() % popularityProperties.getBoostRecoveryTicks() == 0) {
                player.setPopularityBoostCount(player.getPopularityBoostCount() - 1);
            }
            if (player.getWarStrain() > 0
                    && game.getCurrentTick() % popularityProperties.getWarStrainRecoveryTicks() == 0) {
                player.setWarStrain(player.getWarStrain() - 1);
            }
            if (economy == null) {
                continue;
            }
            long interest = incomeService.interestPerTick(economy, player.getCash(), game.getTickDurationMillis());
            long income = incomeService.perTick(player.getId(), economy, player.getPopularity(),
                    worldEventService.yieldFactors(game, player.getId()));
            player.setCash(player.getCash() + interest);
            player.setCash(player.getCash() + Math.round(income * unService.incomeFactor(game, player.getId()) * worldEventService.incomeFactor(game, player.getId())));
            payUpkeep(game, player);
            playerRepository.save(player);
        }
    }

    /**
     * Pays the army and the spies and secret police from the treasury; if the money runs out, cash stops at zero and
     * troops, spies and police desert.
     */
    private void payUpkeep(GameEntity game, PlayerEntity player) {
        PlayerMilitaryEntity military = militaryRepository.findById(player.getId()).orElse(null);
        PlayerEspionageEntity espionage = espionageRepository.findById(player.getId()).orElse(null);
        if (military == null && espionage == null) {
            return;
        }
        long upkeep = upkeepService.perTick(military, espionage);
        if (player.getCash() >= upkeep) {
            player.setCash(player.getCash() - upkeep);
            return;
        }
        player.setCash(0);
        UpkeepService.Deserters deserters = upkeepService.desert(military, espionage);
        if (military != null) {
            militaryRepository.save(military);
        }
        if (espionage != null) {
            espionageRepository.save(espionage);
        }
        if (deserters.any()) {
            newsService.record(game.getId(), NewsType.ATTACK, NewsVisibility.ACTOR_ONLY, player.getId(), null,
                    desertionHeadline(deserters), game.getGameTime());
        }
    }

    /** "Unpaid troops deserted: 3 infantry and 1 tank walked off. 2 spies and 1 secret police officer quit." */
    static String desertionHeadline(UpkeepService.Deserters d) {
        List<String> troops = new java.util.ArrayList<>();
        count(troops, d.getInfantry(), "infantry", "infantry");
        count(troops, d.getTanks(), "tank", "tanks");
        count(troops, d.getStealthBombers(), "bomber", "bombers");
        count(troops, d.getSpecialOps(), "special ops unit", "special ops");
        List<String> agents = new java.util.ArrayList<>();
        count(agents, d.getSpies(), "spy", "spies");
        count(agents, d.getCounterIntel(), "secret police officer", "secret police officers");
        StringBuilder text = new StringBuilder("Unpaid upkeep:");
        if (!troops.isEmpty()) {
            text.append(" %s deserted.".formatted(andList(troops)));
        }
        if (!agents.isEmpty()) {
            text.append(" %s quit.".formatted(andList(agents)));
        }
        return text.toString();
    }

    private static void count(List<String> parts, int n, String one, String many) {
        if (n > 0) {
            parts.add(n + " " + (n == 1 ? one : many));
        }
    }

    private static String andList(List<String> parts) {
        return parts.size() == 1 ? parts.get(0)
                : String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }

    /** Ends the player's game; {@code headline} has one %s for the nation. */
    private void overthrow(GameEntity game, PlayerEntity player, String headline) {
        player.setEliminated(true);
        lastStandService.onDefeat(game, player);
        playerRepository.save(player);
        newsService.record(game.getId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, player.getId(), null,
                headline.formatted(player.getNation()), game.getGameTime());
        defeatCreditService.credit(game, player, null);   // to whoever dealt the last blow, if recent
        log.info("Player {} ({}) overthrown at popularity {}",
                player.getId(), player.getNation(), player.getPopularity());
    }

    private void resolveDueActions() {
        List<PendingActionEntity> due = pendingActionRepository
                .findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(PendingActionStatus.PENDING, Instant.now());
        for (PendingActionEntity pending : due) {
            GameStatus status = gameStatus(pending.getActorPlayerId());
            if (status == GameStatus.ENDED) {
                pending.setStatus(PendingActionStatus.CANCELLED);
                pendingActionRepository.save(pending);
                continue;
            }
            if (status != GameStatus.RUNNING) {
                continue;   // paused: the clock stands still for this game
            }
            try {
                complete(pending);
                pending.setStatus(PendingActionStatus.COMPLETED);
            } catch (RuntimeException ex) {
                pending.setStatus(PendingActionStatus.CANCELLED);
                log.warn("Pending action {} ({}) failed to resolve: {}",
                        pending.getId(), pending.getActionType(), ex.getMessage());
            }
            pendingActionRepository.save(pending);
        }
    }

    /**
     * The actor's game status: ended (someone reached Mars) voids their queued actions, and a paused
     * game keeps them waiting. Unknown players count as running so their actions still resolve.
     */
    private GameStatus gameStatus(java.util.UUID playerId) {
        return playerRepository.findById(playerId)
                .flatMap(player -> gameRepository.findById(player.getGameId()))
                .map(GameEntity::getStatus)
                .orElse(GameStatus.RUNNING);
    }

    private void complete(PendingActionEntity pending) {
        ActionType type = pending.getActionType();
        ActionHandler handler = handlerRegistry.get(type);
        ActionContext ctx = ActionContext.builder()
                .actorPlayerId(pending.getActorPlayerId())
                .targetPlayerId(pending.getTargetPlayerId())
                .quantity(pending.getQuantity())
                .definition(definitionCatalog.getDefinition(type))
                .researchType(pending.getResearchType())
                .falseFlag(pending.isFalseFlag())
                .build();
        handler.onComplete(ctx);
    }
}
