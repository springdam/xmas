package com.xmas.game.engine.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.api.model.JukeboxVoteRequest;
import com.xmas.game.engine.entity.JukeboxRoundEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.jukebox.JukeboxService;
import com.xmas.game.engine.observer.ObserverService;
import com.xmas.game.engine.service.GameService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JukeboxControllerTest {

    private final UUID gameId = UUID.randomUUID();
    private final UUID playerId = UUID.randomUUID();
    private final JukeboxService jukebox = mock(JukeboxService.class);
    private final GameService games = mock(GameService.class);
    private final PlayerEntity player = PlayerEntity.builder().id(playerId).gameId(gameId).build();
    private JukeboxController controller;

    @BeforeEach
    void setUp() {
        SessionIdentity identity = mock(SessionIdentity.class);
        when(identity.requirePlayer("token", gameId)).thenReturn(playerId);
        when(games.getPlayer(playerId)).thenReturn(player);
        JukeboxRoundEntity round = JukeboxRoundEntity.builder().id(UUID.randomUUID()).gameId(gameId).number(1)
                .songId("song").candidates("a,b,c,d").createdAt(Instant.now()).build();
        when(jukebox.vote(any(), any(), anyString(), anyInt())).thenReturn(
                new JukeboxService.State(true, round, null, List.of(), null, "a", null, Instant.now()));
        controller = new JukeboxController(jukebox, mock(ObserverService.class), identity, games);
    }

    @Test
    void anOrdinaryVoteCountsOne() {
        controller.voteJukebox(gameId, "token", new JukeboxVoteRequest().songId("a"));
        verify(jukebox).vote(eq(gameId), eq(playerId), eq("a"), eq(1));
    }

    @Test
    void steffansVoteCountsThreeOnceHisGermanPerkIsOn() {
        player.setGermanPerk(true);
        controller.voteJukebox(gameId, "token", new JukeboxVoteRequest().songId("a"));
        verify(jukebox).vote(eq(gameId), eq(playerId), eq("a"), eq(3));
    }
}
