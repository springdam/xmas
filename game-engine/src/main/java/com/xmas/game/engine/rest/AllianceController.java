package com.xmas.game.engine.rest;

import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.alliance.AllianceService;
import com.xmas.game.engine.api.AlliancesApi;
import com.xmas.game.engine.api.model.AllianceOverview;
import com.xmas.game.engine.mapper.AllianceMapper;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AllianceController implements AlliancesApi {

    private final AllianceService allianceService;
    private final SessionIdentity sessionIdentity;

    @Override
    public ResponseEntity<AllianceOverview> getAlliances(UUID gameId, String xSessionToken) {
        UUID viewerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        return overview(gameId, viewerId);
    }

    @Override
    public ResponseEntity<AllianceOverview> approveAllianceRequest(UUID gameId, UUID allianceId, UUID playerId,
                                                                   String xSessionToken) {
        UUID leaderId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        allianceService.approve(gameId, leaderId, allianceId, playerId);
        return overview(gameId, leaderId);
    }

    @Override
    public ResponseEntity<AllianceOverview> rejectAllianceRequest(UUID gameId, UUID allianceId, UUID playerId,
                                                                  String xSessionToken) {
        UUID leaderId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        allianceService.reject(gameId, leaderId, allianceId, playerId);
        return overview(gameId, leaderId);
    }

    @Override
    public ResponseEntity<AllianceOverview> cancelAllianceRequest(UUID gameId, String xSessionToken) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        allianceService.cancelRequest(gameId, playerId);
        return overview(gameId, playerId);
    }

    @Override
    public ResponseEntity<AllianceOverview> leaveAlliance(UUID gameId, String xSessionToken) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        allianceService.leave(gameId, playerId);
        return overview(gameId, playerId);
    }

    private ResponseEntity<AllianceOverview> overview(UUID gameId, UUID viewerId) {
        return ResponseEntity.ok(AllianceMapper.toOverview(allianceService.overview(gameId, viewerId)));
    }
}
