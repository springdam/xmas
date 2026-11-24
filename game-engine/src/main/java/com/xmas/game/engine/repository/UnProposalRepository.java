package com.xmas.game.engine.repository;

import com.xmas.game.engine.domain.UnProposalStatus;
import com.xmas.game.engine.entity.UnProposalEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UnProposalRepository extends JpaRepository<UnProposalEntity, UUID> {

    List<UnProposalEntity> findByGameIdOrderByOpenedTickDesc(UUID gameId);

    List<UnProposalEntity> findByGameIdAndStatus(UUID gameId, UnProposalStatus status);

    List<UnProposalEntity> findByProposerPlayerIdOrderByOpenedTickDesc(UUID proposerPlayerId);
}
