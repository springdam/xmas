package com.xmas.game.engine.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.config.ActionProperties;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.combat.config.CombatProperties;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.config.EspionageProperties;
import com.xmas.game.engine.config.NationProperties;
import com.xmas.game.engine.config.PalaceProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.config.ResearchProperties;
import com.xmas.game.engine.config.SpecialForcesProperties;
import com.xmas.game.engine.config.SpecialWeaponProperties;
import com.xmas.game.engine.config.UnProperties;
import com.xmas.game.engine.config.UpkeepProperties;
import com.xmas.game.engine.config.WarProperties;
import com.xmas.game.engine.config.WorldEventProperties;
import com.xmas.game.engine.entity.BalanceOverrideEntity;
import com.xmas.game.engine.repository.BalanceOverrideRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BalanceServiceTest {

    private final Map<String, BalanceOverrideEntity> saved = new HashMap<>();
    private final BalanceOverrideRepository repository = mock(BalanceOverrideRepository.class);
    private final ActionDefinitionCatalog catalog = mock(ActionDefinitionCatalog.class);
    private final EconomyProperties economy = new EconomyProperties();
    private final ResearchProperties research = new ResearchProperties();
    private final ActionProperties actions = new ActionProperties();
    private final NationProperties nations = new NationProperties();
    private BalanceService service;

    @BeforeEach
    void setUp() {
        ActionProperties.Definition farm = new ActionProperties.Definition();
        farm.setCostCash(10_000);
        farm.setDescription("Build a farm.");
        actions.getDefinitions().put(ActionType.BUILD_FARM, farm);
        when(repository.findAll()).thenAnswer(i -> List.copyOf(saved.values()));
        when(repository.findById(anyString())).thenAnswer(i -> Optional.ofNullable(saved.get(i.<String>getArgument(0))));
        when(repository.save(any())).thenAnswer(i -> {
            BalanceOverrideEntity e = i.getArgument(0);
            saved.put(e.getKey(), e);
            return e;
        });
        doAnswer(i -> saved.remove(i.<String>getArgument(0))).when(repository).deleteById(anyString());
        when(repository.count()).thenAnswer(i -> (long) saved.size());
        service = newService();
    }

    private BalanceService newService() {
        BalanceService s = new BalanceService(repository, catalog, actions, nations, economy, new UpkeepProperties(),
                new CombatProperties(), new SpecialWeaponProperties(), new EspionageProperties(),
                new SpecialForcesProperties(), research, new PalaceProperties(), new PopularityProperties(),
                new UnProperties(), new WorldEventProperties(), new WarProperties());
        s.afterSingletonsInstantiated();
        return s;
    }

    private BalanceService.Setting setting(String key) {
        return service.sheet().stream().flatMap(g -> g.settings().stream())
                .filter(s -> s.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void listsTheShopAndEveryStatWithItsDefault() {
        List<BalanceService.Group> sheet = service.sheet();
        assertThat(sheet).extracting(BalanceService.Group::key)
                .contains("shop-economy", "start", "economy", "combat", "research", "world-events")
                .doesNotContain("shop-army");   // no army items configured in this test
        BalanceService.Setting price = setting("game.actions.definitions.build-farm.cost-cash");
        assertThat(price.section()).isEqualTo("Build farm");
        assertThat(price.value()).isEqualTo("10000");
        assertThat(setting("game.nations.start.starting-cash").value()).isEqualTo("350000");
        assertThat(setting("game.research.combat-multiplier").type()).isEqualTo(BalanceService.Type.DECIMAL_LIST);
        assertThat(setting("game.actions.research-level-cost-factors").value()).isEqualTo("1,2,3");
    }

    @Test
    void aChangeTakesEffectAtOnceAndIsSaved() {
        BalanceService.Setting changed = service.change("game.economy.farm-yield", "75", "xell");

        assertThat(economy.getFarmYield()).isEqualTo(75);
        assertThat(changed.value()).isEqualTo("75");
        assertThat(changed.defaultValue()).isEqualTo("60");
        assertThat(changed.overridden()).isTrue();
        assertThat(saved.get("game.economy.farm-yield").getUpdatedBy()).isEqualTo("xell");
        verify(catalog, times(1)).reload();   // only the start-up reload: not a shop change
    }

    @Test
    void aShopChangeRebuildsTheCatalog() {
        service.change("game.actions.definitions.build-farm.cost-cash", "12000", "xell");

        assertThat(actions.getDefinitions().get(ActionType.BUILD_FARM).getCostCash()).isEqualTo(12_000);
        verify(catalog, times(2)).reload();
    }

    @Test
    void listsAreCommaSeparated() {
        service.change("game.research.combat-multiplier", "1.1, 1.2 ,1.4", "xell");
        assertThat(research.getCombatMultiplier()).containsExactly(1.1, 1.2, 1.4);
    }

    @Test
    void badValuesAreRefusedAndChangeNothing() {
        assertThatThrownBy(() -> service.change("game.economy.farm-yield", "lots", "xell"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not a whole number");
        assertThatThrownBy(() -> service.change("game.economy.farm-yield", "-5", "xell"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("negative");
        assertThatThrownBy(() -> service.change("game.nope", "1", "xell"))
                .isInstanceOf(BadRequestException.class);
        assertThat(economy.getFarmYield()).isEqualTo(60);
        assertThat(saved).isEmpty();
    }

    @Test
    void anEmptyMaxMeansNoLimit() {
        service.change("game.actions.definitions.build-farm.max-total", "5", "xell");
        assertThat(actions.getDefinitions().get(ActionType.BUILD_FARM).getMaxTotal()).isEqualTo(5);
        service.change("game.actions.definitions.build-farm.max-total", "", "xell");
        assertThat(actions.getDefinitions().get(ActionType.BUILD_FARM).getMaxTotal()).isNull();
        assertThat(saved).isEmpty();   // back at the default: nothing to keep
    }

    @Test
    void resetPutsTheDefaultBack() {
        service.change("game.economy.farm-yield", "75", "xell");
        BalanceService.Setting reset = service.reset("game.economy.farm-yield", "xell");

        assertThat(economy.getFarmYield()).isEqualTo(60);
        assertThat(reset.overridden()).isFalse();
        assertThat(saved).isEmpty();
    }

    @Test
    void savedChangesComeBackAfterARestart() {
        saved.put("game.economy.bank-yield", BalanceOverrideEntity.builder().key("game.economy.bank-yield")
                .value("400").updatedBy("xell").updatedAt(Instant.now()).build());
        saved.put("game.gone", BalanceOverrideEntity.builder().key("game.gone")
                .value("1").updatedBy("xell").updatedAt(Instant.now()).build());

        EconomyProperties fresh = economy;
        fresh.setBankYield(310);
        service = newService();

        assertThat(fresh.getBankYield()).isEqualTo(400);
        assertThat(setting("game.economy.bank-yield").defaultValue()).isEqualTo("310");
        verify(repository, never()).deleteById("game.gone");   // unknown keys are skipped, not lost
    }
}
