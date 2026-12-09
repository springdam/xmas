package com.xmas.game.engine.space;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.actions.space.SpaceGateway;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerSpacePartEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerSpacePartRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Mars mission's built parts. Mostly secret: only the builder hears about them, except the four milestones in
 * {@link #ANNOUNCED}, which the whole world hears about as an anonymous "SPACE RACE:" headline: that a nation got
 * there, never which (the players' screens put it up on a full-screen card).
 */
@Component
@RequiredArgsConstructor
public class JpaSpaceGateway implements SpaceGateway {

    private final PlayerSpacePartRepository repository;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final NewsService newsService;

    /** Parts too big to hide: completing one is world news. */
    static final Set<ActionType> ANNOUNCED = Set.of(ActionType.SPACE_FIRST_STAGE, ActionType.SPACE_PRIMARY_BOOSTERS,
            ActionType.SPACE_COMMAND_MODULE, ActionType.SPACE_LANDING_MODULE);

    @Override
    @Transactional(readOnly = true)
    public boolean hasPart(UUID playerId, ActionType part) {
        return repository.existsByPlayerIdAndPart(playerId, part);
    }

    @Override
    @Transactional
    public void addPart(UUID playerId, ActionType part) {
        repository.save(PlayerSpacePartEntity.builder().id(UUID.randomUUID()).playerId(playerId).part(part).build());
        String name = part.name().replace("SPACE_", "").replace('_', ' ').toLowerCase();
        playerRepository.findById(playerId).ifPresent(player -> {
            newsService.record(player.getGameId(), NewsType.DIPLOMACY, NewsVisibility.ACTOR_ONLY, playerId, null,
                    "Your engineers completed the %s for the Mars mission.".formatted(name), gameTime(player));
            if (ANNOUNCED.contains(part)) {
                // No actor on it: the world learns that a nation got this far, not which one.
                newsService.record(player.getGameId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, null, null,
                        "SPACE RACE: A nation has completed the %s of its Mars ship. %d of %d parts built.".formatted(
                                name, repository.findByPlayerId(playerId).size(), partCount()),
                        gameTime(player));
            }
        });
    }

    @Override
    @Transactional(readOnly = true)
    public boolean shipComplete(UUID playerId) {
        List<ActionType> built = parts(playerId);
        return Arrays.stream(ActionType.values())
                .filter(type -> type.getCategory() == ActionCategory.SPACE && type != ActionType.SPACE_LAUNCH)
                .allMatch(built::contains);
    }

    @Override
    @Transactional
    public void launch(UUID playerId) {
        PlayerEntity player = playerRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player not found: " + playerId));
        GameEntity game = gameRepository.findById(player.getGameId())
                .orElseThrow(() -> new NotFoundException("Game not found: " + player.getGameId()));
        if (game.getStatus() != GameStatus.RUNNING) {
            throw new BadRequestException("The game is not running");
        }
        game.setStatus(GameStatus.ENDED);
        game.setWinnerPlayerId(playerId);
        gameRepository.save(game);
        newsService.record(game.getId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, playerId, null,
                "%s launched its colony ship to Mars and wins the game!".formatted(player.getNation()),
                game.getGameTime());
    }

    /** How many parts a ship has (the launch is not one). */
    static long partCount() {
        return Arrays.stream(ActionType.values())
                .filter(type -> type.getCategory() == ActionCategory.SPACE && type != ActionType.SPACE_LAUNCH)
                .count();
    }

    /** The parts a player has built, for their own eyes only. */
    @Transactional(readOnly = true)
    public List<ActionType> parts(UUID playerId) {
        return repository.findByPlayerId(playerId).stream().map(PlayerSpacePartEntity::getPart).toList();
    }

    private Instant gameTime(PlayerEntity player) {
        return gameRepository.findById(player.getGameId()).map(GameEntity::getGameTime).orElse(Instant.now());
    }
}
