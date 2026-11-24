package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.UnVoteEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UnVoteRepository extends JpaRepository<UnVoteEntity, UUID> {

    List<UnVoteEntity> findByProposalId(UUID proposalId);

    List<UnVoteEntity> findByProposalIdIn(Collection<UUID> proposalIds);

    Optional<UnVoteEntity> findByProposalIdAndPlayerId(UUID proposalId, UUID playerId);
}
