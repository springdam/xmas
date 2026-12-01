package com.xmas.game.engine.state;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.queue.PendingActionQueue;
import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PendingActionEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class JpaPendingActionQueue implements PendingActionQueue {

    private final PendingActionRepository repository;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final GameClockProperties clock;

    @Override
    @Transactional
    public void enqueue(ActionType type, UUID actorPlayerId, UUID targetPlayerId, int quantity,
                        ActionType researchType, boolean falseFlag, Instant completesAt) {
        repository.save(PendingActionEntity.builder()
                .id(UUID.randomUUID())
                .actorPlayerId(actorPlayerId)
                .targetPlayerId(targetPlayerId)
                .actionType(type)
                .quantity(quantity)
                .researchType(researchType)
                .falseFlag(falseFlag)
                .startedAt(Instant.now())
                .completesAt(completesAt)
                .status(PendingActionStatus.PENDING)
                .build());
    }

    @Override
    @Transactional(readOnly = true)
    public long scaledDuration(UUID actorPlayerId, long normalMillis) {
        long tick = playerRepository.findById(actorPlayerId)
                .flatMap(p -> gameRepository.findById(p.getGameId()))
                .map(GameEntity::getTickDurationMillis)
                .filter(t -> t > 0)
                .orElse(clock.getNormalTickMillis());
        return Math.round((double) normalMillis * tick / clock.getNormalTickMillis());
    }

    @Override
    @Transactional
    public void recordCompleted(ActionType type, UUID actorPlayerId, UUID targetPlayerId, int quantity,
                                ActionType researchType, boolean falseFlag, Instant at) {
        repository.save(PendingActionEntity.builder()
                .id(UUID.randomUUID())
                .actorPlayerId(actorPlayerId)
                .targetPlayerId(targetPlayerId)
                .actionType(type)
                .quantity(quantity)
                .researchType(researchType)
                .falseFlag(falseFlag)
                .startedAt(at)
                .completesAt(at)
                .status(PendingActionStatus.COMPLETED)
                .build());
    }
}
