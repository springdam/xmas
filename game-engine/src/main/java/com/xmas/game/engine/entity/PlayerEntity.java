package com.xmas.game.engine.entity;

import com.xmas.game.common.domain.Nation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "player")
public class PlayerEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "nation")
    private Nation nation;

    @Column(name = "cash", nullable = false)
    private long cash;

    @Column(name = "popularity", nullable = false)
    private int popularity;

    @Column(name = "admin", nullable = false)
    private boolean admin;

    @Column(name = "eliminated", nullable = false)
    private boolean eliminated;

    @Column(name = "popularity_boost_count", nullable = false)
    private int popularityBoostCount;

    @Column(name = "frozen_until_tick", nullable = false)
    private long frozenUntilTick;

    /** Tick of the player's last parade, or null if they never held one (parades have a cooldown). */
    @Column(name = "last_parade_tick")
    private Long lastParadeTick;

    /** Tick of the player's last public feast, or null if they never held one (feasts have a cooldown). */
    @Column(name = "last_feast_tick")
    private Long lastFeastTick;

    /** Parades held since the last election; at the limit the next one needs an election first. */
    @Column(name = "parades_since_election", nullable = false)
    private int paradesSinceElection;

    /** Recent battles lost; each makes the next defeat hurt popularity less. Recovers over time. */
    @Column(name = "war_strain", nullable = false)
    private int warStrain;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    /**
     * Set when a nation with a nuclear submarine falls: until this tick the sub may still launch its warheads
     * (lastStandWarheadsUsed of them so far). Null for every nation that never fell with a sub at sea.
     */
    @Column(name = "last_stand_until_tick")
    private Long lastStandUntilTick;

    @Column(name = "last_stand_warheads_used", nullable = false)
    private int lastStandWarheadsUsed;

    /** Every click or tap on the game screen, whether it did anything or not (party statistics). */
    @Column(name = "clicks", nullable = false)
    private long clicks;

    /** Every action the player actually took: builds, strikes, spy ops, votes and the like (party statistics). */
    @Column(name = "actions_taken", nullable = false)
    private long actionsTaken;
}
