package com.xmas.game.engine.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * One round of the UN jukebox: a song playing on the observer screen, and the vote on which of four candidates
 * plays next. The vote closes shortly before the song ends; the round ends when the song does.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "jukebox_round")
public class JukeboxRoundEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false, updatable = false)
    private UUID gameId;

    /** 1 for the first song of the game, then counting up. */
    @Column(name = "number", nullable = false, updatable = false)
    private int number;

    /** The song playing in this round. */
    @Column(name = "song_id", nullable = false, updatable = false)
    private String songId;

    /** The songs up for the vote, comma-separated. */
    @Column(name = "candidates", nullable = false)
    private String candidates;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** When the screen reported the song actually playing (after any advert), or null until then. */
    @Column(name = "started_at")
    private Instant startedAt;

    /** The song's length as the screen's player reported it. */
    @Column(name = "duration_seconds")
    private Integer durationSeconds;

    /** When the vote closed and the next song was chosen, or null while it is open. */
    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "next_song_id")
    private String nextSongId;

    /** When the song finished (or was skipped) and the next round began. */
    @Column(name = "ended_at")
    private Instant endedAt;

    public List<String> candidateIds() {
        return candidates == null || candidates.isBlank() ? List.of() : Arrays.asList(candidates.split(","));
    }
}
