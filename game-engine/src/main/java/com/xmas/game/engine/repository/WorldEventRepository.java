package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.WorldEventEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorldEventRepository extends JpaRepository<WorldEventEntity, UUID> {

    List<WorldEventEntity> findByGameIdOrderByStartedTickDesc(UUID gameId);
}
