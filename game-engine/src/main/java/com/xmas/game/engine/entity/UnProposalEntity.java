package com.xmas.game.engine.entity;

import com.xmas.game.engine.domain.UnProposalStatus;
import com.xmas.game.engine.domain.UnResolutionType;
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
 * A resolution put to the UN vote. Once passed it stays in force until effectiveUntilTick
 * (equal to closedTick for one-off effects such as a condemnation).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "un_proposal")
public class UnProposalEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Column(name = "proposer_player_id", nullable = false)
    private UUID proposerPlayerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private UnResolutionType type;

    @Column(name = "target_player_id")
    private UUID targetPlayerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private UnProposalStatus status;

    @Column(name = "opened_tick", nullable = false)
    private long openedTick;

    @Column(name = "closes_tick", nullable = false)
    private long closesTick;

    @Column(name = "closed_tick")
    private Long closedTick;

    @Column(name = "effective_until_tick")
    private Long effectiveUntilTick;

    /** For a repeal: the resolution it would lift. */
    @Column(name = "repeals_proposal_id")
    private UUID repealsProposalId;

    @Column(name = "vetoed_by_player_id")
    private UUID vetoedByPlayerId;

    /** Whether the resolution passed and is still in force at this tick. */
    public boolean inForce(long tick) {
        return status == UnProposalStatus.PASSED && effectiveUntilTick != null && effectiveUntilTick > tick;
    }
}
