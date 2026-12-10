package com.xmas.game.actions.handler.specialweapon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionContext;
import com.xmas.game.actions.domain.ActionDefinition;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.specialweapon.SpecialWeaponResolver;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StrikeHandlersTest {

    private final UUID attacker = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();
    private final PlayerStateGateway state = mock(PlayerStateGateway.class);
    private final SpecialWeaponResolver resolver = mock(SpecialWeaponResolver.class);

    private ActionContext strike(ActionType type, int warheads) {
        return ActionContext.builder()
                .actorPlayerId(attacker)
                .targetPlayerId(target)
                .quantity(warheads)
                .definition(ActionDefinition.builder()
                        .actionType(type).category(ActionCategory.DIPLOMACY).costCash(50_000).durationMillis(120_000)
                        .targeted(true)
                        .build())
                .build();
    }

    @Test
    void warheadsLeaveTheStockpileAtLaunchNotOnImpact() {
        SpecialWeaponAttackHandler handler = new SpecialWeaponAttackHandler(state, resolver);
        when(state.getCash(attacker)).thenReturn(1_000_000L);
        when(state.getAssetCount(attacker, ActionType.BUILD_NUKE)).thenReturn(3);

        handler.validate(strike(ActionType.SPECIAL_WEAPON_ATTACK, 2));
        handler.begin(strike(ActionType.SPECIAL_WEAPON_ATTACK, 2));

        verify(state).addAsset(attacker, ActionType.BUILD_NUKE, -2);
        verify(resolver).onLaunch(attacker, target);   // both sides go to DEFCON 1 at once...
        org.mockito.Mockito.verifyNoMoreInteractions(resolver);   // ...but nothing lands until the flight time is up
    }

    @Test
    void fusionWarheadsLeaveTheirOwnStockpile() {
        ThermonuclearStrikeHandler handler = new ThermonuclearStrikeHandler(state, resolver);
        when(state.getCash(attacker)).thenReturn(1_000_000L);
        when(state.getAssetCount(attacker, ActionType.BUILD_FUSION_NUKE)).thenReturn(1);

        handler.begin(strike(ActionType.THERMONUCLEAR_STRIKE, 1));
        handler.onComplete(strike(ActionType.THERMONUCLEAR_STRIKE, 1));

        verify(state).addAsset(attacker, ActionType.BUILD_FUSION_NUKE, -1);
        verify(resolver).launch(attacker, target, 1, true);
    }

    @Test
    void eachEarlyWarningRadarOfTheTargetAddsAMinuteOfFlight() {
        when(state.earlyWarningMillis(target, true)).thenReturn(120_000L);   // two radars

        assertThat(new SpecialWeaponAttackHandler(state, resolver)
                .durationMillis(strike(ActionType.SPECIAL_WEAPON_ATTACK, 1))).isEqualTo(240_000L);
        assertThat(new ThermonuclearStrikeHandler(state, resolver)
                .durationMillis(strike(ActionType.THERMONUCLEAR_STRIKE, 1))).isEqualTo(240_000L);
    }

    @Test
    void warheadsAlreadyInTheAirCannotBeLaunchedAgain() {
        // After launching 2 of 3, the stockpile reads 1: a second launch of 2 is refused.
        SpecialWeaponAttackHandler handler = new SpecialWeaponAttackHandler(state, resolver);
        when(state.getCash(attacker)).thenReturn(1_000_000L);
        when(state.getAssetCount(attacker, ActionType.BUILD_NUKE)).thenReturn(1);

        assertThatThrownBy(() -> handler.validate(strike(ActionType.SPECIAL_WEAPON_ATTACK, 2)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Not enough warheads");
    }
}
