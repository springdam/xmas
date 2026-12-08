package com.xmas.game.engine.observer;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.engine.alliance.AllianceService;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.domain.RelationStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerRelationEntity;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.score.ScoreService;
import com.xmas.game.engine.service.GameService;
import com.xmas.game.engine.un.UnService;
import com.xmas.game.engine.worldevent.WorldEventService;
import com.xmas.game.newsfeed.entity.NewsEventEntity;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The public picture of a game, for the observer screen. Everything here is something every player can already see:
 * popularity, palaces, wars, announced marches and anti-satellite launches, public news, the UN, world events and
 * alliances (their members, never the requests to join).
 * Never cash, armies, research, secret operations, or warheads in flight (nuke launches are not announced; strikes
 * show in the news when they land).
 */
@Service
@RequiredArgsConstructor
public class ObserverViewService {

    /** Moves the world is told about when they set off (see JpaCombatResolver.announceAttack, JpaSatelliteGateway). */
    static final Set<ActionType> ANNOUNCED_MOVES = Set.of(ActionType.ATTACK, ActionType.LAUNCH_ASAT);
    static final int NEWS_SHOWN = 40;

    private final GameService gameService;
    private final PalaceService palaceService;
    private final ScoreService scoreService;
    private final PendingActionRepository pendingActionRepository;
    private final NewsService newsService;
    private final UnService unService;
    private final WorldEventService worldEventService;
    private final AllianceService allianceService;

    public record Nation(PlayerEntity player, long palaceValue, long score, int rank) {
    }

    public record War(UUID playerA, UUID playerB) {
    }

    public record Move(UUID id, ActionType actionType, UUID actorPlayerId, UUID targetPlayerId, long landsInMillis) {
    }

    public record Snapshot(GameEntity game, List<Nation> nations, List<War> wars, List<Move> inFlight,
                           List<NewsEventEntity> news, UnService.Overview un, WorldEventService.Overview worldEvents,
                           AllianceService.Overview alliances) {
    }

    @Transactional(readOnly = true)
    public Snapshot snapshot(UUID gameId) {
        GameEntity game = gameService.getGame(gameId);
        List<PlayerEntity> nations = gameService.getPlayers(gameId).stream()
                .filter(p -> !p.isAdmin())
                .toList();
        return new Snapshot(game, scoreboard(nations), wars(nations), inFlight(game), newsService.publicFeed(gameId, NEWS_SHOWN),
                unService.overview(gameId, null), worldEventService.overview(gameId),
                allianceService.overview(gameId, null));
    }

    /**
     * Standing nations first, by score (what the players' own leaderboard ranks by), then popularity; the fallen
     * after them, by score. Cash is secret, so it never decides anything here.
     */
    static List<Nation> rank(List<PlayerEntity> players, Map<UUID, Long> scores, Map<UUID, Long> palaceValues) {
        Comparator<PlayerEntity> order = Comparator
                .comparing(PlayerEntity::isEliminated)
                .thenComparing((PlayerEntity p) -> scores.getOrDefault(p.getId(), 0L), Comparator.reverseOrder())
                .thenComparing(PlayerEntity::getPopularity, Comparator.reverseOrder())
                .thenComparing(p -> p.getNation() == null ? "" : p.getNation().name());
        List<PlayerEntity> sorted = players.stream().sorted(order).toList();
        List<Nation> ranked = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            PlayerEntity p = sorted.get(i);
            ranked.add(new Nation(p, palaceValues.getOrDefault(p.getId(), 0L), scores.getOrDefault(p.getId(), 0L),
                    i + 1));
        }
        return ranked;
    }

    private List<Nation> scoreboard(List<PlayerEntity> players) {
        Map<UUID, Long> scores = new LinkedHashMap<>();
        Map<UUID, Long> values = new LinkedHashMap<>();
        players.forEach(p -> {
            scores.put(p.getId(), scoreService.score(p.getId()));
            values.put(p.getId(), palaceService.value(p.getId()));
        });
        return rank(players, scores, values);
    }

    /** Every pair of nations at war, once each. */
    private List<War> wars(List<PlayerEntity> players) {
        Map<UUID, PlayerRelationEntity> atWar = new LinkedHashMap<>();
        for (PlayerEntity player : players) {
            gameService.getRelations(player.getId()).stream()
                    .filter(r -> r.getStatus() == RelationStatus.WAR)
                    .forEach(r -> atWar.putIfAbsent(r.getId(), r));
        }
        return atWar.values().stream().map(r -> new War(r.getPlayerLow(), r.getPlayerHigh())).toList();
    }

    /** Announced moves under way, soonest first; while paused their countdowns stand still. */
    private List<Move> inFlight(GameEntity game) {
        Instant now = game.getPausedAt() != null ? game.getPausedAt() : Instant.now();
        return pendingActionRepository.findByGameIdAndStatus(game.getId(), PendingActionStatus.PENDING).stream()
                .filter(p -> ANNOUNCED_MOVES.contains(p.getActionType()) && p.getTargetPlayerId() != null)
                .sorted(Comparator.comparing(p -> p.getCompletesAt()))
                .map(p -> new Move(p.getId(), p.getActionType(), p.getActorPlayerId(), p.getTargetPlayerId(),
                        Math.max(0, p.getCompletesAt().toEpochMilli() - now.toEpochMilli())))
                .toList();
    }
}
