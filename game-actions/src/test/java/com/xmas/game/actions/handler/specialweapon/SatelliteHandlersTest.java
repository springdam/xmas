package com.xmas.game.actions.handler.specialweapon;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.specialweapon.SatelliteGateway;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SatelliteHandlersTest {

    private final UUID actor = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();
    private final PlayerStateGateway state = mock(PlayerStateGateway.class);
    private final SatelliteGateway satellites = mock(SatelliteGateway.class);

    private ActionContext ctx(ActionType type, long cost) {
        return ActionContext.builder().actorPlayerId(actor).targetPlayerId(target).quantity(1)
                .definition(ActionDefinition.builder().actionType(type).costCash(cost).targeted(true).build())
                .build();
    }

    // ---- Point Satellite ----

    private final PointSatelliteHandler point = new PointSatelliteHandler(state, satellites);

    @Test
    void pointingNeedsASatelliteInOrbit() {
        assertThatThrownBy(() -> point.validate(ctx(ActionType.POINT_SATELLITE, 0)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("no spy satellite");
    }

    @Test
    void pointingNeedsAFreeSlot() {
        when(state.getAssetCount(actor, ActionType.BUILD_ESPIONAGE_SATELLITE)).thenReturn(1);
        when(satellites.freeSlots(actor)).thenReturn(0);
        assertThatThrownBy(() -> point.validate(ctx(ActionType.POINT_SATELLITE, 0)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Every satellite slot is in use");

        when(satellites.freeSlots(actor)).thenReturn(1);
        assertThatCode(() -> point.validate(ctx(ActionType.POINT_SATELLITE, 0))).doesNotThrowAnyException();
    }

    @Test
    void aRivalIsWatchedOnlyOnce() {
        when(state.getAssetCount(actor, ActionType.BUILD_ESPIONAGE_SATELLITE)).thenReturn(1);
        when(satellites.freeSlots(actor)).thenReturn(1);
        when(satellites.watches(actor, target)).thenReturn(true);
        assertThatThrownBy(() -> point.validate(ctx(ActionType.POINT_SATELLITE, 0)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already watch");
    }

    @Test
    void oneSatelliteOnItsWayPerRival() {
        when(state.getAssetCount(actor, ActionType.BUILD_ESPIONAGE_SATELLITE)).thenReturn(1);
        when(satellites.freeSlots(actor)).thenReturn(1);
        when(state.hasPendingAgainst(actor, Set.of(ActionType.POINT_SATELLITE), target)).thenReturn(true);
        assertThatThrownBy(() -> point.validate(ctx(ActionType.POINT_SATELLITE, 0)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already on its way");
    }

    @Test
    void arrivingStartsTheWatch() {
        point.onComplete(ctx(ActionType.POINT_SATELLITE, 0));
        verify(satellites).watch(actor, target);
    }

    // ---- Release Satellite ----

    private final ReleaseSatelliteHandler release = new ReleaseSatelliteHandler(state, satellites);

    @Test
    void releasingOnlyWhatIsWatched() {
        assertThatThrownBy(() -> release.validate(ctx(ActionType.RELEASE_SATELLITE, 0)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not watching");

        when(satellites.watches(actor, target)).thenReturn(true);
        assertThatCode(() -> release.validate(ctx(ActionType.RELEASE_SATELLITE, 0))).doesNotThrowAnyException();
        release.onComplete(ctx(ActionType.RELEASE_SATELLITE, 0));
        verify(satellites).release(actor, target);
    }

    // ---- Launch ASAT ----

    private final LaunchAsatHandler asat = new LaunchAsatHandler(state, satellites);

    @Test
    void anAsatNeedsSatellitesToShootAt() {
        when(state.getCash(actor)).thenReturn(1_000_000L);
        assertThatThrownBy(() -> asat.validate(ctx(ActionType.LAUNCH_ASAT, 75_000)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("no satellites in orbit");

        when(state.getAssetCount(target, ActionType.BUILD_ESPIONAGE_SATELLITE)).thenReturn(1);
        assertThatCode(() -> asat.validate(ctx(ActionType.LAUNCH_ASAT, 75_000))).doesNotThrowAnyException();
    }

    @Test
    void oneAsatInFlightPerRival() {
        when(state.getCash(actor)).thenReturn(1_000_000L);
        when(state.getAssetCount(target, ActionType.BUILD_ESPIONAGE_SATELLITE)).thenReturn(1);
        when(state.hasPendingAgainst(actor, Set.of(ActionType.LAUNCH_ASAT), target)).thenReturn(true);
        assertThatThrownBy(() -> asat.validate(ctx(ActionType.LAUNCH_ASAT, 75_000)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("still in flight");
    }

    @Test
    void launchingChargesAndAnnouncesThenTheMissileArrives() {
        ActionContext launch = ctx(ActionType.LAUNCH_ASAT, 75_000);
        asat.begin(launch);
        verify(state).charge(actor, 75_000);
        verify(satellites).announceAsat(actor, target);

        asat.onComplete(launch);
        verify(satellites).resolveAsat(actor, target);
    }
}
