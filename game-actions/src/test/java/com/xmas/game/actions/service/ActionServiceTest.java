package com.xmas.game.actions.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.xmas.game.actions.config.ActionProperties;
import com.xmas.game.actions.domain.ActionResult;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.handler.army.DemolishAirDefenseBatteryHandler;
import com.xmas.game.actions.handler.army.DemolishNuclearSubHandler;
import com.xmas.game.actions.handler.economy.BuildFarmHandler;
import com.xmas.game.actions.handler.economy.DemolishFarmHandler;
import com.xmas.game.actions.handler.specialweapon.SpecialWeaponAttackHandler;
import com.xmas.game.actions.handler.specialweapon.ThermonuclearStrikeHandler;
import com.xmas.game.actions.modifier.ActionModifiers;
import com.xmas.game.actions.queue.PendingActionQueue;
import com.xmas.game.actions.specialweapon.SpecialWeaponResolver;
import com.xmas.game.actions.state.InMemoryPlayerStateGateway;
import com.xmas.game.common.error.BadRequestException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ActionServiceTest {

    private InMemoryPlayerStateGateway state;
    private RecordingQueue queue;
    private ActionService actionService;
    private final UUID player = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ActionProperties properties = new ActionProperties();
        properties.getDefinitions().put(ActionType.BUILD_FARM, definition(10_000, 0, false));
        properties.getDefinitions().put(ActionType.DEMOLISH_FARM, definition(0, 0, false));
        properties.getDefinitions().put(ActionType.PERFORM_CYBER_ATTACK, definition(5_000, 15_000, true));

        state = new InMemoryPlayerStateGateway();
        queue = new RecordingQueue();
        actionService = buildService(properties);
    }

    private ActionService buildService(ActionProperties properties) {
        ActionDefinitionCatalog catalog = new ActionDefinitionCatalog(properties);
        catalog.load();
        ActionHandlerRegistry registry = new ActionHandlerRegistry(
                List.of(new BuildFarmHandler(state), new DemolishFarmHandler(state)));
        return new ActionService(catalog, registry, queue, state, new AllResearchGateway(), (actor, type, target) -> { },
                ActionModifiers.NONE);
    }

    private ActionProperties.Definition definition(long cost, long durationMillis, boolean targeted) {
        ActionProperties.Definition def = new ActionProperties.Definition();
        def.setCostCash(cost);
        def.setDurationMillis(durationMillis);
        def.setTargeted(targeted);
        return def;
    }

    @Test
    void submit_takesAllianceDetailsOnlyForAllianceActions() {
        assertThatThrownBy(() -> actionService.submit(ActionType.BUILD_FARM, player, null, 1, null, false,
                "North Pole", null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("alliance name");
        assertThatThrownBy(() -> actionService.submit(ActionType.BUILD_FARM, player, null, 1, null, false,
                null, UUID.randomUUID()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("takes an alliance");
        assertThat(state.getAssetCount(player, ActionType.BUILD_FARM)).isZero();
    }

    @Test
    void submit_refusesWhatAUnResolutionForbidsBeforeCharging() {
        ActionProperties properties = new ActionProperties();
        properties.getDefinitions().put(ActionType.BUILD_FARM, definition(10_000, 0, false));
        ActionDefinitionCatalog catalog = new ActionDefinitionCatalog(properties);
        catalog.load();
        ActionService embargoed = new ActionService(catalog,
                new ActionHandlerRegistry(List.of(new BuildFarmHandler(state))), queue, state,
                new AllResearchGateway(), (actor, type, target) -> {
                    throw new BadRequestException("Forbidden by the UN Arms Embargo against IRAN (3:20 left)");
                }, ActionModifiers.NONE);
        long before = state.getCash(player);

        assertThatThrownBy(() -> embargoed.submit(ActionType.BUILD_FARM, player, null, 1))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Arms Embargo");
        assertThat(state.getCash(player)).isEqualTo(before);
        assertThat(state.getAssetCount(player, ActionType.BUILD_FARM)).isZero();
    }

    @Test
    void demolishFarm_removesStandingFarmsForFree() {
        actionService.submit(ActionType.BUILD_FARM, player, null, 3);
        long before = state.getCash(player);

        ActionResult result = actionService.submit(ActionType.DEMOLISH_FARM, player, null, 2);

        assertThat(result.isCompletedImmediately()).isTrue();
        assertThat(state.getAssetCount(player, ActionType.BUILD_FARM)).isEqualTo(1);
        assertThat(state.getCash(player)).isEqualTo(before);
    }

    @Test
    void demolishFarm_rejectsMoreThanStanding() {
        actionService.submit(ActionType.BUILD_FARM, player, null, 1);

        assertThatThrownBy(() -> actionService.submit(ActionType.DEMOLISH_FARM, player, null, 2))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Only 1 standing");
        assertThat(state.getAssetCount(player, ActionType.BUILD_FARM)).isEqualTo(1);
    }

    @Test
    void decommissionNuclearSub_scrapsTheSubForFreeAndOnlyIfThereIsOne() {
        ActionProperties properties = new ActionProperties();
        properties.getDefinitions().put(ActionType.DEMOLISH_NUCLEAR_SUB, definition(0, 0, false));
        ActionDefinitionCatalog catalog = new ActionDefinitionCatalog(properties);
        catalog.load();
        ActionService service = new ActionService(catalog,
                new ActionHandlerRegistry(List.of(new DemolishNuclearSubHandler(state))), queue, state,
                new AllResearchGateway(), (actor, type, target) -> { }, ActionModifiers.NONE);

        assertThatThrownBy(() -> service.submit(ActionType.DEMOLISH_NUCLEAR_SUB, player, null, 1))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Nothing to demolish");

        state.addAsset(player, ActionType.BUILD_NUCLEAR_SUB, 1);
        long before = state.getCash(player);
        ActionResult result = service.submit(ActionType.DEMOLISH_NUCLEAR_SUB, player, null, 1);

        assertThat(result.isCompletedImmediately()).isTrue();
        assertThat(state.getAssetCount(player, ActionType.BUILD_NUCLEAR_SUB)).isZero();
        assertThat(state.getCash(player)).isEqualTo(before);
    }

    @Test
    void demolishAirDefenseBattery_tearsDownStandingBatteriesForFree() {
        ActionProperties properties = new ActionProperties();
        properties.getDefinitions().put(ActionType.DEMOLISH_AIR_DEFENSE_BATTERY, definition(0, 0, false));
        ActionDefinitionCatalog catalog = new ActionDefinitionCatalog(properties);
        catalog.load();
        ActionService service = new ActionService(catalog,
                new ActionHandlerRegistry(List.of(new DemolishAirDefenseBatteryHandler(state))), queue, state,
                new AllResearchGateway(), (actor, type, target) -> { }, ActionModifiers.NONE);
        state.addAsset(player, ActionType.BUILD_AIR_DEFENSE_BATTERY, 3);
        long before = state.getCash(player);

        assertThatThrownBy(() -> service.submit(ActionType.DEMOLISH_AIR_DEFENSE_BATTERY, player, null, 4))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Only 3 standing");
        ActionResult result = service.submit(ActionType.DEMOLISH_AIR_DEFENSE_BATTERY, player, null, 2);

        assertThat(result.isCompletedImmediately()).isTrue();
        assertThat(state.getAssetCount(player, ActionType.BUILD_AIR_DEFENSE_BATTERY)).isEqualTo(1);
        assertThat(state.getCash(player)).isEqualTo(before);
    }

    @Test
    void buildFarm_immediatelyChargesAndGrantsAsset() {
        long before = state.getCash(player);

        ActionResult result = actionService.submit(ActionType.BUILD_FARM, player, null, 2);

        assertThat(result.isCompletedImmediately()).isTrue();
        assertThat(state.getCash(player)).isEqualTo(before - 20_000);
        assertThat(state.getAssetCount(player, ActionType.BUILD_FARM)).isEqualTo(2);
        // Logged for the game master's activity view, but never queued for the tick.
        assertThat(queue.completed).containsExactly(ActionType.BUILD_FARM);
        assertThat(queue.calls).isEmpty();
    }

    @Test
    void buildFarm_rejectsTargetOnNonTargetedAction() {
        assertThatThrownBy(() -> actionService.submit(ActionType.BUILD_FARM, player, UUID.randomUUID(), 1))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void buildFarm_rejectsInsufficientFunds() {
        assertThatThrownBy(() -> actionService.submit(ActionType.BUILD_FARM, player, null, 1_000))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void onlySpyOperationsCanFlyAFalseFlag() {
        assertThatThrownBy(() -> actionService.submit(ActionType.BUILD_FARM, player, null, 1, null, true))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("cannot fly a false flag");
        assertThat(ActionType.PERFORM_HEIST.supportsFalseFlag()).isTrue();
        assertThat(ActionType.STOKE_INSURGENCY.supportsFalseFlag()).isFalse();
    }

    @Test
    void targetedAction_requiresTarget() {
        assertThatThrownBy(() -> actionService.submit(ActionType.PERFORM_CYBER_ATTACK, player, null, 1))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void unimplementedAction_isRejected() {
        assertThatThrownBy(() ->
                actionService.submit(ActionType.PERFORM_CYBER_ATTACK, player, UUID.randomUUID(), 1))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void timedAction_chargesAndEnqueuesWithoutGrantingAsset() {
        ActionProperties properties = new ActionProperties();
        properties.getDefinitions().put(ActionType.BUILD_FARM, definition(10_000, 30_000, false));
        ActionService timedService = buildService(properties);
        long before = state.getCash(player);

        timedService.submit(ActionType.BUILD_FARM, player, null, 1);

        assertThat(state.getCash(player)).isEqualTo(before - 10_000);
        assertThat(state.getAssetCount(player, ActionType.BUILD_FARM)).isZero();
        assertThat(queue.calls).hasSize(1);
    }

    private static final class AllResearchGateway implements com.xmas.game.actions.research.ResearchGateway {
        @Override
        public int level(UUID playerId, ActionType research) {
            return 1;
        }

        @Override
        public void advanceResearch(UUID playerId, ActionType research) {
        }
    }

    @Test
    void aWorldEventCanMakeActionsDearerAndSlower() {
        ActionModifiers dearAndSlow = new ActionModifiers() {
            @Override
            public double priceFactor(UUID actor, ActionType type) {
                return 1.10;
            }

            @Override
            public double timeFactor(UUID actor, ActionType type) {
                return 1.5;
            }
        };
        ActionProperties properties = new ActionProperties();
        properties.getDefinitions().put(ActionType.BUILD_FARM, definition(10_000, 0, false));
        ActionDefinitionCatalog catalog = new ActionDefinitionCatalog(properties);
        catalog.load();
        ActionService pricey = new ActionService(catalog, new ActionHandlerRegistry(List.of(new BuildFarmHandler(state))),
                queue, state, new AllResearchGateway(), (actor, type, target) -> { }, dearAndSlow);
        long before = state.getCash(player);

        pricey.submit(ActionType.BUILD_FARM, player, null, 2);

        assertThat(state.getCash(player)).isEqualTo(before - 22_000);   // $10k farms, 10% dearer
    }

    // ----- A fallen nation's nuclear submarine: the last stand -----

    private final UUID rival = UUID.randomUUID();

    /** A service that knows strikes (2-minute flights at $50k a warhead) and farms. */
    private ActionService strikeService() {
        ActionProperties properties = new ActionProperties();
        properties.getDefinitions().put(ActionType.BUILD_FARM, definition(10_000, 0, false));
        properties.getDefinitions().put(ActionType.SPECIAL_WEAPON_ATTACK, definition(50_000, 120_000, true));
        properties.getDefinitions().put(ActionType.THERMONUCLEAR_STRIKE, definition(50_000, 120_000, true));
        ActionDefinitionCatalog catalog = new ActionDefinitionCatalog(properties);
        catalog.load();
        SpecialWeaponResolver noBlast = (actor, target, warheads, fusion) -> { };
        ActionHandlerRegistry registry = new ActionHandlerRegistry(List.of(new BuildFarmHandler(state),
                new SpecialWeaponAttackHandler(state, noBlast), new ThermonuclearStrikeHandler(state, noBlast)));
        return new ActionService(catalog, registry, queue, state, new AllResearchGateway(), (actor, type, target) -> { },
                ActionModifiers.NONE);
    }

    @Test
    void aFallenNationsSubmarineLaunchesUpToTwoWarheadsAsARegularStrike() {
        ActionService service = strikeService();
        state.addAsset(player, ActionType.BUILD_NUKE, 3);
        state.addAsset(player, ActionType.BUILD_FUSION_NUKE, 1);
        state.fall(player, 2);
        long before = state.getCash(player);

        service.submit(ActionType.SPECIAL_WEAPON_ATTACK, player, rival, 1);
        service.submit(ActionType.THERMONUCLEAR_STRIKE, player, rival, 1);

        // Launched as usual: queued to fly, paid for, the warheads off the stockpile.
        assertThat(queue.calls).containsExactly(ActionType.SPECIAL_WEAPON_ATTACK, ActionType.THERMONUCLEAR_STRIKE);
        assertThat(state.getCash(player)).isEqualTo(before - 100_000);
        assertThat(state.getAssetCount(player, ActionType.BUILD_NUKE)).isEqualTo(2);
        assertThat(state.getAssetCount(player, ActionType.BUILD_FUSION_NUKE)).isZero();
        // Two is all the sub may fire: the third is refused like any other act of a fallen nation.
        assertThat(state.lastStandWarheadsLeft(player)).isZero();
        assertThatThrownBy(() -> service.submit(ActionType.SPECIAL_WEAPON_ATTACK, player, rival, 1))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("collapsed");
        assertThat(state.getAssetCount(player, ActionType.BUILD_NUKE)).isEqualTo(2);
    }

    @Test
    void theSubmarineCannotFireMoreThanItHasLeftInOneGo() {
        ActionService service = strikeService();
        state.addAsset(player, ActionType.BUILD_NUKE, 5);
        state.fall(player, 2);
        long before = state.getCash(player);

        assertThatThrownBy(() -> service.submit(ActionType.SPECIAL_WEAPON_ATTACK, player, rival, 3))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("only 2 more warheads");
        assertThat(state.getCash(player)).isEqualTo(before);
        assertThat(state.lastStandWarheadsLeft(player)).isEqualTo(2);
    }

    @Test
    void aFallenNationWithoutASubmarineCannotStrike() {
        ActionService service = strikeService();
        state.addAsset(player, ActionType.BUILD_NUKE, 2);
        state.fall(player, 0);

        assertThatThrownBy(() -> service.submit(ActionType.SPECIAL_WEAPON_ATTACK, player, rival, 1))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("collapsed");
        assertThat(queue.calls).isEmpty();
    }

    @Test
    void theSubmarineOnlyLaunchesWarheads() {
        ActionService service = strikeService();
        state.fall(player, 2);

        assertThatThrownBy(() -> service.submit(ActionType.BUILD_FARM, player, null, 1))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("collapsed");
        assertThat(state.lastStandWarheadsLeft(player)).isEqualTo(2);
    }

    private static final class RecordingQueue implements PendingActionQueue {
        private final List<ActionType> calls = new ArrayList<>();

        private final List<ActionType> completed = new ArrayList<>();

        @Override
        public void enqueue(ActionType type, UUID actor, UUID target, int quantity, ActionType researchType,
                            boolean falseFlag, Instant completesAt) {
            calls.add(type);
        }

        @Override
        public void recordCompleted(ActionType type, UUID actor, UUID target, int quantity, ActionType researchType,
                                    boolean falseFlag, Instant at) {
            completed.add(type);
        }
    }
}
