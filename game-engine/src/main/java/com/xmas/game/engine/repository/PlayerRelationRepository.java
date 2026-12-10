package com.xmas.game.engine.repository;

import com.xmas.game.engine.entity.PlayerRelationEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PlayerRelationRepository extends JpaRepository<PlayerRelationEntity, UUID> {

    Optional<PlayerRelationEntity> findByPlayerLowAndPlayerHigh(UUID playerLow, UUID playerHigh);

    /** Marks the war between the two as fought, if they are at war (a battle or strike without a war changes nothing). */
    default void recordBattle(UUID a, UUID b) {
        boolean aLow = a.compareTo(b) <= 0;
        findByPlayerLowAndPlayerHigh(aLow ? a : b, aLow ? b : a)
                .filter(r -> r.getStatus() == com.xmas.game.engine.domain.RelationStatus.WAR && !r.isBattleFought())
                .ifPresent(r -> {
                    r.setBattleFought(true);
                    save(r);
                });
    }

    List<PlayerRelationEntity> findByPlayerLowOrPlayerHigh(UUID playerLow, UUID playerHigh);

    /** At war with at least one nation that is still standing (a fallen enemy no longer counts). */
    @Query("""
            select count(r) > 0 from PlayerRelationEntity r, PlayerEntity other
            where r.status = com.xmas.game.engine.domain.RelationStatus.WAR
              and ((r.playerLow = :playerId and other.id = r.playerHigh)
                or (r.playerHigh = :playerId and other.id = r.playerLow))
              and other.eliminated = false
            """)
    boolean isAtWar(@Param("playerId") UUID playerId);
}
