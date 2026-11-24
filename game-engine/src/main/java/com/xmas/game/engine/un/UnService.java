package com.xmas.game.engine.un;

import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.config.UnProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.Popularity;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The United Nations. Any standing nation may put a resolution to the vote; every standing nation
 * votes (and may change its mind) until the vote closes, and a permanent member can veto it outright.
 * A proposal passes with more yes than no votes once enough nations have voted. Everything is public.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UnService {

    /** Closed proposals kept in the overview, after the open ones. */
    private static final int CLOSED_SHOWN = 20;

    private final UnProposalRepository proposalRepository;
    private final UnVoteRepository voteRepository;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final UnProperties properties;
    private final NewsService newsService;

    public record TypeInfo(UnResolutionType type, String description, long durationTicks) {
    }

    public record ProposalView(UnProposalEntity proposal, List<UnVoteEntity> votes) {
    }

    public record Overview(long currentTick, List<ProposalView> proposals, List<UUID> vetoPlayerIds,
                           long filingFee, int quorum, Long nextProposalTick) {
    }

    public List<TypeInfo> resolutionTypes() {
        return Arrays.stream(UnResolutionType.values())
                .map(type -> new TypeInfo(type, describe(type), durationTicks(type)))
                .toList();
    }

    @Transactional
    public ProposalView propose(UUID gameId, UUID proposerId, UnResolutionType type, UUID targetId) {
        GameEntity game = sitting(gameId);
        PlayerEntity proposer = member(proposerId, game, "propose resolutions");
        PlayerEntity target = null;
        if (type.isTargeted()) {
            if (targetId == null) {
                throw new BadRequestException(type.getLabel() + " must name a nation");
            }
            target = playerRepository.findById(targetId)
                    .filter(p -> p.getGameId().equals(gameId) && !p.isAdmin() && !p.isEliminated())
                    .orElseThrow(() -> new BadRequestException("The target must be a standing nation in this game"));
            if (target.getId().equals(proposerId)) {
                throw new BadRequestException("You cannot bring a resolution against yourself");
            }
        } else if (targetId != null) {
            throw new BadRequestException(type.getLabel() + " applies to every nation and cannot name one");
        }

        List<UnProposalEntity> open = proposalRepository.findByGameIdAndStatus(gameId, UnProposalStatus.OPEN);
        if (open.size() >= properties.getMaxOpenProposals()) {
            throw new BadRequestException("The UN already has %d proposals on the floor; wait for a vote to close"
                    .formatted(open.size()));
        }
        if (open.stream().anyMatch(p -> sameResolution(p, type, targetId))) {
            throw new BadRequestException("That resolution is already before the UN");
        }
        if (proposalRepository.findByGameIdAndStatus(gameId, UnProposalStatus.PASSED).stream()
                .anyMatch(p -> sameResolution(p, type, targetId) && p.inForce(game.getCurrentTick()))) {
            throw new BadRequestException("That resolution is already in force");
        }
        if (open.stream().anyMatch(p -> p.getProposerPlayerId().equals(proposerId))) {
            throw new BadRequestException("You already have a proposal before the UN");
        }
        Long nextTick = nextProposalTick(proposerId, game.getCurrentTick());
        if (nextTick != null) {
            throw new BadRequestException("You may file your next proposal in %s"
                    .formatted(duration(game, nextTick - game.getCurrentTick())));
        }
        if (proposer.getCash() < properties.getFilingFee()) {
            throw new BadRequestException("Insufficient funds: filing a proposal costs $" + properties.getFilingFee());
        }
        proposer.setCash(proposer.getCash() - properties.getFilingFee());
        playerRepository.save(proposer);

        UnProposalEntity proposal = proposalRepository.save(UnProposalEntity.builder()
                .id(UUID.randomUUID())
                .gameId(gameId)
                .proposerPlayerId(proposerId)
                .type(type)
                .targetPlayerId(targetId)
                .status(UnProposalStatus.OPEN)
                .openedTick(game.getCurrentTick())
                .closesTick(game.getCurrentTick() + properties.getVotingTicks())
                .build());
        newsService.record(gameId, NewsType.UN, NewsVisibility.PUBLIC, proposerId, targetId,
                "%s calls a UN vote on %s. Nations have %s to vote.".formatted(proposer.getNation(),
                        title(proposal, target), duration(game, properties.getVotingTicks())),
                game.getGameTime());
        log.info("UN proposal {} ({}) filed by {} in game {}", proposal.getId(), type, proposerId, gameId);
        return new ProposalView(proposal, List.of());
    }

    @Transactional
    public ProposalView vote(UUID proposalId, UUID voterId, UnVoteChoice choice) {
        UnProposalEntity proposal = proposal(proposalId);
        GameEntity game = sitting(proposal.getGameId());
        PlayerEntity voter = member(voterId, game, "vote");
        if (proposal.getStatus() != UnProposalStatus.OPEN) {
            throw new BadRequestException("Voting on this proposal has closed");
        }
        if (choice == UnVoteChoice.VETO) {
            veto(game, proposal, voter);
            return new ProposalView(proposal, voteRepository.findByProposalId(proposalId));
        }
        UnVoteEntity vote = voteRepository.findByProposalIdAndPlayerId(proposalId, voterId)
                .orElseGet(() -> UnVoteEntity.builder().id(UUID.randomUUID())
                        .proposalId(proposalId).playerId(voterId).build());
        vote.setChoice(choice);
        voteRepository.save(vote);

        // Once every standing nation has had its say there is nothing left to wait for.
        List<UnVoteEntity> votes = voteRepository.findByProposalId(proposalId);
        Set<UUID> standing = standingIds(game.getId());
        if (votes.stream().map(UnVoteEntity::getPlayerId).collect(Collectors.toSet()).containsAll(standing)) {
            close(game, proposal, votes);
        }
        return new ProposalView(proposal, votes);
    }

    @Transactional(readOnly = true)
    public Overview overview(UUID gameId, UUID viewerId) {
        GameEntity game = game(gameId);
        List<UnProposalEntity> all = proposalRepository.findByGameIdOrderByOpenedTickDesc(gameId);
        List<UnProposalEntity> shown = new ArrayList<>(all.stream()
                .filter(p -> p.getStatus() == UnProposalStatus.OPEN).toList());
        all.stream().filter(p -> p.getStatus() != UnProposalStatus.OPEN).limit(CLOSED_SHOWN).forEach(shown::add);
        Map<UUID, List<UnVoteEntity>> votes = voteRepository
                .findByProposalIdIn(shown.stream().map(UnProposalEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(UnVoteEntity::getProposalId));
        List<PlayerEntity> standing = standing(gameId);
        return new Overview(
                game.getCurrentTick(),
                shown.stream().map(p -> new ProposalView(p, votes.getOrDefault(p.getId(), List.of()))).toList(),
                standing.stream().filter(this::holdsVeto).map(PlayerEntity::getId).toList(),
                properties.getFilingFee(),
                quorum(standing.size()),
                nextProposalTick(viewerId, game.getCurrentTick()));
    }

    /** The game a proposal belongs to. */
    @Transactional(readOnly = true)
    public UUID gameIdOf(UUID proposalId) {
        return proposal(proposalId).getGameId();
    }

    /** Closes every vote that has run its time. Called on each tick of a running game. */
    @Transactional
    public void onTick(GameEntity game) {
        for (UnProposalEntity proposal : proposalRepository.findByGameIdAndStatus(game.getId(), UnProposalStatus.OPEN)) {
            if (proposal.getClosesTick() <= game.getCurrentTick()) {
                close(game, proposal, voteRepository.findByProposalId(proposal.getId()));
            }
        }
    }

    /** Income multiplier for a nation under sanctions (1.0 otherwise). */
    @Transactional(readOnly = true)
    public double incomeFactor(GameEntity game, UUID playerId) {
        return inForce(game, UnResolutionType.ECONOMIC_SANCTIONS)
                .anyMatch(p -> playerId.equals(p.getTargetPlayerId()))
                ? properties.getSanctionsIncomeFactor()
                : 1.0;
    }

    /** The tick a global ceasefire runs until, if one is in force. */
    @Transactional(readOnly = true)
    public Optional<Long> ceasefireUntil(GameEntity game) {
        return inForce(game, UnResolutionType.GLOBAL_CEASEFIRE)
                .map(UnProposalEntity::getEffectiveUntilTick)
                .max(Comparator.naturalOrder());
    }

    /** "4:12" - how long a number of ticks lasts in this game. */
    public static String duration(GameEntity game, long ticks) {
        long seconds = Math.max(0, ticks) * game.getTickDurationMillis() / 1000;
        return seconds >= 60 && seconds % 60 == 0
                ? (seconds / 60) + (seconds == 60 ? " minute" : " minutes")
                : "%d:%02d".formatted(seconds / 60, seconds % 60);
    }

    private void veto(GameEntity game, UnProposalEntity proposal, PlayerEntity voter) {
        if (!holdsVeto(voter)) {
            throw new BadRequestException("Only the permanent members (%s) can veto".formatted(
                    properties.getVetoNations().stream().map(Enum::name).collect(Collectors.joining(", "))));
        }
        UnVoteEntity vote = voteRepository.findByProposalIdAndPlayerId(proposal.getId(), voter.getId())
                .orElseGet(() -> UnVoteEntity.builder().id(UUID.randomUUID())
                        .proposalId(proposal.getId()).playerId(voter.getId()).build());
        vote.setChoice(UnVoteChoice.VETO);
        voteRepository.save(vote);
        proposal.setStatus(UnProposalStatus.VETOED);
        proposal.setClosedTick(game.getCurrentTick());
        proposal.setVetoedByPlayerId(voter.getId());
        proposalRepository.save(proposal);
        voter.setPopularity(Popularity.clamp(voter.getPopularity() - properties.getVetoPopularityCost()));
        playerRepository.save(voter);
        newsService.record(game.getId(), NewsType.UN, NewsVisibility.PUBLIC, voter.getId(), proposal.getTargetPlayerId(),
                "%s vetoes %s at the UN. World opinion sours on %s.".formatted(voter.getNation(),
                        title(proposal, target(proposal)), voter.getNation()),
                game.getGameTime());
    }

    private void close(GameEntity game, UnProposalEntity proposal, List<UnVoteEntity> votes) {
        long tick = game.getCurrentTick();
        proposal.setClosedTick(tick);
        PlayerEntity target = target(proposal);
        if (target != null && target.isEliminated()) {
            proposal.setStatus(UnProposalStatus.FAILED);
            proposalRepository.save(proposal);
            newsService.record(game.getId(), NewsType.UN, NewsVisibility.PUBLIC, null, target.getId(),
                    "The UN drops %s: that government has already fallen.".formatted(title(proposal, target)),
                    game.getGameTime());
            return;
        }
        Set<UUID> standing = standingIds(game.getId());
        Map<UnVoteChoice, Long> tally = votes.stream()
                .filter(v -> standing.contains(v.getPlayerId()))
                .collect(Collectors.groupingBy(UnVoteEntity::getChoice, Collectors.counting()));
        long yes = tally.getOrDefault(UnVoteChoice.YES, 0L);
        long no = tally.getOrDefault(UnVoteChoice.NO, 0L);
        long cast = yes + no + tally.getOrDefault(UnVoteChoice.ABSTAIN, 0L);
        int quorum = quorum(standing.size());
        String record = "%d for, %d against".formatted(yes, no);
        if (cast < quorum || yes <= no) {
            proposal.setStatus(UnProposalStatus.FAILED);
            proposalRepository.save(proposal);
            newsService.record(game.getId(), NewsType.UN, NewsVisibility.PUBLIC, proposal.getProposerPlayerId(),
                    proposal.getTargetPlayerId(),
                    (cast < quorum
                            ? "The UN vote on %s fails: only %d of %d nations voted (%s)."
                                    .formatted(title(proposal, target), cast, standing.size(), record)
                            : "The UN rejects %s (%s).".formatted(title(proposal, target), record)),
                    game.getGameTime());
            return;
        }
        proposal.setStatus(UnProposalStatus.PASSED);
        proposal.setEffectiveUntilTick(tick + durationTicks(proposal.getType()));
        proposalRepository.save(proposal);
        String effect = switch (proposal.getType()) {
            case CONDEMNATION -> {
                target.setPopularity(Popularity.clamp(
                        target.getPopularity() - properties.getCondemnationPopularityPenalty()));
                playerRepository.save(target);
                yield "%s's people turn against their leader.".formatted(target.getNation());
            }
            case ECONOMIC_SANCTIONS -> "%s's income is cut by %d%% for %s.".formatted(target.getNation(),
                    Math.round((1 - properties.getSanctionsIncomeFactor()) * 100),
                    duration(game, properties.getSanctionsTicks()));
            case GLOBAL_CEASEFIRE -> "No nation may attack or strike for %s."
                    .formatted(duration(game, properties.getCeasefireTicks()));
        };
        newsService.record(game.getId(), NewsType.UN, NewsVisibility.PUBLIC, proposal.getProposerPlayerId(),
                proposal.getTargetPlayerId(),
                "The UN adopts %s (%s). %s".formatted(title(proposal, target), record, effect),
                game.getGameTime());
        log.info("UN proposal {} ({}) passed in game {}", proposal.getId(), proposal.getType(), game.getId());
    }

    private Stream<UnProposalEntity> inForce(GameEntity game, UnResolutionType type) {
        return proposalRepository.findByGameIdAndStatus(game.getId(), UnProposalStatus.PASSED).stream()
                .filter(p -> p.getType() == type && p.inForce(game.getCurrentTick()));
    }

    /** When the player may file again, or null if now: one open proposal at a time, then a cooldown. */
    private Long nextProposalTick(UUID playerId, long currentTick) {
        return proposalRepository.findByProposerPlayerIdOrderByOpenedTickDesc(playerId).stream()
                .findFirst()
                .filter(last -> last.getClosedTick() != null)
                .map(last -> last.getClosedTick() + properties.getProposalCooldownTicks())
                .filter(next -> next > currentTick)
                .orElse(null);
    }

    private int quorum(int standing) {
        return Math.max(1, (int) Math.ceil(standing * properties.getQuorum()));
    }

    private boolean holdsVeto(PlayerEntity player) {
        return player.getNation() != null && properties.getVetoNations().contains(player.getNation());
    }

    private static boolean sameResolution(UnProposalEntity p, UnResolutionType type, UUID targetId) {
        return p.getType() == type && Objects.equals(p.getTargetPlayerId(), targetId);
    }

    private long durationTicks(UnResolutionType type) {
        return switch (type) {
            case CONDEMNATION -> 0;
            case ECONOMIC_SANCTIONS -> properties.getSanctionsTicks();
            case GLOBAL_CEASEFIRE -> properties.getCeasefireTicks();
        };
    }

    private String describe(UnResolutionType type) {
        return switch (type) {
            case CONDEMNATION -> "The world condemns a nation: its leader loses %d popularity at once."
                    .formatted(properties.getCondemnationPopularityPenalty());
            case ECONOMIC_SANCTIONS -> "A nation's income is cut by %d%% while the sanctions last."
                    .formatted(Math.round((1 - properties.getSanctionsIncomeFactor()) * 100));
            case GLOBAL_CEASEFIRE -> "No nation may launch an attack, nuclear strike or decapitation strike.";
        };
    }

    /** "Economic Sanctions against IRAN" or "a Global Ceasefire". */
    private static String title(UnProposalEntity proposal, PlayerEntity target) {
        return target == null
                ? "a " + proposal.getType().getLabel()
                : "%s against %s".formatted(proposal.getType().getLabel(), target.getNation());
    }

    private PlayerEntity target(UnProposalEntity proposal) {
        return proposal.getTargetPlayerId() == null ? null
                : playerRepository.findById(proposal.getTargetPlayerId()).orElse(null);
    }

    private List<PlayerEntity> standing(UUID gameId) {
        return playerRepository.findByGameId(gameId).stream()
                .filter(p -> !p.isAdmin() && !p.isEliminated())
                .toList();
    }

    private Set<UUID> standingIds(UUID gameId) {
        return standing(gameId).stream().map(PlayerEntity::getId).collect(Collectors.toSet());
    }

    /** The game, which must be running: the UN is in recess in the lobby, while paused and once it ends. */
    private GameEntity sitting(UUID gameId) {
        GameEntity game = game(gameId);
        if (game.getStatus() != GameStatus.RUNNING) {
            throw new BadRequestException("The UN only sits while the game is running");
        }
        return game;
    }

    private PlayerEntity member(UUID playerId, GameEntity game, String what) {
        PlayerEntity player = playerRepository.findById(playerId)
                .filter(p -> p.getGameId().equals(game.getId()))
                .orElseThrow(() -> new NotFoundException("Player not found: " + playerId));
        if (player.isAdmin() || player.isEliminated()) {
            throw new BadRequestException("Only a standing nation can " + what);
        }
        return player;
    }

    private GameEntity game(UUID gameId) {
        return gameRepository.findById(gameId)
                .orElseThrow(() -> new NotFoundException("Game not found: " + gameId));
    }

    private UnProposalEntity proposal(UUID proposalId) {
        return proposalRepository.findById(proposalId)
                .orElseThrow(() -> new NotFoundException("Proposal not found: " + proposalId));
    }
}
