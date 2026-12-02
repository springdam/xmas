package com.xmas.game.engine.specialweapon;

import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.config.SpecialWeaponProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.un.UnService;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * A fallen nation's last stand. When a nation with a nuclear submarine falls, the sub slips away: for
 * {@code game.special-weapons.last-stand-millis} (counted in game ticks, so a pause stops the clock and game speed
 * scales it) it may still launch up to {@code last-stand-warheads} of the nation's fission or fusion warheads at
 * anyone, as a regular strike. Then its food runs out.
 */
@Service
@RequiredArgsConstructor
public class LastStandService {

    private final PlayerRepository playerRepository;
    private final PlayerMilitaryRepository militaryRepository;
    private final GameRepository gameRepository;
    private final SpecialWeaponProperties properties;
    private final GameClockProperties clockProperties;
    private final NewsService newsService;

    /** The window's length in ticks. */
    long windowTicks() {
        return Math.max(1, Math.ceilDiv(properties.getLastStandMillis(), Math.max(1, clockProperties.getNormalTickMillis())));
    }

    /**
     * Call as the nation falls (the caller saves the player): a submarine at sea opens the last-stand window, and
     * only the fallen leader hears of it. Without a sub nothing changes.
     */
    public void onDefeat(GameEntity game, PlayerEntity player) {
        int subs = militaryRepository.findById(player.getId()).map(PlayerMilitaryEntity::getNuclearSubs).orElse(0);
        if (subs <= 0 || properties.getLastStandWarheads() <= 0) {
            return;
        }
        long ticks = windowTicks();
        player.setLastStandUntilTick(game.getCurrentTick() + ticks);
        player.setLastStandWarheadsUsed(0);
        newsService.record(game.getId(), NewsType.ATTACK, NewsVisibility.ACTOR_ONLY, player.getId(), null,
                ("Your nuclear submarine slipped away as the government fell. It can still launch up to %d of your "
                        + "warheads at anyone in the next %s, before its food runs out.")
                        .formatted(properties.getLastStandWarheads(), UnService.duration(game, ticks)),
                game.getGameTime());
    }

    /** Whether the player's sub is still at sea: fallen, with the window open (paused or not). */
    public boolean atSea(GameEntity game, PlayerEntity player) {
        return player.isEliminated() && player.getLastStandUntilTick() != null
                && game.getCurrentTick() < player.getLastStandUntilTick()
                && game.getStatus() != GameStatus.ENDED;
    }

    /** Warheads the sub may launch right now: none unless it is at sea and the game runs. */
    public int warheadsLeft(PlayerEntity player) {
        Optional<GameEntity> game = gameRepository.findById(player.getGameId());
        if (game.isEmpty() || game.get().getStatus() != GameStatus.RUNNING || !atSea(game.get(), player)) {
            return 0;
        }
        return remaining(player);
    }

    /** Warheads left of the cap, whether or not the window is open. */
    public int remaining(PlayerEntity player) {
        return Math.max(0, properties.getLastStandWarheads() - player.getLastStandWarheadsUsed());
    }

    /** Real time until the food runs out (it stands still while the game is paused). */
    public long millisLeft(GameEntity game, PlayerEntity player) {
        return Math.max(0, player.getLastStandUntilTick() - game.getCurrentTick()) * game.getTickDurationMillis();
    }

    /** Counts warheads the sub has just launched against the cap. */
    public void use(PlayerEntity player, int warheads) {
        player.setLastStandWarheadsUsed(player.getLastStandWarheadsUsed() + warheads);
        playerRepository.save(player);
    }
}
