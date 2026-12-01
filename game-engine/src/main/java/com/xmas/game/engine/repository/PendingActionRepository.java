package com.xmas.game.engine.repository;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.entity.PendingActionEntity;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PendingActionRepository extends JpaRepository<PendingActionEntity, UUID> {

    List<PendingActionEntity> findByStatusAndCompletesAtLessThanEqualOrderByCompletesAt(
            PendingActionStatus status, Instant threshold);

    /** Actions of this status ordered by any player in the game. */
    @Query("""
            select p from PendingActionEntity p, PlayerEntity player
            where player.id = p.actorPlayerId and player.gameId = :gameId and p.status = :status
            """)
    List<PendingActionEntity> findByGameIdAndStatus(@Param("gameId") UUID gameId,
                                                    @Param("status") PendingActionStatus status);

    /** Every action ordered by any player in the game, newest first (the game master's activity view). */
    @Query("""
            select p from PendingActionEntity p, PlayerEntity player
            where player.id = p.actorPlayerId and player.gameId = :gameId
            order by p.startedAt desc
            """)
    List<PendingActionEntity> findByGameIdNewestFirst(@Param("gameId") UUID gameId, Pageable pageable);

    /** Actions of these types aimed at a player and still under way, soonest first (incoming attacks). */
    List<PendingActionEntity> findByTargetPlayerIdAndActionTypeInAndStatusOrderByCompletesAt(
            UUID targetPlayerId, Collection<ActionType> actionTypes, PendingActionStatus status);

    List<PendingActionEntity> findByActorPlayerIdAndActionTypeInAndStatus(
            UUID actorPlayerId, Collection<ActionType> actionTypes, PendingActionStatus status);

    Optional<PendingActionEntity> findFirstByActorPlayerIdAndActionTypeInAndStatus(
            UUID actorPlayerId, Collection<ActionType> actionTypes, PendingActionStatus status);

    boolean existsByActorPlayerIdAndActionTypeInAndTargetPlayerIdAndStatus(
            UUID actorPlayerId, Collection<ActionType> actionTypes, UUID targetPlayerId, PendingActionStatus status);

    /** Total quantity of this player's pending actions of the given types (e.g. buildings under construction). */
    @Query("""
            select coalesce(sum(p.quantity), 0) from PendingActionEntity p
            where p.actorPlayerId = :playerId and p.status = :status and p.actionType in :types
            """)
    long sumPendingQuantity(@Param("playerId") UUID playerId, @Param("status") PendingActionStatus status,
                            @Param("types") Collection<ActionType> types);

    /** Total quantity of this player's actions of one type in any of these statuses (e.g. everything ever hired). */
    @Query("""
            select coalesce(sum(p.quantity), 0) from PendingActionEntity p
            where p.actorPlayerId = :playerId and p.actionType = :type and p.status in :statuses
            """)
    long sumQuantity(@Param("playerId") UUID playerId, @Param("type") ActionType type,
                     @Param("statuses") Collection<PendingActionStatus> statuses);
}
