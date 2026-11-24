package com.xmas.game.engine.rest;

import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.api.UnApi;
import com.xmas.game.engine.api.model.UnOverview;
import com.xmas.game.engine.api.model.UnProposal;
import com.xmas.game.engine.api.model.UnProposalRequest;
import com.xmas.game.engine.api.model.UnResolutionTypeInfo;
import com.xmas.game.engine.api.model.UnVoteRequest;
import com.xmas.game.engine.domain.UnResolutionType;
import com.xmas.game.engine.domain.UnVoteChoice;
import com.xmas.game.engine.mapper.UnMapper;
import com.xmas.game.engine.service.GameService;
import com.xmas.game.engine.un.UnService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class UnController implements UnApi {

    private final UnService unService;
    private final GameService gameService;
    private final SessionIdentity sessionIdentity;

    @Override
    public ResponseEntity<List<UnResolutionTypeInfo>> listUnResolutionTypes() {
        return ResponseEntity.ok(unService.resolutionTypes().stream().map(UnMapper::toTypeInfo).toList());
    }

    @Override
    public ResponseEntity<UnOverview> getUn(UUID gameId, String xSessionToken) {
        UUID viewerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        return ResponseEntity.ok(UnMapper.toOverview(unService.overview(gameId, viewerId)));
    }

    @Override
    public ResponseEntity<UnProposal> proposeUnResolution(UUID gameId, String xSessionToken,
                                                          UnProposalRequest request) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        UnService.ProposalView view = unService.propose(gameId, playerId,
                UnResolutionType.valueOf(request.getType().name()), request.getTargetPlayerId(),
                request.getRepealProposalId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(UnMapper.toProposal(view, gameService.getGame(gameId).getCurrentTick()));
    }

    @Override
    public ResponseEntity<UnProposal> voteOnUnProposal(UUID proposalId, String xSessionToken,
                                                       UnVoteRequest request) {
        UUID gameId = unService.gameIdOf(proposalId);
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        UnService.ProposalView view = unService.vote(proposalId, playerId,
                UnVoteChoice.valueOf(request.getVote().name()));
        return ResponseEntity.ok(UnMapper.toProposal(view,
                gameService.getGame(gameId).getCurrentTick()));
    }
}
