package com.xmas.game.engine.observer;

import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.ForbiddenException;
import com.xmas.game.engine.entity.GameObserverEntity;
import com.xmas.game.engine.repository.GameObserverRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.service.GameService;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Observers watch a game on a big screen and take no part in it. They see only what is public, so a screen in the
 * room gives no player an edge. Watching is open in the lobby and while the game runs; a player of the game cannot
 * also watch it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ObserverService {

    private final GameObserverRepository repository;
    private final PlayerRepository playerRepository;
    private final GameService gameService;

    /** Starts watching (or keeps watching: calling it twice is harmless). */
    @Transactional
    public GameObserverEntity watch(UUID gameId, UUID accountId) {
        gameService.getGame(gameId);   // 404 for an unknown game
        if (playerRepository.existsByGameIdAndAccountId(gameId, accountId)) {
            throw new BadRequestException("You play in this game, so you cannot also watch it");
        }
        return repository.findByGameIdAndAccountId(gameId, accountId).orElseGet(() -> {
            log.info("Account {} now watches game {}", accountId, gameId);
            return repository.save(GameObserverEntity.builder()
                    .id(UUID.randomUUID())
                    .gameId(gameId)
                    .accountId(accountId)
                    .joinedAt(Instant.now())
                    .build());
        });
    }

    @Transactional
    public void stopWatching(UUID gameId, UUID accountId) {
        repository.findByGameIdAndAccountId(gameId, accountId).ifPresent(repository::delete);
    }

    @Transactional(readOnly = true)
    public boolean isWatching(UUID gameId, UUID accountId) {
        return repository.existsByGameIdAndAccountId(gameId, accountId);
    }

    /** Throws 403 unless this account watches this game. */
    @Transactional(readOnly = true)
    public void requireObserver(UUID gameId, UUID accountId) {
        if (!isWatching(gameId, accountId)) {
            throw new ForbiddenException("You are not watching this game");
        }
    }

    /** The games this account watches. */
    @Transactional(readOnly = true)
    public Set<UUID> watchedGames(UUID accountId) {
        return repository.findByAccountId(accountId).stream()
                .map(GameObserverEntity::getGameId)
                .collect(Collectors.toSet());
    }
}
