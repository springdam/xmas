package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.SatelliteWatchEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SatelliteWatchRepository extends JpaRepository<SatelliteWatchEntity, UUID> {

    /** The player's watches, oldest first. */
    List<SatelliteWatchEntity> findByPlayerIdOrderByStartedAt(UUID playerId);

    boolean existsByPlayerIdAndTargetPlayerId(UUID playerId, UUID targetPlayerId);

    long countByPlayerId(UUID playerId);

    void deleteByPlayerIdAndTargetPlayerId(UUID playerId, UUID targetPlayerId);
}
