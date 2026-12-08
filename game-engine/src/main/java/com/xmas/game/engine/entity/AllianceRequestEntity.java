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

/** A nation'\''s request to join an alliance, waiting for the leader'\''s answer; one per nation at a time. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "alliance_request")
public class AllianceRequestEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Column(name = "alliance_id", nullable = false)
    private UUID allianceId;

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "requested_tick", nullable = false)
    private long requestedTick;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;
}
