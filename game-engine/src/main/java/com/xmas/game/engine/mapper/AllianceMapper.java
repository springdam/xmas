package com.xmas.game.engine.mapper;

import com.xmas.game.engine.alliance.AllianceService;
import com.xmas.game.engine.api.model.Alliance;
import com.xmas.game.engine.api.model.AllianceMember;
import com.xmas.game.engine.api.model.AllianceOverview;
import com.xmas.game.engine.api.model.AllianceRequest;
import com.xmas.game.engine.entity.AllianceRequestEntity;

public final class AllianceMapper {

    private AllianceMapper() {
    }

    public static AllianceOverview toOverview(AllianceService.Overview overview) {
        return new AllianceOverview()
                .alliances(overview.alliances().stream().map(AllianceMapper::toAlliance).toList())
                .myAllianceId(overview.myAllianceId())
                .myRequest(overview.myRequest() == null ? null : toRequest(overview.myRequest()))
                .maxNameLength(AllianceService.MAX_NAME_LENGTH);
    }

    public static Alliance toAlliance(AllianceService.AllianceView view) {
        return new Alliance()
                .id(view.alliance().getId())
                .name(view.alliance().getName())
                .leaderPlayerId(view.alliance().getLeaderPlayerId())
                .foundedTick(view.alliance().getFoundedTick())
                .members(view.members().stream()
                        .map(m -> new AllianceMember().playerId(m.getPlayerId()).joinedTick(m.getJoinedTick()))
                        .toList())
                .requests(view.requests().stream().map(AllianceMapper::toRequest).toList());
    }

    private static AllianceRequest toRequest(AllianceRequestEntity r) {
        return new AllianceRequest()
                .allianceId(r.getAllianceId())
                .playerId(r.getPlayerId())
                .requestedTick(r.getRequestedTick());
    }
}
