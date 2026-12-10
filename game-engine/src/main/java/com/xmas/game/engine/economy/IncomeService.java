package com.xmas.game.engine.economy;

import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.repository.PlayerRelationRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * A nation's income per tick: base income plus its buildings (industry only at full output
 * while farms feed it), scaled by research, popularity and War Economy.
 */
@Service
@RequiredArgsConstructor
public class IncomeService {

    private final EconomyProperties economyProperties;
    private final ResearchModifierService researchModifierService;
    private final PopularityProperties popularityProperties;
    private final PlayerRelationRepository relationRepository;

    private double popularityIncomeFactor(int popularity) {
        double factor = 1.0 + (popularity - 50) * popularityProperties.getIncomePerPopularityPoint();
        return Math.max(popularityProperties.getMinIncomeFactor(),
                Math.min(popularityProperties.getMaxIncomeFactor(), factor));
    }

    /** Cash the player's economy earns per tick, before army upkeep. */
    public long perTick(UUID playerId, PlayerEconomyEntity e, int popularity) {
        return perTick(playerId, e, popularity, YieldFactors.NONE);
    }

    /** As {@link #perTick(UUID, PlayerEconomyEntity, int)}, with each kind of building's yield scaled. */
    public long perTick(UUID playerId, PlayerEconomyEntity e, int popularity, YieldFactors y) {
        double farmIncome = (double) e.getFarms() * economyProperties.getFarmYield() * y.farms();
        // Farms feed industry; the most productive buildings get fed first.
        int food = economyProperties.industryCapacity(e.getFarms());
        int fedRobots = Math.min(e.getRobotFactories(), food);
        int fedFactories = Math.min(e.getFactories(), food - fedRobots);
        double factoryIncome = (fedOutput(fedFactories, e.getFactories()) * economyProperties.getFactoryYield() * y.factories()
                + fedOutput(fedRobots, e.getRobotFactories()) * economyProperties.getRobotFactoryYield() * y.robotFactories())
                * researchModifierService.factoryIncomeMultiplier(playerId);
        double bankIncome = (double) e.getBanks() * economyProperties.getBankYield() * y.banks()
                * researchModifierService.bankIncomeMultiplier(playerId);
        double raw = economyProperties.getBaseIncome() + farmIncome + factoryIncome + bankIncome;
        double total = raw
                * researchModifierService.economyMultiplier(playerId)
                * popularityIncomeFactor(popularity)
                * researchModifierService.warEconomyMultiplier(playerId, relationRepository.isAtWar(playerId));
        return Math.round(total);
    }

    /**
     * Interest on the treasury for one tick: each bank adds interestPerBankPerMinute of the cash on hand every minute,
     * up to maxInterestPerMinute in all, paid a tick's share at a time.
     */
    public long interestPerTick(PlayerEconomyEntity e, long cash, long tickDurationMillis) {
        if (e.getBanks() <= 0 || cash <= 0) {
            return 0;
        }
        double perMinute = Math.min(cash * e.getBanks() * economyProperties.getInterestPerBankPerMinute(),
                economyProperties.getMaxInterestPerMinute());
        return Math.round(perMinute * tickDurationMillis / 60_000.0);
    }

    /** Effective building count: fed buildings in full, the rest at the unfed factor. */
    private double fedOutput(int fed, int total) {
        return fed + (total - fed) * economyProperties.getUnfedIndustryFactor();
    }
}
