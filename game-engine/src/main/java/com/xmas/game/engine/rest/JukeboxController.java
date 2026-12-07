package com.xmas.game.engine.rest;

import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.api.JukeboxApi;
import com.xmas.game.engine.api.model.JukeboxReportRequest;
import com.xmas.game.engine.api.model.JukeboxState;
import com.xmas.game.engine.api.model.JukeboxVoteRequest;
import com.xmas.game.engine.jukebox.JukeboxService;
import com.xmas.game.engine.mapper.JukeboxMapper;
import com.xmas.game.engine.nickname.SteffansGermanPerk;
import com.xmas.game.engine.observer.ObserverService;
import com.xmas.game.engine.service.GameService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class JukeboxController implements JukeboxApi {

    private final JukeboxService jukeboxService;
    private final ObserverService observerService;
    private final SessionIdentity sessionIdentity;
    private final GameService gameService;

    /** Players see their own vote; an observer of the game sees the same jukebox without one. */
    @Override
    public ResponseEntity<JukeboxState> getJukebox(UUID gameId, String xSessionToken) {
        UUID accountId = sessionIdentity.requireAccountId(xSessionToken);
        UUID viewerId = observerService.isWatching(gameId, accountId)
                ? null : sessionIdentity.requirePlayer(xSessionToken, gameId);
        return ResponseEntity.ok(JukeboxMapper.toState(jukeboxService.state(gameId, viewerId)));
    }

    @Override
    public ResponseEntity<JukeboxState> voteJukebox(UUID gameId, String xSessionToken, JukeboxVoteRequest request) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        // Steffan's German perk makes his vote count 3 (see SteffansGermanPerk).
        int weight = gameService.getPlayer(playerId).isGermanPerk() ? SteffansGermanPerk.JUKEBOX_VOTE_WEIGHT : 1;
        return ResponseEntity.ok(JukeboxMapper.toState(
                jukeboxService.vote(gameId, playerId, request.getSongId(), weight)));
    }

    /** Only the observer screen plays the music, so only an observer of the game reports on it. */
    @Override
    public ResponseEntity<JukeboxState> reportJukebox(UUID gameId, String xSessionToken,
                                                      JukeboxReportRequest request) {
        observerService.requireObserver(gameId, sessionIdentity.requireAccountId(xSessionToken));
        JukeboxService.Report report = JukeboxService.Report.valueOf(request.getEvent().name());
        return ResponseEntity.ok(JukeboxMapper.toState(jukeboxService.report(gameId, request.getSongId(), report,
                request.getDurationSeconds())));
    }
}
