package com.xmas.game.engine.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A nation'\''s membership of an alliance; a nation is in at most one alliance at a time. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "alliance_member")
public class AllianceMemberEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Column(name = "alliance_id", nullable = false)
    private UUID allianceId;

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "joined_tick", nullable = false)
    private long joinedTick;

    /** When it joined: the longest-standing member takes over when the leader leaves or falls. */
    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;
}
