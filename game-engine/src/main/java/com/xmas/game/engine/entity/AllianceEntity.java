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

/** An alliance of nations in one game, named by its founder. It dissolves when its last member leaves. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "alliance")
public class AllianceEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Column(name = "name", nullable = false)
    private String name;

    /** Its leader, who approves or rejects requests to join; always one of its members. */
    @Column(name = "leader_player_id", nullable = false)
    private UUID leaderPlayerId;

    @Column(name = "founded_tick", nullable = false)
    private long foundedTick;

    @Column(name = "founded_at", nullable = false)
    private Instant foundedAt;
}
