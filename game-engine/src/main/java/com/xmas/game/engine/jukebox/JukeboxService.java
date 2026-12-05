package com.xmas.game.engine.jukebox;

import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.JukeboxFailedSongEntity;
import com.xmas.game.engine.entity.JukeboxRoundEntity;
import com.xmas.game.engine.entity.JukeboxVoteEntity;
import com.xmas.game.engine.jukebox.JukeboxCatalog.Song;
import com.xmas.game.engine.repository.JukeboxFailedSongRepository;
import com.xmas.game.engine.repository.JukeboxRoundRepository;
import com.xmas.game.engine.repository.JukeboxVoteRepository;
import com.xmas.game.engine.service.GameService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The UN jukebox. While one song plays on the observer screen, the nations vote on which of four songs, each from a
 * different category, plays next. The vote closes {@link #VOTE_CLOSES_BEFORE_END} before the song ends; most votes
 * wins, a tie is drawn by lot, and with no votes at all each of the four has the same chance.
 *
 * <p>It runs on the wall clock, not on game ticks, so the music goes on in the lobby and while the game is paused.
 * The observer screen tells the server when a song really starts (after any advert), ends, or cannot be played.
 */
@Slf4j
@Service
public class JukeboxService {

    /** Songs offered in each vote, each from its own category. */
    static final int CHOICES = 4;
    /** The vote for the next song closes this long before the playing song ends. */
    static final Duration VOTE_CLOSES_BEFORE_END = Duration.ofSeconds(15);
    /** Songs played this recently are not offered again (while there are others to offer). */
    static final int RECENT_SONGS = 20;
    /** This category is on offer at least once in every {@link #GUARANTEED_EVERY} votes (the party asked for it). */
    static final String GUARANTEED_CATEGORY = "MARCHES";
    static final int GUARANTEED_EVERY = 4;
    /** If the screen never says a song ended, the jukebox moves on this long after it should have. */
    static final Duration OVERRUN_GRACE = Duration.ofSeconds(60);

    /** What happened on the observer screen. */
    public enum Report { STARTED, ENDED, SKIPPED, FAILED }

    public record Candidate(Song song, int votes) {
    }

    /**
     * The jukebox as one viewer sees it. {@code myVote} is the viewer's vote (null for an observer or no vote);
     * {@code votingClosesAt} is null until the song is playing and its length known.
     */
    public record State(boolean active, JukeboxRoundEntity round, Song nowPlaying, List<Candidate> candidates,
                        Song next, String myVote, Instant votingClosesAt, Instant now) {

        public boolean votingOpen() {
            return active && round.getClosedAt() == null;
        }
    }

    private final JukeboxCatalog catalog;
    private final JukeboxRoundRepository roundRepository;
    private final JukeboxVoteRepository voteRepository;
    private final JukeboxFailedSongRepository failedRepository;
    private final GameService gameService;
    private final RandomSource random;
    private final Clock clock;

    @Autowired
    public JukeboxService(JukeboxCatalog catalog, JukeboxRoundRepository roundRepository,
                          JukeboxVoteRepository voteRepository, JukeboxFailedSongRepository failedRepository,
                          GameService gameService, RandomSource random) {
        this(catalog, roundRepository, voteRepository, failedRepository, gameService, random, Clock.systemUTC());
    }

    JukeboxService(JukeboxCatalog catalog, JukeboxRoundRepository roundRepository,
                   JukeboxVoteRepository voteRepository, JukeboxFailedSongRepository failedRepository,
                   GameService gameService, RandomSource random, Clock clock) {
        this.catalog = catalog;
        this.roundRepository = roundRepository;
        this.voteRepository = voteRepository;
        this.failedRepository = failedRepository;
        this.gameService = gameService;
        this.random = random;
        this.clock = clock;
    }

    /** The jukebox now, for a player ({@code viewerId}) or an observer (null). */
    @Transactional
    public synchronized State state(UUID gameId, UUID viewerId) {
        GameEntity game = gameService.getGame(gameId);
        JukeboxRoundEntity round = current(gameId);
        return view(game, round, viewerId);
    }

    /** A nation votes for (or switches to) one of the four songs on offer. */
    @Transactional
    public State vote(UUID gameId, UUID playerId, String songId) {
        return vote(gameId, playerId, songId, 1);
    }

    /** A vote worth {@code weight} votes (Steffan's German perk makes his worth 3). */
    @Transactional
    public synchronized State vote(UUID gameId, UUID playerId, String songId, int weight) {
        GameEntity game = gameService.getGame(gameId);
        if (game.getStatus() == GameStatus.ENDED) {
            throw new BadRequestException("The game is over: the jukebox has stopped");
        }
        JukeboxRoundEntity round = current(gameId);
        if (round.getClosedAt() != null) {
            throw new BadRequestException("The vote for the next song has closed. Wait for the next one.");
        }
        if (!round.candidateIds().contains(songId)) {
            throw new BadRequestException("That song is not up for the vote");
        }
        JukeboxVoteEntity vote = voteRepository.findByRoundIdAndPlayerId(round.getId(), playerId)
                .orElseGet(() -> JukeboxVoteEntity.builder()
                        .id(UUID.randomUUID()).roundId(round.getId()).playerId(playerId).build());
        vote.setSongId(songId);
        vote.setWeight(Math.max(1, weight));
        voteRepository.save(vote);
        return view(game, round, playerId);
    }

    /**
     * The observer screen reports on the song it was told to play. A report about any other song (a second screen
     * catching up, a late message) is ignored, so reports are safe to repeat.
     */
    @Transactional
    public synchronized State report(UUID gameId, String songId, Report report, Integer durationSeconds) {
        GameEntity game = gameService.getGame(gameId);
        JukeboxRoundEntity round = current(gameId);
        if (songId != null && songId.equals(round.getSongId()) && round.getEndedAt() == null) {
            Instant now = clock.instant();
            switch (report) {
                case STARTED -> {
                    if (round.getStartedAt() == null) {
                        round.setStartedAt(now);
                        round.setDurationSeconds(durationSeconds == null ? null : Math.max(1, durationSeconds));
                        roundRepository.save(round);
                    }
                }
                case ENDED, SKIPPED -> round = endRound(round, now);
                case FAILED -> {
                    if (!failedRepository.existsByGameIdAndSongId(gameId, songId)) {
                        failedRepository.save(JukeboxFailedSongEntity.builder()
                                .id(UUID.randomUUID()).gameId(gameId).songId(songId).build());
                    }
                    log.info("Jukebox in game {} could not play {}: skipping it from now on", gameId, songId);
                    round = endRound(round, now);
                }
            }
            round = settle(round, now);
        }
        return view(game, round, null);
    }

    /**
     * Cuts the playing song short and plays this one now (the vote under way is set aside). Used when Steffan
     * takes the name Germany: the anthem plays at once (see SteffansGermanPerk).
     */
    @Transactional
    public synchronized void playNow(UUID gameId, String songId) {
        if (catalog.find(songId).isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        JukeboxRoundEntity round = current(gameId);
        if (songId.equals(round.getSongId()) && round.getEndedAt() == null) {
            return;
        }
        if (round.getClosedAt() == null) {
            round.setClosedAt(now);
        }
        round.setNextSongId(songId);
        round.setEndedAt(now);
        roundRepository.save(round);
        newRound(gameId, round.getNumber() + 1, songId, now);
    }

    // ----- Rounds -----

    /** The round in progress, first settling anything the clock has decided since. */
    private JukeboxRoundEntity current(UUID gameId) {
        Instant now = clock.instant();
        JukeboxRoundEntity round = roundRepository.findFirstByGameIdOrderByNumberDesc(gameId).orElse(null);
        if (round == null) {
            Set<String> skip = failedSongs(gameId);
            Song first = pickAny(skip);
            round = newRound(gameId, 1, first == null ? null : first.id(), now);
        }
        return settle(round, now);
    }

    /** Closes the vote once its time is up, and moves on if the screen never said the song ended. */
    private JukeboxRoundEntity settle(JukeboxRoundEntity round, Instant now) {
        Instant closes = votingClosesAt(round);
        if (round.getClosedAt() == null && closes != null && !now.isBefore(closes)) {
            closeVote(round, now);
        }
        Instant overrun = endsAt(round) == null ? null : endsAt(round).plus(OVERRUN_GRACE);
        if (overrun != null && !now.isBefore(overrun)) {
            round = endRound(round, now);
        }
        return round;
    }

    private JukeboxRoundEntity newRound(UUID gameId, int number, String songId, Instant now) {
        Set<String> exclude = new HashSet<>(recentSongs(gameId));
        if (songId != null) {
            exclude.add(songId);
        }
        String must = guaranteedCategoryDue(gameId) ? GUARANTEED_CATEGORY : null;
        List<Song> choices = drawCandidates(exclude, failedSongs(gameId), songId, must);
        JukeboxRoundEntity round = JukeboxRoundEntity.builder()
                .id(UUID.randomUUID())
                .gameId(gameId)
                .number(number)
                .songId(songId == null ? "" : songId)
                .candidates(choices.stream().map(Song::id).collect(Collectors.joining(",")))
                .createdAt(now)
                .build();
        return roundRepository.save(round);
    }

    private void closeVote(JukeboxRoundEntity round, Instant now) {
        round.setNextSongId(winner(round));
        round.setClosedAt(now);
        roundRepository.save(round);
    }

    /** Ends the round (closing its vote if still open) and starts the next with the winning song. */
    private JukeboxRoundEntity endRound(JukeboxRoundEntity round, Instant now) {
        if (round.getClosedAt() == null) {
            closeVote(round, now);
        }
        round.setEndedAt(now);
        roundRepository.save(round);
        return newRound(round.getGameId(), round.getNumber() + 1, round.getNextSongId(), now);
    }

    /** Most votes wins; a tie is drawn by lot; with no votes every song on offer has the same chance. */
    String winner(JukeboxRoundEntity round) {
        List<String> offered = round.candidateIds();
        if (offered.isEmpty()) {
            return null;
        }
        Map<String, Integer> tally = tally(round, offered);
        int most = tally.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<String> leaders = offered.stream().filter(id -> tally.get(id) == most).toList();
        return leaders.get(pickIndex(leaders.size()));
    }

    private Map<String, Integer> tally(JukeboxRoundEntity round, List<String> offered) {
        Map<String, Integer> tally = new LinkedHashMap<>();
        offered.forEach(id -> tally.put(id, 0));
        for (JukeboxVoteEntity v : voteRepository.findByRoundId(round.getId())) {
            tally.computeIfPresent(v.getSongId(), (id, n) -> n + Math.max(1, v.getWeight()));
        }
        return tally;
    }

    // ----- Drawing songs -----

    /** True when the last {@code GUARANTEED_EVERY - 1} votes offered nothing from the guaranteed category. */
    private boolean guaranteedCategoryDue(UUID gameId) {
        List<JukeboxRoundEntity> previous =
                roundRepository.findByGameIdOrderByNumberDesc(gameId, Limit.of(GUARANTEED_EVERY - 1));
        if (previous.size() < GUARANTEED_EVERY - 1) {
            return false;
        }
        return previous.stream().flatMap(r -> r.candidateIds().stream())
                .map(catalog::find)
                .noneMatch(s -> s.isPresent() && GUARANTEED_CATEGORY.equals(s.get().category()));
    }

    List<Song> drawCandidates(Set<String> recentAndPlaying, Set<String> failed, String playing) {
        return drawCandidates(recentAndPlaying, failed, playing, null);
    }

    /**
     * Four songs from four different categories. Categories are drawn with a weight equal to how many songs they
     * have left to offer, so every song turns up about as often. Recently played songs are left out while that
     * still leaves four categories; songs that failed to play are never offered. With {@code mustInclude}, one of the
     * four comes from that category (if it has any song that can be played).
     */
    List<Song> drawCandidates(Set<String> recentAndPlaying, Set<String> failed, String playing, String mustInclude) {
        Map<String, List<Song>> byCategory = eligible(s -> !recentAndPlaying.contains(s.id()) && !failed.contains(s.id()));
        if (byCategory.size() < CHOICES) {
            byCategory = eligible(s -> !s.id().equals(playing) && !failed.contains(s.id()));
        }
        List<Song> picked = new ArrayList<>();
        Map<String, List<Song>> pool = new LinkedHashMap<>(byCategory);
        if (mustInclude != null) {
            List<Song> forced = pool.remove(mustInclude);
            if (forced == null) {   // all of them played recently: offer one anyway
                forced = eligible(s -> !s.id().equals(playing) && !failed.contains(s.id())).get(mustInclude);
            }
            if (forced != null && !forced.isEmpty()) {
                picked.add(forced.get(pickIndex(forced.size())));
            }
        }
        while (picked.size() < CHOICES && !pool.isEmpty()) {
            String category = weightedCategory(pool);
            List<Song> songs = pool.remove(category);
            picked.add(songs.get(pickIndex(songs.size())));
        }
        // Fewer than four categories left at all: fill up from whatever remains.
        if (picked.size() < CHOICES) {
            List<Song> rest = byCategory.values().stream().flatMap(List::stream)
                    .filter(s -> !picked.contains(s)).collect(Collectors.toCollection(ArrayList::new));
            while (picked.size() < CHOICES && !rest.isEmpty()) {
                picked.add(rest.remove(pickIndex(rest.size())));
            }
        }
        return picked;
    }

    private Map<String, List<Song>> eligible(java.util.function.Predicate<Song> keep) {
        Map<String, List<Song>> byCategory = new LinkedHashMap<>();
        for (Song s : catalog.all()) {
            if (keep.test(s)) {
                byCategory.computeIfAbsent(s.category(), k -> new ArrayList<>()).add(s);
            }
        }
        return byCategory;
    }

    private String weightedCategory(Map<String, List<Song>> pool) {
        int total = pool.values().stream().mapToInt(List::size).sum();
        double roll = random.nextDouble() * total;
        for (Map.Entry<String, List<Song>> e : pool.entrySet()) {
            roll -= e.getValue().size();
            if (roll < 0) {
                return e.getKey();
            }
        }
        return pool.keySet().iterator().next();
    }

    private Song pickAny(Set<String> failed) {
        List<Song> songs = catalog.all().stream().filter(s -> !failed.contains(s.id())).toList();
        return songs.isEmpty() ? null : songs.get(pickIndex(songs.size()));
    }

    private int pickIndex(int size) {
        return Math.min(size - 1, (int) (random.nextDouble() * size));
    }

    private List<String> recentSongs(UUID gameId) {
        return roundRepository.findByGameIdOrderByNumberDesc(gameId, Limit.of(RECENT_SONGS)).stream()
                .map(JukeboxRoundEntity::getSongId).toList();
    }

    private Set<String> failedSongs(UUID gameId) {
        return failedRepository.findByGameId(gameId).stream()
                .map(JukeboxFailedSongEntity::getSongId).collect(Collectors.toSet());
    }

    // ----- Times -----

    private static Instant endsAt(JukeboxRoundEntity round) {
        if (round.getStartedAt() == null || round.getDurationSeconds() == null) {
            return null;
        }
        return round.getStartedAt().plusSeconds(round.getDurationSeconds());
    }

    /** 15 s before the end; for a very short song, half way through. */
    static Instant votingClosesAt(JukeboxRoundEntity round) {
        Instant end = endsAt(round);
        if (end == null) {
            return null;
        }
        Duration length = Duration.ofSeconds(round.getDurationSeconds());
        Duration before = length.compareTo(VOTE_CLOSES_BEFORE_END.multipliedBy(2)) < 0
                ? length.dividedBy(2) : VOTE_CLOSES_BEFORE_END;
        return end.minus(before);
    }

    // ----- View -----

    private State view(GameEntity game, JukeboxRoundEntity round, UUID viewerId) {
        List<String> offered = round.candidateIds();
        Map<String, Integer> tally = tally(round, offered);
        List<Candidate> candidates = offered.stream()
                .map(id -> catalog.find(id).map(s -> new Candidate(s, tally.get(id))).orElse(null))
                .filter(java.util.Objects::nonNull)
                .toList();
        String myVote = viewerId == null ? null : voteRepository.findByRoundIdAndPlayerId(round.getId(), viewerId)
                .map(JukeboxVoteEntity::getSongId).orElse(null);
        return new State(game.getStatus() != GameStatus.ENDED && !catalog.all().isEmpty(), round,
                catalog.find(round.getSongId()).orElse(null), candidates,
                catalog.find(round.getNextSongId()).orElse(null), myVote, votingClosesAt(round), clock.instant());
    }
}
