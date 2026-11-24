package com.xmas.game.engine.mapper;

import com.xmas.game.engine.api.model.UnOverview;
import com.xmas.game.engine.api.model.UnProposal;
import com.xmas.game.engine.api.model.UnProposalStatus;
import com.xmas.game.engine.api.model.UnResolutionType;
import com.xmas.game.engine.api.model.UnResolutionTypeInfo;
import com.xmas.game.engine.api.model.UnVote;
import com.xmas.game.engine.api.model.UnVoteChoice;
import com.xmas.game.engine.entity.UnProposalEntity;
import com.xmas.game.engine.entity.UnVoteEntity;
import com.xmas.game.engine.un.UnService;
import java.util.List;

public final class UnMapper {

    private UnMapper() {
    }

    public static UnResolutionTypeInfo toTypeInfo(UnService.TypeInfo info) {
        return new UnResolutionTypeInfo()
                .type(UnResolutionType.fromValue(info.type().name()))
                .label(info.type().getLabel())
                .description(info.description())
                .targeted(info.type().isTargeted())
                .targetsResolution(info.type().targetsResolution())
                .durationTicks(info.durationTicks());
    }

    public static UnOverview toOverview(UnService.Overview overview) {
        return new UnOverview()
                .currentTick(overview.currentTick())
                .proposals(overview.proposals().stream()
                        .map(view -> toProposal(view, overview.currentTick()))
                        .toList())
                .vetoPlayerIds(overview.vetoPlayerIds())
                .filingFee(overview.filingFee())
                .quorum(overview.quorum())
                .nextProposalTick(overview.nextProposalTick());
    }

    public static UnProposal toProposal(UnService.ProposalView view, long currentTick) {
        UnProposalEntity p = view.proposal();
        List<UnVoteEntity> votes = view.votes();
        return new UnProposal()
                .id(p.getId())
                .type(UnResolutionType.fromValue(p.getType().name()))
                .proposerPlayerId(p.getProposerPlayerId())
                .targetPlayerId(p.getTargetPlayerId())
                .status(UnProposalStatus.fromValue(p.getStatus().name()))
                .openedTick(p.getOpenedTick())
                .closesTick(p.getClosesTick())
                .closedTick(p.getClosedTick())
                .effectiveUntilTick(p.getEffectiveUntilTick())
                .inForce(p.inForce(currentTick))
                .vetoedByPlayerId(p.getVetoedByPlayerId())
                .repealsProposalId(p.getRepealsProposalId())
                .yesVotes(count(votes, com.xmas.game.engine.domain.UnVoteChoice.YES))
                .noVotes(count(votes, com.xmas.game.engine.domain.UnVoteChoice.NO))
                .abstentions(count(votes, com.xmas.game.engine.domain.UnVoteChoice.ABSTAIN))
                .votes(votes.stream()
                        .map(v -> new UnVote().playerId(v.getPlayerId())
                                .vote(UnVoteChoice.fromValue(v.getChoice().name())))
                        .toList());
    }

    private static int count(List<UnVoteEntity> votes, com.xmas.game.engine.domain.UnVoteChoice choice) {
        return (int) votes.stream().filter(v -> v.getChoice() == choice).count();
    }
}
