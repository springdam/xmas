package com.xmas.game.engine.alliance;

import com.xmas.game.actions.alliance.AllianceResolver;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.ForbiddenException;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.AllianceEntity;
import com.xmas.game.engine.entity.AllianceMemberEntity;
import com.xmas.game.engine.entity.AllianceRequestEntity;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.nickname.NicknameService;
import com.xmas.game.engine.repository.AllianceMemberRepository;
import com.xmas.game.engine.repository.AllianceRepository;
import com.xmas.game.engine.repository.AllianceRequestRepository;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alliances: a nation founds one and leads it (CREATE_ALLIANCE), others ask to join (JOIN_ALLIANCE) and the leader
 * approves or rejects each request. A nation is in at most one alliance at a time, so a nation that joins or
 * founds another leaves its old one. When the leader leaves or falls, the longest-standing member takes over, and
 * the requests still waiting go to the new leader; when the last member leaves, the alliance dissolves and its
 * waiting requests lapse. Fallen nations are struck from their alliance on the next tick.
 *
 * <p>Alliances, their leaders and members are public. A request to join is seen only by the nation that asked,
 * the alliance's leader and the game master.
 */
@Slf4j
@Service
public class AllianceService implements AllianceResolver {

    public static final int MAX_NAME_LENGTH = 30;

    /** Members longest-standing first: the first one after the leader is next in line. */
    static final Comparator<AllianceMemberEntity> SENIORITY = Comparator
            .comparing(AllianceMemberEntity::getJoinedAt)
            .thenComparingLong(AllianceMemberEntity::getJoinedTick)
            .thenComparing(AllianceMemberEntity::getId);

    private final AllianceRepository allianceRepository;
    private final AllianceMemberRepository memberRepository;
    private final AllianceRequestRepository requestRepository;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final NewsService newsService;
    private final Clock clock;

    @Autowired
    public AllianceService(AllianceRepository allianceRepository, AllianceMemberRepository memberRepository,
                           AllianceRequestRepository requestRepository, PlayerRepository playerRepository,
                           GameRepository gameRepository, NewsService newsService) {
        this(allianceRepository, memberRepository, requestRepository, playerRepository, gameRepository, newsService,
                Clock.systemUTC());
    }

    AllianceService(AllianceRepository allianceRepository, AllianceMemberRepository memberRepository,
                    AllianceRequestRepository requestRepository, PlayerRepository playerRepository,
                    GameRepository gameRepository, NewsService newsService, Clock clock) {
        this.allianceRepository = allianceRepository;
        this.memberRepository = memberRepository;
        this.requestRepository = requestRepository;
        this.playerRepository = playerRepository;
        this.gameRepository = gameRepository;
        this.newsService = newsService;
        this.clock = clock;
    }

    /** An alliance with its members (longest-standing first) and the requests the viewer may see. */
    public record AllianceView(AllianceEntity alliance, List<AllianceMemberEntity> members,
                               List<AllianceRequestEntity> requests) {
    }

    /** Every alliance in the game, oldest first, plus the viewer's own alliance and waiting request, if any. */
    public record Overview(List<AllianceView> alliances, UUID myAllianceId, AllianceRequestEntity myRequest) {
    }

    // ---------------------------------------------------------------- actions

    @Override
    @Transactional(readOnly = true)
    public String assertCanCreate(UUID actorId, String requestedName) {
        PlayerEntity actor = standing(actorId);
        String name = normalize(requestedName);
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new BadRequestException("An alliance name must be 1 to %d characters".formatted(MAX_NAME_LENGTH));
        }
        allianceRepository.findByGameIdOrderByFoundedAt(actor.getGameId()).stream()
                .filter(a -> a.getName().equalsIgnoreCase(name))
                .findFirst()
                .ifPresent(a -> {
                    throw new BadRequestException("There is already an alliance called " + a.getName());
                });
        return name;
    }

    @Override
    @Transactional
    public void createAlliance(UUID actorId, String name) {
        PlayerEntity actor = standing(actorId);
        GameEntity game = game(actor.getGameId());
        leaveCurrent(actor, game);
        // Founding an alliance of your own withdraws any request to join another.
        requestRepository.findByPlayerId(actorId).ifPresent(requestRepository::delete);
        AllianceEntity alliance = allianceRepository.save(AllianceEntity.builder()
                .id(UUID.randomUUID())
                .gameId(game.getId())
                .name(name)
                .leaderPlayerId(actorId)
                .foundedTick(game.getCurrentTick())
                .foundedAt(clock.instant())
                .build());
        addMember(alliance, actorId, game);
        news(game, NewsVisibility.PUBLIC, actorId, null,
                "%s founded the %s alliance.".formatted(nation(actor), alliance.getName()));
    }

    @Override
    @Transactional(readOnly = true)
    public void assertCanRequestJoin(UUID actorId, UUID allianceId) {
        PlayerEntity actor = standing(actorId);
        AllianceEntity alliance = alliance(allianceId, actor.getGameId());
        if (memberRepository.findByPlayerId(actorId).filter(m -> m.getAllianceId().equals(allianceId)).isPresent()) {
            throw new BadRequestException("You are already in the " + alliance.getName() + " alliance");
        }
        if (requestRepository.findByPlayerId(actorId).filter(r -> r.getAllianceId().equals(allianceId)).isPresent()) {
            throw new BadRequestException("Your request to join " + alliance.getName() + " is already waiting");
        }
    }

    @Override
    @Transactional
    public void requestJoin(UUID actorId, UUID allianceId) {
        PlayerEntity actor = standing(actorId);
        GameEntity game = game(actor.getGameId());
        AllianceEntity alliance = alliance(allianceId, game.getId());
        // One request at a time: asking another alliance withdraws the earlier request.
        requestRepository.findByPlayerId(actorId).ifPresent(requestRepository::delete);
        requestRepository.flush();
        requestRepository.save(AllianceRequestEntity.builder()
                .id(UUID.randomUUID())
                .gameId(game.getId())
                .allianceId(allianceId)
                .playerId(actorId)
                .requestedTick(game.getCurrentTick())
                .requestedAt(clock.instant())
                .build());
        news(game, NewsVisibility.INVOLVED_ONLY, actorId, alliance.getLeaderPlayerId(),
                "%s asked to join the %s alliance.".formatted(nation(actor), alliance.getName()));
    }

    // ---------------------------------------------------------------- the leader's and members' own moves

    /** The leader lets a waiting nation in; it leaves its old alliance (if any) as it joins. */
    @Transactional
    public void approve(UUID gameId, UUID leaderId, UUID allianceId, UUID playerId) {
        AllianceEntity alliance = ledBy(gameId, leaderId, allianceId);
        AllianceRequestEntity request = waitingRequest(alliance, playerId);
        GameEntity game = game(gameId);
        PlayerEntity joiner = player(playerId);
        requestRepository.delete(request);
        if (joiner.isEliminated()) {
            throw new BadRequestException("That nation has fallen; its request lapsed");
        }
        leaveCurrent(joiner, game);
        addMember(alliance, playerId, game);
        news(game, NewsVisibility.PUBLIC, playerId, leaderId,
                "%s joined the %s alliance.".formatted(nation(joiner), alliance.getName()));
    }

    /** The leader turns a waiting nation away; only the two of them hear of it. */
    @Transactional
    public void reject(UUID gameId, UUID leaderId, UUID allianceId, UUID playerId) {
        AllianceEntity alliance = ledBy(gameId, leaderId, allianceId);
        AllianceRequestEntity request = waitingRequest(alliance, playerId);
        requestRepository.delete(request);
        news(game(gameId), NewsVisibility.INVOLVED_ONLY, leaderId, playerId,
                "The %s alliance turned down %s's request to join.".formatted(alliance.getName(),
                        nation(player(playerId))));
    }

    /** A nation withdraws its own waiting request. */
    @Transactional
    public void cancelRequest(UUID gameId, UUID playerId) {
        standingIn(gameId, playerId);
        AllianceRequestEntity request = requestRepository.findByPlayerId(playerId)
                .orElseThrow(() -> new BadRequestException("You have no request to join waiting"));
        requestRepository.delete(request);
    }

    /** A nation leaves its alliance of its own accord: free, at any time. */
    @Transactional
    public void leave(UUID gameId, UUID playerId) {
        PlayerEntity player = standingIn(gameId, playerId);
        if (memberRepository.findByPlayerId(playerId).isEmpty()) {
            throw new BadRequestException("You are not in an alliance");
        }
        leaveCurrent(player, game(gameId));
    }

    // ---------------------------------------------------------------- reading

    /**
     * {@code viewerId} null is the observer screen: no requests at all. The game master sees every request, a
     * leader those to its own alliance.
     */
    @Transactional(readOnly = true)
    public Overview overview(UUID gameId, UUID viewerId) {
        PlayerEntity viewer = viewerId == null ? null : player(viewerId);
        boolean gameMaster = viewer != null && viewer.isAdmin();
        Map<UUID, List<AllianceMemberEntity>> members = memberRepository.findByGameId(gameId).stream()
                .collect(Collectors.groupingBy(AllianceMemberEntity::getAllianceId));
        Map<UUID, List<AllianceRequestEntity>> requests = requestRepository.findByGameId(gameId).stream()
                .sorted(Comparator.comparing(AllianceRequestEntity::getRequestedAt))
                .collect(Collectors.groupingBy(AllianceRequestEntity::getAllianceId));
        List<AllianceView> alliances = allianceRepository.findByGameIdOrderByFoundedAt(gameId).stream()
                .map(a -> new AllianceView(a,
                        members.getOrDefault(a.getId(), List.of()).stream().sorted(SENIORITY).toList(),
                        gameMaster || (viewerId != null && viewerId.equals(a.getLeaderPlayerId()))
                                ? requests.getOrDefault(a.getId(), List.of()) : List.of()))
                .toList();
        if (viewerId == null) {
            return new Overview(alliances, null, null);
        }
        return new Overview(alliances,
                memberRepository.findByPlayerId(viewerId).map(AllianceMemberEntity::getAllianceId).orElse(null),
                requestRepository.findByPlayerId(viewerId).orElse(null));
    }

    // ---------------------------------------------------------------- the clock

    /** Strikes fallen nations from their alliances, and lets their waiting requests lapse. */
    @Transactional
    public void onTick(GameEntity game) {
        List<AllianceMemberEntity> members = memberRepository.findByGameId(game.getId());
        List<AllianceRequestEntity> requests = requestRepository.findByGameId(game.getId());
        if (members.isEmpty() && requests.isEmpty()) {
            return;
        }
        Map<UUID, PlayerEntity> players = playerRepository.findByGameId(game.getId()).stream()
                .collect(Collectors.toMap(PlayerEntity::getId, Function.identity()));
        Set<UUID> fallen = players.values().stream().filter(PlayerEntity::isEliminated)
                .map(PlayerEntity::getId).collect(Collectors.toSet());
        requests.stream().filter(r -> fallen.contains(r.getPlayerId())).forEach(requestRepository::delete);
        members.stream()
                .filter(m -> fallen.contains(m.getPlayerId()))
                .sorted(SENIORITY)
                .forEach(m -> leaveCurrent(players.get(m.getPlayerId()), game));
    }

    // ---------------------------------------------------------------- the rules

    /**
     * Takes the player out of its alliance, if it is in one: the longest-standing member takes over from a
     * departing leader, and an alliance left empty dissolves (its waiting requests lapse).
     */
    private void leaveCurrent(PlayerEntity player, GameEntity game) {
        Optional<AllianceMemberEntity> membership = memberRepository.findByPlayerId(player.getId());
        if (membership.isEmpty()) {
            return;
        }
        memberRepository.delete(membership.get());
        memberRepository.flush();
        AllianceEntity alliance = allianceRepository.findById(membership.get().getAllianceId()).orElse(null);
        if (alliance == null) {
            return;
        }
        String verb = player.isEliminated() ? "fell and was struck from" : "left";
        List<AllianceMemberEntity> remaining = memberRepository.findByAllianceId(alliance.getId()).stream()
                .sorted(SENIORITY).toList();
        if (remaining.isEmpty()) {
            requestRepository.findByAllianceId(alliance.getId()).forEach(requestRepository::delete);
            allianceRepository.delete(alliance);
            news(game, NewsVisibility.PUBLIC, player.getId(), null,
                    "%s %s the %s alliance, which dissolved.".formatted(nation(player), verb, alliance.getName()));
            return;
        }
        if (!player.getId().equals(alliance.getLeaderPlayerId())) {
            news(game, NewsVisibility.PUBLIC, player.getId(), null,
                    "%s %s the %s alliance.".formatted(nation(player), verb, alliance.getName()));
            return;
        }
        UUID successor = remaining.get(0).getPlayerId();
        alliance.setLeaderPlayerId(successor);
        allianceRepository.save(alliance);
        news(game, NewsVisibility.PUBLIC, player.getId(), successor,
                "%s %s the %s alliance; %s now leads it.".formatted(nation(player), verb, alliance.getName(),
                        nation(player(successor))));
    }

    private void addMember(AllianceEntity alliance, UUID playerId, GameEntity game) {
        memberRepository.save(AllianceMemberEntity.builder()
                .id(UUID.randomUUID())
                .gameId(game.getId())
                .allianceId(alliance.getId())
                .playerId(playerId)
                .joinedTick(game.getCurrentTick())
                .joinedAt(clock.instant())
                .build());
    }

    private AllianceEntity ledBy(UUID gameId, UUID leaderId, UUID allianceId) {
        standingIn(gameId, leaderId);
        AllianceEntity alliance = alliance(allianceId, gameId);
        if (!leaderId.equals(alliance.getLeaderPlayerId())) {
            throw new ForbiddenException("Only the leader of " + alliance.getName() + " may answer requests to join");
        }
        return alliance;
    }

    private AllianceRequestEntity waitingRequest(AllianceEntity alliance, UUID playerId) {
        return requestRepository.findByPlayerId(playerId)
                .filter(r -> r.getAllianceId().equals(alliance.getId()))
                .orElseThrow(() -> new BadRequestException("That nation has no request to join waiting"));
    }

    static String normalize(String requested) {
        return requested == null ? "" : requested.strip().replaceAll("\\s+", " ");
    }

    /** A nation still in the game, while the game is under way. */
    private PlayerEntity standing(UUID playerId) {
        PlayerEntity player = player(playerId);
        if (player.isAdmin() || player.getNation() == null) {
            throw new BadRequestException("Only a nation can be in an alliance");
        }
        if (player.isEliminated()) {
            throw new BadRequestException("A fallen nation cannot take part in alliances");
        }
        GameStatus status = game(player.getGameId()).getStatus();
        if (status != GameStatus.RUNNING && status != GameStatus.PAUSED) {
            throw new BadRequestException("Alliances can only change while the game is under way");
        }
        return player;
    }

    private PlayerEntity standingIn(UUID gameId, UUID playerId) {
        PlayerEntity player = standing(playerId);
        if (!player.getGameId().equals(gameId)) {
            throw new BadRequestException("That nation is not in this game");
        }
        return player;
    }

    private AllianceEntity alliance(UUID allianceId, UUID gameId) {
        return allianceRepository.findById(allianceId)
                .filter(a -> a.getGameId().equals(gameId))
                .orElseThrow(() -> new NotFoundException("No such alliance in this game"));
    }

    private PlayerEntity player(UUID playerId) {
        return playerRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player not found: " + playerId));
    }

    private GameEntity game(UUID gameId) {
        return gameRepository.findById(gameId)
                .orElseThrow(() -> new NotFoundException("Game not found: " + gameId));
    }

    private static String nation(PlayerEntity player) {
        return NicknameService.displayName(player);
    }

    private void news(GameEntity game, NewsVisibility visibility, UUID actorId, UUID targetId, String headline) {
        newsService.record(game.getId(), NewsType.DIPLOMACY, visibility, actorId, targetId, headline,
                game.getGameTime());
        log.info("Alliance news in game {}: {}", game.getId(), headline);
    }
}
