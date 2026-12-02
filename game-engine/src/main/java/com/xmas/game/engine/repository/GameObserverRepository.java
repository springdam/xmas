package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.GameObserverEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameObserverRepository extends JpaRepository<GameObserverEntity, UUID> {

    Optional<GameObserverEntity> findByGameIdAndAccountId(UUID gameId, UUID accountId);

    boolean existsByGameIdAndAccountId(UUID gameId, UUID accountId);

    List<GameObserverEntity> findByAccountId(UUID accountId);
}
