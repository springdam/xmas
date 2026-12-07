package com.xmas.game.engine.un;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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

    /** Every way of striking another nation: what ceasefires and peacekeepers stop. */
    public static final Set<ActionType> STRIKES = Set.of(
            ActionType.ATTACK, ActionType.SPECIAL_WEAPON_ATTACK, ActionType.THERMONUCLEAR_STRIKE, ActionType.LAUNCH_ASAT);
    private static final Set<ActionType> NUCLEAR = Set.of(
            ActionType.BUILD_NUKE, ActionType.BUILD_FUSION_NUKE, ActionType.RESEARCH_NUCLEAR_PROGRAM,
            ActionType.RESEARCH_THERMONUCLEAR_PROGRAM, ActionType.RESEARCH_MIRV);
    /** Covert operations against other nations; gathering intelligence stays allowed. */
    public static final Set<ActionType> COVERT_OPS = Set.of(
            ActionType.PERFORM_CYBER_ATTACK, ActionType.PERFORM_SABOTAGE, ActionType.PERFORM_HEIST,
            ActionType.STEAL_TECHNOLOGY, ActionType.ASSASSINATE_LEADER, ActionType.VANDALIZE_PALACE,
            ActionType.STOKE_INSURGENCY, ActionType.TOPPLE_MONUMENT);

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
    public ProposalView propose(UUID gameId, UUID proposerId, UnResolutionType type, UUID targetId,
                                UUID repealsProposalId) {
        GameEntity game = sitting(gameId);
        PlayerEntity proposer = member(proposerId, game, "propose resolutions");
        if (type.isTargeted()) {
            if (targetId == null) {
                throw new BadRequestException(type.getLabel() + " must name a nation");
            }
            PlayerEntity target = playerRepository.findById(targetId)
                    .filter(p -> p.getGameId().equals(gameId) && !p.isAdmin() && !p.isEliminated())
                    .orElseThrow(() -> new BadRequestException("The target must be a standing nation in this game"));
            if (target.getId().equals(proposerId)) {
                throw new BadRequestException("You cannot bring a resolution against yourself");
            }
        } else if (targetId != null) {
            throw new BadRequestException(type.getLabel() + " cannot name a nation");
        }
        if (type.targetsResolution()) {
            if (repealsProposalId == null) {
                throw new BadRequestException("A repeal must name the resolution to lift");
            }
            proposalRepository.findById(repealsProposalId)
                    .filter(p -> p.getGameId().equals(gameId) && p.inForce(game.getCurrentTick()))
                    .orElseThrow(() -> new BadRequestException("Only a resolution in force can be repealed"));
        } else if (repealsProposalId != null) {
            throw new BadRequestException(type.getLabel() + " cannot name a resolution");
        }

        List<UnProposalEntity> open = proposalRepository.findByGameIdAndStatus(gameId, UnProposalStatus.OPEN);
        if (open.size() >= properties.getMaxOpenProposals()) {
            throw new BadRequestException("The UN already has %d proposals on the floor; wait for a vote to close"
                    .formatted(open.size()));
        }
        if (open.stream().anyMatch(p -> sameResolution(p, type, targetId, repealsProposalId))) {
            throw new BadRequestException("That resolution is already before the UN");
        }
        if (inForce(game).anyMatch(p -> sameResolution(p, type, targetId, repealsProposalId))) {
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
                .repealsProposalId(repealsProposalId)
                .status(UnProposalStatus.OPEN)
                .openedTick(game.getCurrentTick())
                .closesTick(game.getCurrentTick() + properties.getVotingTicks())
                .build());
        newsService.record(gameId, NewsType.UN, NewsVisibility.PUBLIC, proposerId, targetId,
                "%s calls a UN vote on %s. Nations have %s to vote.".formatted(proposer.getNation(),
                        title(proposal), duration(game, properties.getVotingTicks())),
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
                viewerId == null ? null : nextProposalTick(viewerId, game.getCurrentTick()));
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
        return inForceOn(game, UnResolutionType.ECONOMIC_SANCTIONS, playerId)
                ? properties.getSanctionsIncomeFactor()
                : 1.0;
    }

    /** Multiplier for parades and praise lifting this nation (halved under an asset freeze). */
    @Transactional(readOnly = true)
    public double boostFactor(PlayerEntity player) {
        return gameRepository.findById(player.getGameId())
                .filter(game -> inForceOn(game, UnResolutionType.ASSET_FREEZE, player.getId()))
                .map(game -> properties.getAssetFreezeBoostFactor())
                .orElse(1.0);
    }

    /**
     * Why a resolution in force forbids this action, if one does: a ceasefire stops all strikes; the
     * targeted resolutions bind the nation they name (and peacekeepers or a freeze also shield it).
     */
    @Transactional(readOnly = true)
    public Optional<String> forbids(GameEntity game, UUID actorId, ActionType type, UUID targetId) {
        return inForce(game)
                .filter(p -> forbids(p, actorId, type, targetId))
                .findFirst()
                .map(p -> "Forbidden by the UN %s (%s left)".formatted(name(p),
                        duration(game, p.getEffectiveUntilTick() - game.getCurrentTick())));
    }

    private static boolean forbids(UnProposalEntity resolution, UUID actorId, ActionType type, UUID targetId) {
        boolean onActor = actorId.equals(resolution.getTargetPlayerId());
        boolean onTarget = targetId != null && targetId.equals(resolution.getTargetPlayerId());
        return switch (resolution.getType()) {
            case GLOBAL_CEASEFIRE -> STRIKES.contains(type);
            case ARMS_EMBARGO -> onActor && type.getCategory() == ActionCategory.ARMY;
            case NUCLEAR_NON_PROLIFERATION -> onActor && NUCLEAR.contains(type);
            case PEACEKEEPING_MISSION -> (onActor || onTarget) && STRIKES.contains(type);
            case ASSET_FREEZE -> (onActor || onTarget) && type == ActionType.SEND_MONEY;
            case ESPIONAGE_CONVENTION -> onActor && COVERT_OPS.contains(type);
            case SPACE_MORATORIUM -> onActor && type.getCategory() == ActionCategory.SPACE;
            case CONDEMNATION, ECONOMIC_SANCTIONS, AID_PACKAGE, REPEAL -> false;
        };
    }

    /** "4:12" - how long a number of ticks lasts in this game. */
    public static String duration(GameEntity game, long ticks) {
        long seconds = Math.max(0, ticks) * game.getTickDurationMillis() / 1000;
        return seconds >= 60 && seconds % 60 == 0
                ? (seconds / 60) + (seconds == 60 ? " minute" : " minutes")
                : "%d:%02d".formatted(seconds / 60, seconds % 60);
    }

    private void veto(GameEntity game, UnProposalEntity proposal, PlayerEntity voter) {
        if (!canVeto(voter)) {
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
        voter.setPopularity(Popularity.lose(voter.getPopularity(), properties.getVetoPopularityCost()));
        playerRepository.save(voter);
        newsService.record(game.getId(), NewsType.UN, NewsVisibility.PUBLIC, voter.getId(), proposal.getTargetPlayerId(),
                "%s vetoes %s at the UN. World opinion sours on %s.".formatted(voter.getNation(),
                        title(proposal), voter.getNation()),
                game.getGameTime());
    }

    private void close(GameEntity game, UnProposalEntity proposal, List<UnVoteEntity> votes) {
        long tick = game.getCurrentTick();
        proposal.setClosedTick(tick);
        String moot = moot(proposal, tick);
        if (moot != null) {
            proposal.setStatus(UnProposalStatus.FAILED);
            proposalRepository.save(proposal);
            newsService.record(game.getId(), NewsType.UN, NewsVisibility.PUBLIC, null, proposal.getTargetPlayerId(),
                    "The UN drops %s: %s.".formatted(title(proposal), moot), game.getGameTime());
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
            // Only a proposal the nations voted down embarrasses its proposer, not one too few voted on.
            String penalty = cast < quorum ? "" : penaliseProposer(proposal, properties.getRejectedProposalPenalty());
            newsService.record(game.getId(), NewsType.UN, NewsVisibility.PUBLIC, proposal.getProposerPlayerId(),
                    proposal.getTargetPlayerId(),
                    (cast < quorum
                            ? "The UN vote on %s fails: only %d of %d nations voted (%s)."
                                    .formatted(title(proposal), cast, standing.size(), record)
                            : "The UN rejects %s (%s).".formatted(title(proposal), record)) + penalty,
                    game.getGameTime());
            return;
        }
        proposal.setStatus(UnProposalStatus.PASSED);
        proposal.setEffectiveUntilTick(tick + durationTicks(proposal.getType()));
        proposalRepository.save(proposal);
        newsService.record(game.getId(), NewsType.UN, NewsVisibility.PUBLIC, proposal.getProposerPlayerId(),
                proposal.getTargetPlayerId(),
                "The UN adopts %s (%s). %s".formatted(title(proposal), record, apply(game, proposal)),
                game.getGameTime());
        log.info("UN proposal {} ({}) passed in game {}", proposal.getId(), proposal.getType(), game.getId());
    }

    /**
     * A proposal voted down embarrasses the nation that filed it: it loses {@code amount} popularity (a fallen proposer
     * loses nothing). Returns the news line's ending, e.g. " DENMARK loses 3 popularity.", or "".
     */
    private String penaliseProposer(UnProposalEntity proposal, int amount) {
        if (amount <= 0) {
            return "";
        }
        PlayerEntity proposer = playerRepository.findById(proposal.getProposerPlayerId()).orElse(null);
        if (proposer == null || proposer.isEliminated()) {
            return "";
        }
        int before = proposer.getPopularity();
        proposer.setPopularity(Popularity.lose(before, amount));
        playerRepository.save(proposer);
        int lost = before - proposer.getPopularity();
        return lost > 0 ? " %s loses %d popularity.".formatted(proposer.getNation(), lost) : "";
    }

    /** Why a proposal no longer makes sense (its target fell, or the resolution to repeal ran out), or null. */
    private String moot(UnProposalEntity proposal, long tick) {
        PlayerEntity target = target(proposal);
        if (target != null && target.isEliminated()) {
            return "that government has already fallen";
        }
        if (proposal.getRepealsProposalId() != null
                && proposalRepository.findById(proposal.getRepealsProposalId()).filter(p -> p.inForce(tick)).isEmpty()) {
            return "that resolution is no longer in force";
        }
        return null;
    }

    /** Carries out a passed resolution's one-off effect and says what it does. */
    private String apply(GameEntity game, UnProposalEntity proposal) {
        PlayerEntity target = target(proposal);
        String nation = target == null ? null : String.valueOf(target.getNation());
        return switch (proposal.getType()) {
            case CONDEMNATION -> {
                target.setPopularity(Popularity.lose(
                        target.getPopularity(), target.popularityLoss(properties.getCondemnationPopularityPenalty())));
                playerRepository.save(target);
                yield "%s's people turn against their leader.".formatted(nation);
            }
            case ECONOMIC_SANCTIONS -> "%s's income is cut by %d%% for %s.".formatted(nation,
                    percent(1 - properties.getSanctionsIncomeFactor()), duration(game, properties.getSanctionsTicks()));
            case GLOBAL_CEASEFIRE -> "No nation may attack or strike for %s."
                    .formatted(duration(game, properties.getCeasefireTicks()));
            case ARMS_EMBARGO -> "%s may not raise troops or build weapons for %s."
                    .formatted(nation, duration(game, properties.getArmsEmbargoTicks()));
            case NUCLEAR_NON_PROLIFERATION -> "%s may not build nukes or pursue nuclear research for %s."
                    .formatted(nation, duration(game, properties.getNonProliferationTicks()));
            case AID_PACKAGE -> "The nations of the world send %s $%d in aid."
                    .formatted(nation, collectAid(game, target));
            case PEACEKEEPING_MISSION -> "Blue helmets guard %s: no one may strike it, nor it anyone, for %s."
                    .formatted(nation, duration(game, properties.getPeacekeepingTicks()));
            case ASSET_FREEZE -> "%s may not send or receive money, and its rallies ring hollow, for %s."
                    .formatted(nation, duration(game, properties.getAssetFreezeTicks()));
            case ESPIONAGE_CONVENTION -> "%s must call off its covert operations for %s."
                    .formatted(nation, duration(game, properties.getEspionageConventionTicks()));
            case SPACE_MORATORIUM -> "%s's space program is grounded for %s."
                    .formatted(nation, duration(game, properties.getSpaceMoratoriumTicks()));
            case REPEAL -> {
                UnProposalEntity repealed = proposal(proposal.getRepealsProposalId());
                repealed.setEffectiveUntilTick(game.getCurrentTick());
                proposalRepository.save(repealed);
                yield "Lifted: the %s.".formatted(name(repealed));
            }
        };
    }

    /** Every other standing nation pays its share of cash to the target; returns the total. */
    private long collectAid(GameEntity game, PlayerEntity target) {
        long total = 0;
        for (PlayerEntity donor : standing(game.getId())) {
            if (donor.getId().equals(target.getId())) {
                continue;
            }
            long share = (long) Math.floor(donor.getCash() * properties.getAidShare());
            donor.setCash(donor.getCash() - share);
            playerRepository.save(donor);
            total += share;
        }
        target.setCash(target.getCash() + total);
        playerRepository.save(target);
        return total;
    }

    private Stream<UnProposalEntity> inForce(GameEntity game) {
        return proposalRepository.findByGameIdAndStatus(game.getId(), UnProposalStatus.PASSED).stream()
                .filter(p -> p.inForce(game.getCurrentTick()));
    }

    private boolean inForceOn(GameEntity game, UnResolutionType type, UUID playerId) {
        return inForce(game).anyMatch(p -> p.getType() == type && playerId.equals(p.getTargetPlayerId()));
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

    /**
     * Whether this nation may veto: a permanent member, or Steffan with his German perk (see SteffansGermanPerk).
     * The perk is left out of the public list of veto holders on purpose; only Steffan's own state shows it.
     */
    public boolean canVeto(PlayerEntity player) {
        return holdsVeto(player) || player.isGermanPerk();
    }

    private boolean holdsVeto(PlayerEntity player) {
        return player.getNation() != null && properties.getVetoNations().contains(player.getNation());
    }

    private static boolean sameResolution(UnProposalEntity p, UnResolutionType type, UUID targetId,
                                          UUID repealsProposalId) {
        return p.getType() == type && Objects.equals(p.getTargetPlayerId(), targetId)
                && Objects.equals(p.getRepealsProposalId(), repealsProposalId);
    }

    private long durationTicks(UnResolutionType type) {
        return switch (type) {
            case CONDEMNATION, AID_PACKAGE, REPEAL -> 0;
            case ECONOMIC_SANCTIONS -> properties.getSanctionsTicks();
            case GLOBAL_CEASEFIRE -> properties.getCeasefireTicks();
            case ARMS_EMBARGO -> properties.getArmsEmbargoTicks();
            case NUCLEAR_NON_PROLIFERATION -> properties.getNonProliferationTicks();
            case PEACEKEEPING_MISSION -> properties.getPeacekeepingTicks();
            case ASSET_FREEZE -> properties.getAssetFreezeTicks();
            case ESPIONAGE_CONVENTION -> properties.getEspionageConventionTicks();
            case SPACE_MORATORIUM -> properties.getSpaceMoratoriumTicks();
        };
    }

    private String describe(UnResolutionType type) {
        return switch (type) {
            case CONDEMNATION -> "The world condemns a nation: its leader loses %d popularity at once."
                    .formatted(properties.getCondemnationPopularityPenalty());
            case ECONOMIC_SANCTIONS -> "A nation's income is cut by %d%% while the sanctions last."
                    .formatted(percent(1 - properties.getSanctionsIncomeFactor()));
            case GLOBAL_CEASEFIRE -> "No nation may launch an attack, a nuclear strike or an anti-satellite missile.";
            case ARMS_EMBARGO -> "A nation may not recruit troops or build army weapons.";
            case NUCLEAR_NON_PROLIFERATION -> "A nation may not build fission or fusion warheads, nor research the"
                    + " fission, thermonuclear or MIRV programs."
                    + " Warheads it already has stay.";
            case AID_PACKAGE -> "Every other nation sends %d%% of its cash to a nation in need, at once."
                    .formatted(percent(properties.getAidShare()));
            case PEACEKEEPING_MISSION -> "No one may attack, nuke or shoot at the satellites of a nation, and it may strike no one.";
            case ASSET_FREEZE -> "A nation may not send or receive money, and parades and praise lift it only %d%%."
                    .formatted(percent(properties.getAssetFreezeBoostFactor()));
            case ESPIONAGE_CONVENTION -> "A nation may not run covert operations (gathering intelligence is allowed).";
            case SPACE_MORATORIUM -> "A nation may not build spaceship parts or launch for Mars.";
            case REPEAL -> "Lifts a resolution in force before it runs out.";
        };
    }

    private static long percent(double share) {
        return Math.round(share * 100);
    }

    /** "Economic Sanctions against IRAN", "UN Aid Package for IRAN", "a Global Ceasefire" or "a Repeal of the Arms Embargo against IRAN". */
    private String title(UnProposalEntity proposal) {
        if (proposal.getRepealsProposalId() != null) {
            return "a Repeal of " + proposalRepository.findById(proposal.getRepealsProposalId())
                    .map(repealed -> "the " + name(repealed))
                    .orElse("a resolution");
        }
        PlayerEntity target = target(proposal);
        return target == null
                ? "a " + proposal.getType().getLabel()
                : "%s %s %s".formatted(proposal.getType().getLabel(), proposal.getType().preposition(),
                        target.getNation());
    }

    /** The title without its article: "Global Ceasefire", "Arms Embargo against IRAN". */
    private String name(UnProposalEntity proposal) {
        return title(proposal).replaceFirst("^a ", "");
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
