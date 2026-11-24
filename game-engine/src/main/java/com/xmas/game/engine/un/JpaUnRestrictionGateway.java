package com.xmas.game.engine.un;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.un.UnRestrictionGateway;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Refuses actions a UN resolution in the actor's game forbids. */
@Component
@RequiredArgsConstructor
public class JpaUnRestrictionGateway implements UnRestrictionGateway {

    /** What a global ceasefire stops: every way of striking another nation. */
    private static final Set<ActionType> CEASEFIRE_BANS = Set.of(
            ActionType.ATTACK, ActionType.SPECIAL_WEAPON_ATTACK, ActionType.DECAPITATION_STRIKE);

    private final UnService unService;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;

    @Override
    @Transactional(readOnly = true)
    public void assertAllowed(UUID actorPlayerId, ActionType type) {
        if (!CEASEFIRE_BANS.contains(type)) {
            return;
        }
        GameEntity game = playerRepository.findById(actorPlayerId)
                .flatMap(player -> gameRepository.findById(player.getGameId()))
                .orElse(null);
        if (game == null) {
            return;
        }
        unService.ceasefireUntil(game).ifPresent(until -> {
            throw new BadRequestException("Forbidden by the UN Global Ceasefire (%s left)"
                    .formatted(UnService.duration(game, until - game.getCurrentTick())));
        });
    }
}
