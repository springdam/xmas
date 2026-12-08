package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.AllianceEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AllianceRepository extends JpaRepository<AllianceEntity, UUID> {

    List<AllianceEntity> findByGameIdOrderByFoundedAt(UUID gameId);
}
