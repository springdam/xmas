package com.xmas.game.engine.entity;

import com.xmas.game.engine.domain.WorldEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * An event the game master started. It lasts until effectiveUntilTick (equal to startedTick for
 * one-off events such as Santa's Gift); ending it early moves effectiveUntilTick to that tick.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "world_event")
public class WorldEventEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private WorldEventType type;

    /** The nation the event names, if any. */
    @Column(name = "target_player_id")
    private UUID targetPlayerId;

    /** For a HEADLINE event: which real 2026 headline it is (the HeadlineCatalog's key). */
    @Column(name = "headline_key")
    private String headlineKey;

    @Column(name = "started_tick", nullable = false)
    private long startedTick;

    @Column(name = "effective_until_tick", nullable = false)
    private long effectiveUntilTick;

    /** Whether the event still has an effect at this tick. */
    public boolean inForce(long tick) {
        return effectiveUntilTick > tick;
    }
}
