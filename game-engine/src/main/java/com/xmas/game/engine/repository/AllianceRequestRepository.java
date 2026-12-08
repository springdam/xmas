package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.AllianceRequestEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AllianceRequestRepository extends JpaRepository<AllianceRequestEntity, UUID> {

    List<AllianceRequestEntity> findByGameId(UUID gameId);

    List<AllianceRequestEntity> findByAllianceId(UUID allianceId);

    Optional<AllianceRequestEntity> findByPlayerId(UUID playerId);
}
