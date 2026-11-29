package com.xmas.game.engine.rest;

import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.api.WorldEventsApi;
import com.xmas.game.engine.api.model.WorldEvent;
import com.xmas.game.engine.api.model.WorldEventOverview;
import com.xmas.game.engine.api.model.WorldEventRequest;
import com.xmas.game.engine.api.model.WorldEventCatalog;
import com.xmas.game.engine.domain.WorldEventType;
import com.xmas.game.engine.entity.WorldEventEntity;
import com.xmas.game.engine.mapper.WorldEventMapper;
import com.xmas.game.engine.service.GameService;
import com.xmas.game.engine.worldevent.WorldEventService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class WorldEventController implements WorldEventsApi {

    private final WorldEventService worldEventService;
    private final GameService gameService;
    private final SessionIdentity sessionIdentity;

    @Override
    public ResponseEntity<WorldEventCatalog> listWorldEventTypes() {
        return ResponseEntity.ok(WorldEventMapper.toCatalog(worldEventService.types(),
                worldEventService.durationMinutes(), worldEventService.defaultDurationMinutes()));
    }

    @Override
    public ResponseEntity<com.xmas.game.engine.api.model.HeadlineCatalog> listWorldHeadlines() {
        return ResponseEntity.ok(WorldEventMapper.toHeadlines(worldEventService.headlines(),
                worldEventService.headlineStrength()));
    }

    @Override
    public ResponseEntity<WorldEventOverview> getWorldEvents(UUID gameId, String xSessionToken) {
        sessionIdentity.requirePlayer(xSessionToken, gameId);
        return ResponseEntity.ok(WorldEventMapper.toOverview(worldEventService.overview(gameId), worldEventService::label));
    }

    @Override
    public ResponseEntity<WorldEvent> startWorldEvent(UUID gameId, String xSessionToken, WorldEventRequest request) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        WorldEventType type = WorldEventType.valueOf(request.getType().name());
        WorldEventEntity event = type == WorldEventType.HEADLINE
                ? worldEventService.startHeadline(gameId, playerId, request.getHeadlineKey(), request.getDurationMinutes())
                : worldEventService.start(gameId, playerId, type, request.getTargetPlayerId(), request.getDurationMinutes());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(WorldEventMapper.toEvent(event, gameService.getGame(gameId).getCurrentTick(), worldEventService.label(event)));
    }

    @Override
    public ResponseEntity<WorldEvent> endWorldEvent(UUID gameId, UUID eventId, String xSessionToken) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        WorldEventEntity event = worldEventService.end(gameId, eventId, playerId);
        return ResponseEntity.ok(WorldEventMapper.toEvent(event, gameService.getGame(gameId).getCurrentTick(), worldEventService.label(event)));
    }
}
