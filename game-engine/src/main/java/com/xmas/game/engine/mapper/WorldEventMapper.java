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

    public static WorldEventOverview toOverview(WorldEventService.Overview overview,
                                                java.util.function.Function<WorldEventEntity, String> label) {
        return new WorldEventOverview()
                .currentTick(overview.currentTick())
                .events(overview.events().stream().map(e -> toEvent(e, overview.currentTick(), label.apply(e))).toList());
    }

    public static com.xmas.game.engine.api.model.HeadlineCatalog toHeadlines(
            List<com.xmas.game.engine.worldevent.Headline> headlines, double strength) {
        return new com.xmas.game.engine.api.model.HeadlineCatalog()
                .strength(strength)
                .headlines(headlines.stream().map(h -> new com.xmas.game.engine.api.model.HeadlineInfo()
                        .key(h.key()).title(h.title()).theme(h.theme()).headline(h.headline()).basis(h.basis())
                        .month(h.month()).source(h.source())
                        .effect(com.xmas.game.engine.api.model.HeadlineInfo.EffectEnum.fromValue(h.effect().name()))
                        .timed(h.timed()).summary(h.summary(strength))
                        .price(h.price().entrySet().stream().collect(java.util.stream.Collectors.toMap(
                                e -> e.getKey().name(), java.util.Map.Entry::getValue)))
                        .buildTime(h.buildTime()).researchTime(h.researchTime()))
                        .toList());
    }

    public static WorldEvent toEvent(WorldEventEntity event, long currentTick, String label) {
        return new WorldEvent()
                .id(event.getId())
                .headlineKey(event.getHeadlineKey())
                .label(label)
                .type(WorldEventType.fromValue(event.getType().name()))
                .targetPlayerId(event.getTargetPlayerId())
                .startedTick(event.getStartedTick())
                .effectiveUntilTick(event.getEffectiveUntilTick())
                .inForce(event.inForce(currentTick));
    }
}
