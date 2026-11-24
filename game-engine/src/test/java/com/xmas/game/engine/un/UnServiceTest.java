package com.xmas.game.engine.un;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.common.domain.Nation;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.config.UnProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.UnProposalStatus;
import com.xmas.game.engine.domain.UnResolutionType;
import com.xmas.game.engine.domain.UnVoteChoice;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.UnProposalEntity;
import com.xmas.game.engine.entity.UnVoteEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.UnProposalRepository;
import com.xmas.game.engine.repository.UnVoteRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UnServiceTest {

    private final UUID gameId = UUID.randomUUID();
    private final Map<UUID, UnProposalEntity> proposals = new LinkedHashMap<>();
    private final Map<UUID, UnVoteEntity> votes = new LinkedHashMap<>();
    private final Map<UUID, PlayerEntity> players = new LinkedHashMap<>();
    private final NewsService newsService = mock(NewsService.class);
    private final UnProperties properties = new UnProperties();

    private GameEntity game;
    private PlayerEntity usa;
    private PlayerEntity denmark;
    private PlayerEntity iran;
    private PlayerEntity india;
    private UnService service;

    @BeforeEach
    void setUp() {
        game = GameEntity.builder().id(gameId).status(GameStatus.RUNNING).currentTick(100)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).build();
        usa = nation(Nation.USA);
        denmark = nation(Nation.DENMARK);
        iran = nation(Nation.IRAN);
        india = nation(Nation.INDIA);
        PlayerEntity admin = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).admin(true).build();
        players.put(admin.getId(), admin);

        GameRepository gameRepository = mock(GameRepository.class);
        when(gameRepository.findById(gameId)).thenAnswer(i -> Optional.of(game));
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        when(playerRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(players.get(i.<UUID>getArgument(0))));
        when(playerRepository.findByGameId(gameId)).thenAnswer(i -> new ArrayList<>(players.values()));
        when(playerRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        UnProposalRepository proposalRepository = mock(UnProposalRepository.class);
        when(proposalRepository.save(any())).thenAnswer(i -> {
            UnProposalEntity p = i.getArgument(0);
            proposals.put(p.getId(), p);
            return p;
        });
        when(proposalRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(proposals.get(i.<UUID>getArgument(0))));
        when(proposalRepository.findByGameIdAndStatus(eq(gameId), any())).thenAnswer(i -> proposals.values().stream()
                .filter(p -> p.getStatus() == i.getArgument(1)).toList());
        when(proposalRepository.findByGameIdOrderByOpenedTickDesc(gameId)).thenAnswer(i -> newestFirst(
                proposals.values().stream().toList()));
        when(proposalRepository.findByProposerPlayerIdOrderByOpenedTickDesc(any())).thenAnswer(i -> newestFirst(
                proposals.values().stream().filter(p -> p.getProposerPlayerId().equals(i.getArgument(0))).toList()));

        UnVoteRepository voteRepository = mock(UnVoteRepository.class);
        when(voteRepository.save(any())).thenAnswer(i -> {
            UnVoteEntity v = i.getArgument(0);
            votes.put(v.getId(), v);
            return v;
        });
        when(voteRepository.findByProposalId(any())).thenAnswer(i -> votes.values().stream()
                .filter(v -> v.getProposalId().equals(i.getArgument(0))).toList());
        when(voteRepository.findByProposalIdIn(anyCollection())).thenAnswer(i -> votes.values().stream()
                .filter(v -> i.<Collection<UUID>>getArgument(0).contains(v.getProposalId())).toList());
        when(voteRepository.findByProposalIdAndPlayerId(any(), any())).thenAnswer(i -> votes.values().stream()
                .filter(v -> v.getProposalId().equals(i.getArgument(0)) && v.getPlayerId().equals(i.getArgument(1)))
                .findFirst());

        service = new UnService(proposalRepository, voteRepository, playerRepository, gameRepository,
                properties, newsService);
    }

    @Test
    void filingAProposalCostsTheFeeAndOpensATenMinuteVote() {
        UnProposalEntity proposal = service.propose(gameId, denmark.getId(), UnResolutionType.ECONOMIC_SANCTIONS,
                iran.getId()).proposal();

        assertThat(denmark.getCash()).isEqualTo(100_000 - 10_000);
        assertThat(proposal.getStatus()).isEqualTo(UnProposalStatus.OPEN);
        assertThat(proposal.getClosesTick()).isEqualTo(220);
        verify(newsService).record(eq(gameId), eq(NewsType.UN), eq(NewsVisibility.PUBLIC), eq(denmark.getId()),
                eq(iran.getId()), eq("DENMARK calls a UN vote on Economic Sanctions against IRAN. "
                        + "Nations have 10 minutes to vote."), any());
    }

    @Test
    void proposalsMustNameAnotherStandingNationAndOnlyOneAtATime() {
        assertThatThrownBy(() -> service.propose(gameId, iran.getId(), UnResolutionType.CONDEMNATION, iran.getId()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("against yourself");
        assertThatThrownBy(() -> service.propose(gameId, iran.getId(), UnResolutionType.CONDEMNATION, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("must name a nation");
        assertThatThrownBy(() -> service.propose(gameId, iran.getId(), UnResolutionType.GLOBAL_CEASEFIRE, usa.getId()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("cannot name one");

        service.propose(gameId, iran.getId(), UnResolutionType.CONDEMNATION, usa.getId());
        assertThatThrownBy(() -> service.propose(gameId, iran.getId(), UnResolutionType.GLOBAL_CEASEFIRE, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already have a proposal");
        assertThatThrownBy(() -> service.propose(gameId, india.getId(), UnResolutionType.CONDEMNATION, usa.getId()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already before the UN");
    }

    @Test
    void theUnOnlySitsWhileTheGameRuns() {
        game.setStatus(GameStatus.PAUSED);

        assertThatThrownBy(() -> service.propose(gameId, iran.getId(), UnResolutionType.GLOBAL_CEASEFIRE, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("only sits while the game is running");
    }

    @Test
    void aMajorityWithQuorumPassesSanctionsThatCutIncomeUntilTheyExpire() {
        UUID id = service.propose(gameId, denmark.getId(), UnResolutionType.ECONOMIC_SANCTIONS, iran.getId())
                .proposal().getId();
        service.vote(id, denmark.getId(), UnVoteChoice.YES);
        service.vote(id, india.getId(), UnVoteChoice.YES);
        service.vote(id, iran.getId(), UnVoteChoice.NO);

        game.setCurrentTick(220);
        service.onTick(game);

        assertThat(proposals.get(id).getStatus()).isEqualTo(UnProposalStatus.PASSED);
        assertThat(proposals.get(id).getEffectiveUntilTick()).isEqualTo(220 + 360);
        assertThat(service.incomeFactor(game, iran.getId())).isEqualTo(0.7);
        assertThat(service.incomeFactor(game, india.getId())).isEqualTo(1.0);
        verify(newsService).record(any(), eq(NewsType.UN), any(), any(), any(),
                eq("The UN adopts Economic Sanctions against IRAN (2 for, 1 against). "
                        + "IRAN's income is cut by 30% for 30 minutes."), any());

        game.setCurrentTick(580);
        assertThat(service.incomeFactor(game, iran.getId())).isEqualTo(1.0);
    }

    @Test
    void aVoteWithoutQuorumOrWithoutAMajorityFails() {
        UUID quiet = service.propose(gameId, denmark.getId(), UnResolutionType.CONDEMNATION, iran.getId())
                .proposal().getId();
        service.vote(quiet, denmark.getId(), UnVoteChoice.YES);   // 1 of 4 voted; quorum is 2
        UUID tied = service.propose(gameId, india.getId(), UnResolutionType.GLOBAL_CEASEFIRE, null)
                .proposal().getId();
        service.vote(tied, india.getId(), UnVoteChoice.YES);
        service.vote(tied, usa.getId(), UnVoteChoice.NO);

        game.setCurrentTick(220);
        service.onTick(game);

        assertThat(proposals.get(quiet).getStatus()).isEqualTo(UnProposalStatus.FAILED);
        assertThat(proposals.get(tied).getStatus()).isEqualTo(UnProposalStatus.FAILED);
        assertThat(iran.getPopularity()).isEqualTo(50);
        assertThat(service.ceasefireUntil(game)).isEmpty();
    }

    @Test
    void theVoteClosesEarlyOnceEveryNationHasVoted() {
        UUID id = service.propose(gameId, denmark.getId(), UnResolutionType.CONDEMNATION, iran.getId())
                .proposal().getId();
        service.vote(id, denmark.getId(), UnVoteChoice.YES);
        service.vote(id, usa.getId(), UnVoteChoice.YES);
        service.vote(id, india.getId(), UnVoteChoice.ABSTAIN);
        service.vote(id, iran.getId(), UnVoteChoice.NO);

        assertThat(proposals.get(id).getStatus()).isEqualTo(UnProposalStatus.PASSED);
        assertThat(proposals.get(id).getClosedTick()).isEqualTo(100);
        assertThat(iran.getPopularity()).isEqualTo(35);
        assertThat(proposals.get(id).inForce(100)).isFalse();   // a condemnation is a one-off
    }

    @Test
    void nationsMayChangeTheirVoteUntilItCloses() {
        UUID id = service.propose(gameId, denmark.getId(), UnResolutionType.GLOBAL_CEASEFIRE, null)
                .proposal().getId();
        service.vote(id, india.getId(), UnVoteChoice.NO);
        service.vote(id, india.getId(), UnVoteChoice.YES);

        assertThat(service.overview(gameId, india.getId()).proposals().getFirst().votes())
                .singleElement().extracting(UnVoteEntity::getChoice).isEqualTo(UnVoteChoice.YES);
    }

    @Test
    void aPermanentMemberVetoKillsTheProposalAtAPopularityCost() {
        UUID id = service.propose(gameId, denmark.getId(), UnResolutionType.ECONOMIC_SANCTIONS, usa.getId())
                .proposal().getId();

        assertThatThrownBy(() -> service.vote(id, india.getId(), UnVoteChoice.VETO))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Only the permanent members");

        service.vote(id, usa.getId(), UnVoteChoice.VETO);

        UnProposalEntity proposal = proposals.get(id);
        assertThat(proposal.getStatus()).isEqualTo(UnProposalStatus.VETOED);
        assertThat(proposal.getVetoedByPlayerId()).isEqualTo(usa.getId());
        assertThat(usa.getPopularity()).isEqualTo(45);
        assertThatThrownBy(() -> service.vote(id, india.getId(), UnVoteChoice.YES))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("has closed");
        verify(newsService).record(any(), eq(NewsType.UN), any(), eq(usa.getId()), eq(usa.getId()),
                eq("USA vetoes Economic Sanctions against USA at the UN. World opinion sours on USA."), any());
    }

    @Test
    void theOverviewListsVetoPowersAndTheProposersCooldown() {
        UUID id = service.propose(gameId, denmark.getId(), UnResolutionType.GLOBAL_CEASEFIRE, null)
                .proposal().getId();
        service.vote(id, usa.getId(), UnVoteChoice.VETO);

        UnService.Overview overview = service.overview(gameId, denmark.getId());

        assertThat(overview.vetoPlayerIds()).containsExactly(usa.getId());
        assertThat(overview.quorum()).isEqualTo(2);
        assertThat(overview.nextProposalTick()).isEqualTo(160);
        assertThatThrownBy(() -> service.propose(gameId, denmark.getId(), UnResolutionType.GLOBAL_CEASEFIRE, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("next proposal in 5 minutes");
    }

    @Test
    void aCeasefireForbidsStrikesButNotOtherActions() {
        UUID id = service.propose(gameId, denmark.getId(), UnResolutionType.GLOBAL_CEASEFIRE, null)
                .proposal().getId();
        for (PlayerEntity nation : List.of(denmark, usa, india, iran)) {
            service.vote(id, nation.getId(), UnVoteChoice.YES);
        }
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        when(playerRepository.findById(usa.getId())).thenReturn(Optional.of(usa));
        GameRepository gameRepository = mock(GameRepository.class);
        when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
        JpaUnRestrictionGateway gateway = new JpaUnRestrictionGateway(service, playerRepository, gameRepository);

        game.setCurrentTick(130);
        assertThatThrownBy(() -> gateway.assertAllowed(usa.getId(), ActionType.ATTACK))
                .isInstanceOf(BadRequestException.class).hasMessage("Forbidden by the UN Global Ceasefire (7:30 left)");
        gateway.assertAllowed(usa.getId(), ActionType.BUILD_FARM);

        game.setCurrentTick(220);
        gateway.assertAllowed(usa.getId(), ActionType.SPECIAL_WEAPON_ATTACK);
    }

    private PlayerEntity nation(Nation nation) {
        PlayerEntity player = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).nation(nation)
                .cash(100_000).popularity(50).build();
        players.put(player.getId(), player);
        return player;
    }

    private static List<UnProposalEntity> newestFirst(List<UnProposalEntity> list) {
        return list.stream().sorted(Comparator.comparingLong(UnProposalEntity::getOpenedTick).reversed()).toList();
    }
}
