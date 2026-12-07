package com.xmas.game.engine.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A nation's vote for the next song in a jukebox round; it may change its mind until the vote closes. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "jukebox_vote")
public class JukeboxVoteEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "round_id", nullable = false, updatable = false)
    private UUID roundId;

    @Column(name = "player_id", nullable = false, updatable = false)
    private UUID playerId;

    @Column(name = "song_id", nullable = false)
    private String songId;

    /** How many votes this counts as: 1, or 3 for Steffan with his German perk (see SteffansGermanPerk). */
    @Column(name = "weight", nullable = false)
    @Builder.Default
    private int weight = 1;
}
