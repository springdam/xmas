package com.xmas.game.engine.research;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.engine.config.ResearchProperties;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerResearchEntity;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerResearchRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class JpaResearchGateway implements ResearchGateway {

    private static final int MASTERY_LEVEL = 3;

    private final PlayerResearchRepository repository;
    private final PalaceService palaceService;
    private final PlayerEconomyRepository economyRepository;
    private final PendingActionRepository pendingActionRepository;
    private final ResearchProperties properties;

    @Override
    @Transactional(readOnly = true)
    public int level(UUID playerId, ActionType research) {
        return repository.findByPlayerIdAndResearchType(playerId, research)
                .map(PlayerResearchEntity::getLevel)
                .orElse(0);
    }

    @Override
    @Transactional
    public void advanceResearch(UUID playerId, ActionType research) {
        PlayerResearchEntity entity = repository.findByPlayerIdAndResearchType(playerId, research)
                .orElseGet(() -> PlayerResearchEntity.builder()
                        .id(UUID.randomUUID())
                        .playerId(playerId)
                        .researchType(research)
                        .level(0)
                        .build());
        entity.setLevel(entity.getLevel() + 1);
        repository.save(entity);
        if (entity.getLevel() == MASTERY_LEVEL) {
            palaceService.award(playerId, "mastering " + research.name().replace("RESEARCH_", "").replace('_', ' '));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public int researchSlots(UUID playerId) {
        return Math.max(1, labs(playerId));
    }

    @Override
    @Transactional(readOnly = true)
    public double researchTimeFactor(UUID playerId) {
        return Math.max(0.1, 1 - properties.getResearchLabTimeReduction() * (Math.max(1, labs(playerId)) - 1));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canBuildResearchLab(UUID playerId) {
        return labs(playerId) + labsUnderConstruction(playerId) < properties.getMaxResearchLabs();
    }

    @Override
    @Transactional(readOnly = true)
    public long nextResearchLabCost(UUID playerId) {
        return nth(properties.getResearchLabPrices(), labs(playerId) + labsUnderConstruction(playerId));
    }

    @Override
    @Transactional(readOnly = true)
    public long nextResearchLabBuildMillis(UUID playerId) {
        return nth(properties.getResearchLabBuildMillis(), labs(playerId) + labsUnderConstruction(playerId));
    }

    @Override
    @Transactional
    public void addResearchLab(UUID playerId) {
        economyRepository.findById(playerId).ifPresent(economy -> {
            economy.setResearchLabs(economy.getResearchLabs() + 1);
            economyRepository.save(economy);
        });
    }

    private int labs(UUID playerId) {
        return economyRepository.findById(playerId).map(PlayerEconomyEntity::getResearchLabs).orElse(1);
    }

    private int labsUnderConstruction(UUID playerId) {
        return (int) pendingActionRepository.sumPendingQuantity(playerId, PendingActionStatus.PENDING,
                List.of(ActionType.BUILD_RESEARCH_LAB));
    }

    /** The value for the lab after {@code owned} (the 2nd lab is index 0); past the list, its last value. */
    private static long nth(List<Long> values, int owned) {
        if (values.isEmpty()) {
            return 0;
        }
        return values.get(Math.min(Math.max(owned - 1, 0), values.size() - 1));
    }
}
