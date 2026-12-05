package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.JukeboxRoundEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JukeboxRoundRepository extends JpaRepository<JukeboxRoundEntity, UUID> {

    Optional<JukeboxRoundEntity> findFirstByGameIdOrderByNumberDesc(UUID gameId);

    /** The game's latest rounds, newest first. */
    List<JukeboxRoundEntity> findByGameIdOrderByNumberDesc(UUID gameId, Limit limit);
}
