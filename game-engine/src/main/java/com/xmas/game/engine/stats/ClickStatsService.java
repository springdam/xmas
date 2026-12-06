package com.xmas.game.engine.stats;

import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Party statistics, just for fun: how many times each player clicked or tapped the game screen (whether it did
 * anything or not), and how many actions they actually took. The players' screens count and report them every few
 * seconds. They change nothing in the game; they are shown on the big screen and at the end.
 */
@Service
@RequiredArgsConstructor
public class ClickStatsService {

    /** Most clicks one report may add (a screen reports about every 5 seconds). */
    static final int MAX_CLICKS_PER_REPORT = 200;
    /** Most actions one report may add. */
    static final int MAX_ACTIONS_PER_REPORT = 50;
    /** Click counts the world news remarks on. */
    static final List<Long> CLICK_MILESTONES = List.of(1_000L, 5_000L, 10_000L, 25_000L, 50_000L, 100_000L);

    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final NewsService newsService;

    /** Adds what a player's screen counted since its last report. */
    @Transactional
    public PlayerEntity report(UUID playerId, int clicks, int actions) {
        PlayerEntity player = playerRepository.findById(playerId)
                .orElseThrow(() -> new BadRequestException("No such player"));
        GameEntity game = gameRepository.findById(player.getGameId())
                .orElseThrow(() -> new BadRequestException("No such game"));
        if (game.getStatus() == GameStatus.ENDED || player.isAdmin()) {
            return player;   // the final numbers stand; the game master is not in the running
        }
        long before = player.getClicks();
        player.setClicks(before + clamp(clicks, MAX_CLICKS_PER_REPORT));
        player.setActionsTaken(player.getActionsTaken() + clamp(actions, MAX_ACTIONS_PER_REPORT));
        playerRepository.save(player);
        for (long milestone : CLICK_MILESTONES) {
            if (before < milestone && player.getClicks() >= milestone) {
                newsService.record(game.getId(), NewsType.WORLD, NewsVisibility.PUBLIC, playerId, null,
                        String.format(java.util.Locale.ENGLISH, "%s passes %,d clicks. Is everything all right over there?",
                                nationName(player), milestone), game.getGameTime());
            }
        }
        return player;
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(value, max));
    }

    private static String nationName(PlayerEntity player) {
        return player.getNation() == null ? "A nation" : player.getNation().name().replace('_', ' ');
    }
}
