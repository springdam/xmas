package com.xmas.game.engine.mapper;

import com.xmas.game.engine.api.model.Nation;
import com.xmas.game.engine.api.model.ObservedMove;
import com.xmas.game.engine.api.model.ObservedNation;
import com.xmas.game.engine.api.model.ObservedNews;
import com.xmas.game.engine.api.model.ObservedWar;
import com.xmas.game.engine.api.model.ObserverView;
import com.xmas.game.engine.observer.ObserverViewService;
import com.xmas.game.newsfeed.entity.NewsEventEntity;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

public final class ObserverMapper {

    private ObserverMapper() {
    }

    /**
     * {@code usernames} and {@code avatarUrls} are keyed by account id; {@code label} names a world event, as on
     * the players' own world-events view.
     */
    public static ObserverView toView(ObserverViewService.Snapshot snapshot, Map<UUID, String> usernames,
                                      Map<UUID, String> avatarUrls, long normalTickMillis,
                                      java.util.function.Function<com.xmas.game.engine.entity.WorldEventEntity, String> label) {
        return new ObserverView()
                .game(GameMapper.toGameResponse(snapshot.game()).normalTickMillis(normalTickMillis))
                .nations(snapshot.nations().stream()
                        .map(n -> toNation(n, usernames.get(n.player().getAccountId()),
                                avatarUrls.get(n.player().getAccountId())))
                        .toList())
                .wars(snapshot.wars().stream()
                        .map(w -> new ObservedWar().playerA(w.playerA()).playerB(w.playerB()))
                        .toList())
                .inFlight(snapshot.inFlight().stream().map(ObserverMapper::toMove).toList())
                .news(snapshot.news().stream().map(ObserverMapper::toNews).toList())
                .un(UnMapper.toOverview(snapshot.un()))
                .worldEvents(WorldEventMapper.toOverview(snapshot.worldEvents(), label))
                .alliances(snapshot.alliances().alliances().stream().map(AllianceMapper::toAlliance).toList());
    }

    private static ObservedNation toNation(ObserverViewService.Nation n, String username, String avatarUrl) {
        return new ObservedNation()
                .playerId(n.player().getId())
                .nation(n.player().getNation() == null ? null : Nation.fromValue(n.player().getNation().name()))
                .username(username)
                .nickname(n.player().getNickname())
                .avatarUrl(avatarUrl)
                .clicks(n.player().getClicks())
                .actionsTaken(n.player().getActionsTaken())
                .popularity(n.player().getPopularity())
                .defcon(n.player().getDefcon())
                .eliminated(n.player().isEliminated())
                .palaceValue(n.palaceValue())
                .score(n.score())
                .rank(n.rank());
    }

    private static ObservedMove toMove(ObserverViewService.Move m) {
        return new ObservedMove()
                .id(m.id())
                .actionType(m.actionType().name())
                .actorPlayerId(m.actorPlayerId())
                .targetPlayerId(m.targetPlayerId())
                .landsInMillis(m.landsInMillis());
    }

    private static ObservedNews toNews(NewsEventEntity n) {
        return new ObservedNews()
                .id(n.getId())
                .type(n.getType().name())
                .actorPlayerId(n.getActorPlayerId())
                .targetPlayerId(n.getTargetPlayerId())
                .headline(n.getHeadline())
                .gameTime(n.getGameTime().atOffset(ZoneOffset.UTC));
    }
}
