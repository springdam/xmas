package com.xmas.game.engine.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.account.AccountDirectory;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.announcer.AnnouncerService;
import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.observer.ObserverService;
import com.xmas.game.engine.observer.ObserverViewService;
import com.xmas.game.engine.service.GameService;
import com.xmas.game.engine.worldevent.WorldEventService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ObserverControllerTest {

    private final UUID gameId = UUID.randomUUID();
    private final UUID accountId = UUID.randomUUID();
    private final PlayerEntity player = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).accountId(accountId).build();
    private final AnnouncerService announcer = mock(AnnouncerService.class);
    private ObserverController controller;

    @BeforeEach
    void setUp() {
        SessionIdentity identity = mock(SessionIdentity.class);
        when(identity.requireAccountId("token")).thenReturn(UUID.randomUUID());
        GameService games = mock(GameService.class);
        when(games.getPlayers(gameId)).thenReturn(List.of(player));
        AccountDirectory directory = mock(AccountDirectory.class);
        when(directory.usernames(any())).thenReturn(Map.of(accountId, "xell"));
        controller = new ObserverController(identity, mock(ObserverService.class), mock(ObserverViewService.class),
                directory, mock(WorldEventService.class), new GameClockProperties(), games, announcer);
    }

    @Test
    void withoutAKeyThereIsNothingToPlayAndElevenLabsIsNeverAsked() {
        when(announcer.enabled()).thenReturn(false);

        var response = controller.getJoinAnnouncement(gameId, player.getId(), "token");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(announcer, never()).joinAnnouncement(any());
    }

    @Test
    void aFailedVoiceIsNothingToPlayToo() {
        when(announcer.enabled()).thenReturn(true);
        when(announcer.joinAnnouncement("xell")).thenReturn(Optional.empty());

        assertThat(controller.getJoinAnnouncement(gameId, player.getId(), "token").getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void theClipComesWithItsWords() {
        when(announcer.enabled()).thenReturn(true);
        when(announcer.joinAnnouncement("xell")).thenReturn(Optional.of(
                new AnnouncerService.Announcement("Make some noise for xell!!!", new byte[] {1, 2, 3})));

        var response = controller.getJoinAnnouncement(gameId, player.getId(), "token");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getFirst("X-Announcement-Text")).isEqualTo("Make+some+noise+for+xell%21%21%21");
    }

    @Test
    void anUnknownPlayerIsNotFound() {
        assertThatThrownBy(() -> controller.getJoinAnnouncement(gameId, UUID.randomUUID(), "token"))
                .isInstanceOf(NotFoundException.class);
    }
}
