package com.xmas.game.engine.state;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.engine.config.GameClockProperties;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JpaPendingActionQueueTest {

    private final PlayerRepository players = mock(PlayerRepository.class);
    private final GameRepository games = mock(GameRepository.class);
    private final JpaPendingActionQueue queue = new JpaPendingActionQueue(mock(PendingActionRepository.class),
            players, games, new GameClockProperties());

    private UUID playerInGameTicking(long tickMillis) {
        GameEntity game = GameEntity.builder().id(UUID.randomUUID()).tickDurationMillis(tickMillis).build();
        PlayerEntity player = PlayerEntity.builder().id(UUID.randomUUID()).gameId(game.getId()).build();
        when(players.findById(player.getId())).thenReturn(Optional.of(player));
        when(games.findById(game.getId())).thenReturn(Optional.of(game));
        return player.getId();
    }

    @Test
    void buildTimesFollowTheGamesTickSpeed() {
        assertThat(queue.scaledDuration(playerInGameTicking(5000), 60_000)).isEqualTo(60_000);   // normal speed
        assertThat(queue.scaledDuration(playerInGameTicking(1500), 60_000)).isEqualTo(18_000);   // 3.3x faster
        assertThat(queue.scaledDuration(playerInGameTicking(10_000), 60_000)).isEqualTo(120_000); // half speed
        assertThat(queue.scaledDuration(UUID.randomUUID(), 60_000)).isEqualTo(60_000);           // unknown player
    }
}
