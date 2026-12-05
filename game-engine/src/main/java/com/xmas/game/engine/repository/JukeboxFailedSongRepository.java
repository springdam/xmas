package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.JukeboxFailedSongEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JukeboxFailedSongRepository extends JpaRepository<JukeboxFailedSongEntity, UUID> {

    List<JukeboxFailedSongEntity> findByGameId(UUID gameId);

    boolean existsByGameIdAndSongId(UUID gameId, String songId);
}
