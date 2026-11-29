package com.xmas.game.engine.mapper;

import com.xmas.game.engine.api.model.WorldEvent;
import com.xmas.game.engine.api.model.WorldEventCatalog;
import com.xmas.game.engine.api.model.WorldEventOverview;
import com.xmas.game.engine.api.model.WorldEventType;
import com.xmas.game.engine.api.model.WorldEventTypeInfo;
import com.xmas.game.engine.entity.WorldEventEntity;
import com.xmas.game.engine.worldevent.WorldEventService;
import java.util.List;

public final class WorldEventMapper {

    private WorldEventMapper() {
    }

    public static WorldEventCatalog toCatalog(List<WorldEventService.TypeInfo> types, List<Integer> durationMinutes,
                                              int defaultDurationMinutes) {
        return new WorldEventCatalog()
                .types(types.stream().map(WorldEventMapper::toTypeInfo).toList())
                .durationMinutes(durationMinutes)
                .defaultDurationMinutes(defaultDurationMinutes);
    }

    public static WorldEventTypeInfo toTypeInfo(WorldEventService.TypeInfo info) {
        return new WorldEventTypeInfo()
                .type(WorldEventType.fromValue(info.type().name()))
                .label(info.type().getLabel())
                .description(info.description())
                .targetable(info.type().isTargetable())
                .timed(info.type().isTimed())
                .effect(WorldEventTypeInfo.EffectEnum.fromValue(info.type().getEffect().name()))
                .minor(info.type().isMinor())
                .defaultDurationMinutes(info.defaultMinutes())
                .banner(info.banner())
                .forbiddenActions(info.forbids().stream().map(Enum::name).toList());
    }

    public static WorldEventOverview toOverview(WorldEventService.Overview overview) {
        return new WorldEventOverview()
                .currentTick(overview.currentTick())
                .events(overview.events().stream().map(e -> toEvent(e, overview.currentTick())).toList());
    }

    public static WorldEvent toEvent(WorldEventEntity event, long currentTick) {
        return new WorldEvent()
                .id(event.getId())
                .type(WorldEventType.fromValue(event.getType().name()))
                .targetPlayerId(event.getTargetPlayerId())
                .startedTick(event.getStartedTick())
                .effectiveUntilTick(event.getEffectiveUntilTick())
                .inForce(event.inForce(currentTick));
    }
}
