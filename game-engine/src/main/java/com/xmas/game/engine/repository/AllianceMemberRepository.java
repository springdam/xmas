package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.AllianceMemberEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AllianceMemberRepository extends JpaRepository<AllianceMemberEntity, UUID> {

    List<AllianceMemberEntity> findByGameId(UUID gameId);

    List<AllianceMemberEntity> findByAllianceId(UUID allianceId);

    Optional<AllianceMemberEntity> findByPlayerId(UUID playerId);
}
