package com.xmas.game.engine.score;

import com.xmas.game.engine.config.ScoreProperties;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who brought a fallen nation down, for the leaderboard's defeat bonus ({@code game.score.defeat-bonus}). An assassin
 * gets the credit outright. When the people topple their leader, the rival that dealt the last damaging blow within
 * {@code game.score.defeat-credit-ticks} (10 minutes) gets it; if nobody did, the leader fell on their own.
 */
@Service
@RequiredArgsConstructor
public class DefeatCreditService {

    private final PlayerRepository playerRepository;
    private final NewsService newsService;
    private final ScoreProperties properties;

    /**
     * Credits {@code fallen}'s defeat: to {@code killerId} if the leader was killed, else to its recent last attacker.
     * Returns the nation credited, if any.
     */
    @Transactional
    public Optional<PlayerEntity> credit(GameEntity game, PlayerEntity fallen, UUID killerId) {
        UUID creditedId = killerId != null ? killerId : recentAttacker(game, fallen);
        if (creditedId == null || creditedId.equals(fallen.getId())) {
            return Optional.empty();
        }
        Optional<PlayerEntity> victor = playerRepository.findById(creditedId);
        victor.ifPresent(player -> {
            player.setDefeats(player.getDefeats() + 1);
            playerRepository.save(player);
            if (killerId == null) {
                // An assassination's own headline already names the killer; an uprising's doesn't.
                newsService.record(game.getId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, player.getId(),
                        fallen.getId(), "%s gets the credit for bringing down %s.".formatted(
                                player.getNation(), fallen.getNation()), game.getGameTime());
            }
        });
        return victor;
    }

    /** The rival that dealt {@code fallen} its last damaging blow, if that was recent enough to count. */
    UUID recentAttacker(GameEntity game, PlayerEntity fallen) {
        if (fallen.getLastAttackerId() == null || fallen.getLastAttackedTick() == null) {
            return null;
        }
        long since = game.getCurrentTick() - fallen.getLastAttackedTick();
        return since <= properties.getDefeatCreditTicks() ? fallen.getLastAttackerId() : null;
    }
}
