package com.xmas.game.engine.worldevent;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.modifier.ActionModifiers;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Prices and times of actions under the headlines in force in the actor's game. */
@Component
@RequiredArgsConstructor
public class WorldEventActionModifiers implements ActionModifiers {

    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final WorldEventService worldEventService;

    @Override
    @Transactional(readOnly = true)
    public double priceFactor(UUID actorPlayerId, ActionType type) {
        return playerRepository.findById(actorPlayerId)
                .flatMap(p -> gameRepository.findById(p.getGameId()))
                .map(game -> worldEventService.priceFactor(game, type.getCategory()))
                .orElse(1.0);
    }

    @Override
    @Transactional(readOnly = true)
    public double timeFactor(UUID actorPlayerId, ActionType type) {
        return playerRepository.findById(actorPlayerId)
                .flatMap(p -> gameRepository.findById(p.getGameId()))
                .map(game -> worldEventService.timeFactor(game, type.getCategory() == ActionCategory.RESEARCH))
                .orElse(1.0);
    }
}
