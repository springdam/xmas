package com.xmas.game.engine.space;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerSpacePartEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerSpacePartRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JpaSpaceGatewayTest {

    private final PlayerSpacePartRepository parts = mock(PlayerSpacePartRepository.class);
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final GameRepository games = mock(GameRepository.class);
    private final NewsService news = mock(NewsService.class);
    private final JpaSpaceGateway gateway = new JpaSpaceGateway(parts, players, games, news);

    private final UUID gameId = UUID.randomUUID();
    private final PlayerEntity player = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).nation(Nation.IRAN).build();

    @BeforeEach
    void setUp() {
        when(players.findById(player.getId())).thenReturn(Optional.of(player));
        when(games.findById(gameId)).thenReturn(Optional.of(GameEntity.builder().id(gameId).build()));
        when(parts.findByPlayerId(player.getId())).thenReturn(Collections.nCopies(4, new PlayerSpacePartEntity()));
    }

    @Test
    void aMilestonePartIsAnnouncedToTheWholeWorldWithoutSayingWho() {
        gateway.addPart(player.getId(), ActionType.SPACE_COMMAND_MODULE);

        verify(news).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.PUBLIC), isNull(), isNull(),
                eq("SPACE RACE: A nation has completed the command module of its Mars ship. 4 of 10 parts built."), any());
    }

    @Test
    void anOrdinaryPartStaysSecret() {
        gateway.addPart(player.getId(), ActionType.SPACE_ENGINES);

        verify(news).record(eq(gameId), any(), eq(NewsVisibility.ACTOR_ONLY), eq(player.getId()), any(),
                eq("Your engineers completed the engines for the Mars mission."), any());
        verify(news, never()).record(any(), any(), eq(NewsVisibility.PUBLIC), any(), any(), any(), any());
    }
}
