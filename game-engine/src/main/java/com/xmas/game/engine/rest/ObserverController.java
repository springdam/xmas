package com.xmas.game.engine.rest;

import com.xmas.game.common.account.AccountDirectory;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.announcer.AnnouncerService;
import com.xmas.game.engine.api.ObserverApi;
import com.xmas.game.engine.api.model.ObserverView;
import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.mapper.ObserverMapper;
import com.xmas.game.engine.observer.ObserverService;
import com.xmas.game.engine.observer.ObserverViewService;
import com.xmas.game.engine.service.GameService;
import com.xmas.game.engine.worldevent.WorldEventService;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ObserverController implements ObserverApi {

    private final SessionIdentity sessionIdentity;
    private final ObserverService observerService;
    private final ObserverViewService viewService;
    private final AccountDirectory accountDirectory;
    private final WorldEventService worldEventService;
    private final GameClockProperties clockProperties;
    private final GameService gameService;
    private final AnnouncerService announcerService;

    @Override
    public ResponseEntity<Void> watchGame(UUID gameId, String xSessionToken) {
        observerService.watch(gameId, sessionIdentity.requireAccountId(xSessionToken));
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> stopWatchingGame(UUID gameId, String xSessionToken) {
        observerService.stopWatching(gameId, sessionIdentity.requireAccountId(xSessionToken));
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<ObserverView> getObserverView(UUID gameId, String xSessionToken) {
        observerService.requireObserver(gameId, sessionIdentity.requireAccountId(xSessionToken));
        ObserverViewService.Snapshot snapshot = viewService.snapshot(gameId);
        List<UUID> accountIds = snapshot.nations().stream().map(n -> n.player().getAccountId()).toList();
        Map<UUID, String> usernames = accountDirectory.usernames(accountIds);
        Map<UUID, Instant> avatars = accountDirectory.avatarVersions(accountIds);
        Map<UUID, String> avatarUrls = new HashMap<>();
        avatars.forEach((account, version) ->
                avatarUrls.put(account, "/account/%s/avatar?v=%d".formatted(account, version.toEpochMilli())));
        return ResponseEntity.ok(ObserverMapper.toView(snapshot, usernames, avatarUrls,
                clockProperties.getNormalTickMillis(), worldEventService::label));
    }

    @Override
    public ResponseEntity<Resource> getJoinAnnouncement(UUID gameId, UUID playerId, String xSessionToken,
                                                        String xElevenLabsKey) {
        observerService.requireObserver(gameId, sessionIdentity.requireAccountId(xSessionToken));
        PlayerEntity player = gameService.getPlayers(gameId).stream()
                .filter(p -> p.getId().equals(playerId) && !p.isAdmin())
                .findFirst()
                .orElseThrow(() -> new NotFoundException("No such player in this game"));
        if (!announcerService.enabled(xElevenLabsKey)) {
            return ResponseEntity.noContent().build();   // no key: the screen skips the announcement
        }
        return Optional.ofNullable(accountDirectory.usernames(List.of(player.getAccountId())).get(player.getAccountId()))
                .flatMap(name -> announcerService.joinAnnouncement(name, xElevenLabsKey))
                .map(a -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType("audio/mpeg"))
                        .cacheControl(CacheControl.noStore())   // a different welcome each time
                        .header("X-Announcement-Text", URLEncoder.encode(a.text(), StandardCharsets.UTF_8))
                        .body((Resource) new ByteArrayResource(a.mp3())))
                .orElseGet(() -> ResponseEntity.noContent().build());   // the voice failed: skipped too
    }
}
