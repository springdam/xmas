package com.xmas.game.engine.observer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.ForbiddenException;
import com.xmas.game.engine.entity.GameObserverEntity;
import com.xmas.game.engine.repository.GameObserverRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.service.GameService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ObserverServiceTest {

    private final UUID gameId = UUID.randomUUID();
    private final UUID me = UUID.randomUUID();
    private final GameObserverRepository repository = mock(GameObserverRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final ObserverService service = new ObserverService(repository, playerRepository, mock(GameService.class));

    @Test
    void anyoneNotPlayingMayWatch() {
        when(repository.findByGameIdAndAccountId(gameId, me)).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));

        GameObserverEntity watching = service.watch(gameId, me);

        assertThat(watching.getGameId()).isEqualTo(gameId);
        assertThat(watching.getAccountId()).isEqualTo(me);
    }

    @Test
    void watchingTwiceKeepsTheOneSeat() {
        GameObserverEntity existing = GameObserverEntity.builder().id(UUID.randomUUID()).gameId(gameId).accountId(me).build();
        when(repository.findByGameIdAndAccountId(gameId, me)).thenReturn(Optional.of(existing));

        assertThat(service.watch(gameId, me)).isSameAs(existing);
        verify(repository, never()).save(any());
    }

    @Test
    void aPlayerCannotAlsoWatchTheirOwnGame() {
        when(playerRepository.existsByGameIdAndAccountId(gameId, me)).thenReturn(true);

        assertThatThrownBy(() -> service.watch(gameId, me)).isInstanceOf(BadRequestException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void onlyObserversGetTheObserverView() {
        when(repository.existsByGameIdAndAccountId(gameId, me)).thenReturn(false);
        assertThatThrownBy(() -> service.requireObserver(gameId, me)).isInstanceOf(ForbiddenException.class);

        when(repository.existsByGameIdAndAccountId(gameId, me)).thenReturn(true);
        service.requireObserver(gameId, me);
    }
}
