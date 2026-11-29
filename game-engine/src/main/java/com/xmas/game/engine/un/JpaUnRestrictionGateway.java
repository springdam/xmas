package com.xmas.game.engine.un;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.un.UnRestrictionGateway;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.worldevent.WorldEventService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Refuses actions a UN resolution or a world event in the actor's game forbids. */
@Component
@RequiredArgsConstructor
public class JpaUnRestrictionGateway implements UnRestrictionGateway {

    private final UnService unService;
    private final WorldEventService worldEventService;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;

    @Override
    @Transactional(readOnly = true)
    public void assertAllowed(UUID actorPlayerId, ActionType type, UUID targetPlayerId) {
        playerRepository.findById(actorPlayerId)
                .flatMap(player -> gameRepository.findById(player.getGameId()))
                .flatMap(game -> unService.forbids(game, actorPlayerId, type, targetPlayerId)
                        .or(() -> worldEventService.forbids(game, type)))
                .ifPresent(reason -> {
                    throw new BadRequestException(reason);
                });
    }
}
