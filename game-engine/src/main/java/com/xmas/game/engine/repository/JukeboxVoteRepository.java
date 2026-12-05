package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.JukeboxVoteEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JukeboxVoteRepository extends JpaRepository<JukeboxVoteEntity, UUID> {

    List<JukeboxVoteEntity> findByRoundId(UUID roundId);

    Optional<JukeboxVoteEntity> findByRoundIdAndPlayerId(UUID roundId, UUID playerId);
}
