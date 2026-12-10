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

    /** Tick the player last praised another leader, or null if they never did (praise has a cooldown). */
    @Column(name = "last_praise_tick")
    private Long lastPraiseTick;

    /** Tick the player last sent money, or null if they never did (gifts have a cooldown). */
    @Column(name = "last_send_money_tick")
    private Long lastSendMoneyTick;

    /** The nation's declared readiness, 5 (peacetime) to 1 (war is imminent). Posture only: it changes nothing. */
    @Builder.Default
    @Column(name = "defcon", nullable = false)
    private int defcon = 5;

    /**
     * The rival that last dealt this nation a damaging blow (won a battle, landed a warhead, pulled off a damaging spy
     * operation), and the tick it did. If the people topple the leader soon after, that rival gets the credit.
     */
    @Column(name = "last_attacker_id")
    private UUID lastAttackerId;

    @Column(name = "last_attacked_tick")
    private Long lastAttackedTick;

    /** Nations this one brought down: each is worth game.score.defeat-bonus on the leaderboard. */
    @Column(name = "defeats", nullable = false)
    private int defeats;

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

    /** The name the nation goes by (Change Nation name), or null for its real name. */
    @Column(name = "nickname")
    private String nickname;

    /** After a change of name, popularity losses hurt more until then (see {@link #popularityLoss}). */
    @Column(name = "nickname_strain_until")
    private Instant nicknameStrainUntil;

    /** Steffan's German perk is on (see SteffansGermanPerk). */
    @Column(name = "german_perk", nullable = false)
    private boolean germanPerk;

    /** Losses hurt this much more while the nation is still getting used to a new name. */
    public static final double NICKNAME_STRAIN_FACTOR = 1.15;

    /** Notes a rival's damaging blow at {@code tick}: the nation that falls soon after credits that rival. */
    public void markAttackedBy(UUID attackerId, long tick) {
        lastAttackerId = attackerId;
        lastAttackedTick = tick;
    }

    /** A popularity loss of {@code amount}, made bigger while the nation is under nickname strain. */
    public int popularityLoss(int amount) {
        if (amount <= 0 || nicknameStrainUntil == null || !Instant.now().isBefore(nicknameStrainUntil)) {
            return amount;
        }
        return (int) Math.ceil(amount * NICKNAME_STRAIN_FACTOR);
    }

    /** Every click or tap on the game screen, whether it did anything or not (party statistics). */
    @Column(name = "clicks", nullable = false)
    private long clicks;

    /** Every action the player actually took: builds, strikes, spy ops, votes and the like (party statistics). */
    @Column(name = "actions_taken", nullable = false)
    private long actionsTaken;
}
