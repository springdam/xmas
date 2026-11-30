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

/** One satellite slot of a player watching a rival nation. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "satellite_watch")
public class SatelliteWatchEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "target_player_id", nullable = false)
    private UUID targetPlayerId;

    /** When the satellite arrived; the newest watches are dropped first when satellites are lost. */
    @Column(name = "started_at", nullable = false)
    private Instant startedAt;
}
