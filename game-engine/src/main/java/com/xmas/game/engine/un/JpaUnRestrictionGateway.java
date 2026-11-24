package com.xmas.game.engine.un;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.un.UnRestrictionGateway;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Refuses actions a UN resolution in the actor's game forbids. */
@Component
@RequiredArgsConstructor
public class JpaUnRestrictionGateway implements UnRestrictionGateway {

    private final UnService unService;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;

    @Override
    @Transactional(readOnly = true)
    public void assertAllowed(UUID actorPlayerId, ActionType type, UUID targetPlayerId) {
        playerRepository.findById(actorPlayerId)
                .flatMap(player -> gameRepository.findById(player.getGameId()))
                .flatMap(game -> unService.forbids(game, actorPlayerId, type, targetPlayerId))
                .ifPresent(reason -> {
                    throw new BadRequestException(reason);
                });
    }
}
