package com.xmas.game.engine.jukebox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.JukeboxFailedSongEntity;
import com.xmas.game.engine.entity.JukeboxRoundEntity;
import com.xmas.game.engine.entity.JukeboxVoteEntity;
import com.xmas.game.engine.jukebox.JukeboxCatalog.Song;
import com.xmas.game.engine.jukebox.JukeboxService.Report;
import com.xmas.game.engine.jukebox.JukeboxService.State;
import com.xmas.game.engine.repository.JukeboxFailedSongRepository;
import com.xmas.game.engine.repository.JukeboxRoundRepository;
import com.xmas.game.engine.repository.JukeboxVoteRepository;
import com.xmas.game.engine.service.GameService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Limit;

class JukeboxServiceTest {

    private final UUID gameId = UUID.randomUUID();
    private final Map<UUID, JukeboxRoundEntity> rounds = new LinkedHashMap<>();
    private final Map<UUID, JukeboxVoteEntity> votes = new LinkedHashMap<>();
    private final Map<UUID, JukeboxFailedSongEntity> failed = new LinkedHashMap<>();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-24T18:00:00Z"));
    private final ScriptedRandom random = new ScriptedRandom(42);

    private GameEntity game;
    private JukeboxCatalog catalog;
    private JukeboxService service;

    @BeforeEach
    void setUp() {
        game = GameEntity.builder().id(gameId).status(GameStatus.RUNNING).currentTick(0)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).build();
        GameService gameService = mock(GameService.class);
        when(gameService.getGame(gameId)).thenAnswer(i -> game);

        List<Song> songs = new ArrayList<>();
        // Six categories of unequal size: XMAS has 10 songs, the rest fewer. A LinkedHashMap, not Map.of: Map.of
        // iterates in a different order in every JVM, which would change which song each seeded roll lands on.
        Map<String, Integer> sizes = new LinkedHashMap<>();
        sizes.put("XMAS", 10);
        sizes.put("ROCK", 6);
        sizes.put("DISCO", 5);
        sizes.put("DANISH", 4);
        sizes.put("DANCE", 6);
        sizes.put("MARCHES", 3);
        sizes.forEach((category, n) -> {
            for (int i = 0; i < n; i++) {
                songs.add(new Song(category + i, category, category.toLowerCase(), "Artist", category + " song " + i));
            }
        });
        catalog = new JukeboxCatalog(songs);

        JukeboxRoundRepository roundRepository = mock(JukeboxRoundRepository.class);
        when(roundRepository.save(any())).thenAnswer(i -> {
            JukeboxRoundEntity r = i.getArgument(0);
            rounds.put(r.getId(), r);
            return r;
        });
        when(roundRepository.findFirstByGameIdOrderByNumberDesc(gameId)).thenAnswer(i -> rounds.values().stream()
                .filter(r -> r.getGameId().equals(gameId)).max(Comparator.comparingInt(JukeboxRoundEntity::getNumber)));
        when(roundRepository.findByGameIdOrderByNumberDesc(eq(gameId), any(Limit.class))).thenAnswer(i -> {
            Limit limit = i.getArgument(1);
            return rounds.values().stream().filter(r -> r.getGameId().equals(gameId))
                    .sorted(Comparator.comparingInt(JukeboxRoundEntity::getNumber).reversed())
                    .limit(limit.max()).toList();
        });

        JukeboxVoteRepository voteRepository = mock(JukeboxVoteRepository.class);
        when(voteRepository.save(any())).thenAnswer(i -> {
            JukeboxVoteEntity v = i.getArgument(0);
            votes.put(v.getId(), v);
            return v;
        });
        when(voteRepository.findByRoundId(any())).thenAnswer(i -> votes.values().stream()
                .filter(v -> v.getRoundId().equals(i.getArgument(0))).toList());
        when(voteRepository.findByRoundIdAndPlayerId(any(), any())).thenAnswer(i -> votes.values().stream()
                .filter(v -> v.getRoundId().equals(i.getArgument(0)) && v.getPlayerId().equals(i.getArgument(1)))
                .findFirst());

        JukeboxFailedSongRepository failedRepository = mock(JukeboxFailedSongRepository.class);
        when(failedRepository.save(any())).thenAnswer(i -> {
            JukeboxFailedSongEntity f = i.getArgument(0);
            failed.put(f.getId(), f);
            return f;
        });
        when(failedRepository.findByGameId(gameId)).thenAnswer(i -> new ArrayList<>(failed.values()));
        when(failedRepository.existsByGameIdAndSongId(eq(gameId), anyString())).thenAnswer(i ->
                failed.values().stream().anyMatch(f -> f.getSongId().equals(i.getArgument(1))));

        service = new JukeboxService(catalog, roundRepository, voteRepository, failedRepository, gameService,
                random, clock);
    }

    @Test
    void theFirstLookStartsASongAndOffersFourSongsFromFourCategories() {
        State state = service.state(gameId, null);

        assertThat(state.active()).isTrue();
        assertThat(state.nowPlaying()).isNotNull();
        assertThat(state.candidates()).hasSize(4);
        assertThat(state.candidates()).extracting(c -> c.song().category()).doesNotHaveDuplicates();
        assertThat(state.candidates()).extracting(c -> c.song().id()).doesNotContain(state.nowPlaying().id());
        assertThat(state.votingOpen()).isTrue();
        assertThat(state.votingClosesAt()).isNull();   // not playing yet
    }

    @Test
    void everyOfferHasFourDifferentCategoriesRoundAfterRound() {
        for (int i = 0; i < 60; i++) {
            State state = service.state(gameId, null);
            assertThat(state.candidates()).hasSize(4);
            assertThat(state.candidates()).extracting(c -> c.song().category()).doesNotHaveDuplicates();
            service.report(gameId, state.nowPlaying().id(), Report.ENDED, null);
        }
    }

    @Test
    void bigCategoriesAreOfferedMoreOftenSoEachSongTurnsUpAboutAsOften() {
        Map<String, Integer> offered = new HashMap<>();
        Set<String> none = Set.of();
        for (int i = 0; i < 4000; i++) {
            service.drawCandidates(none, none, null).forEach(s -> offered.merge(s.category(), 1, Integer::sum));
        }
        // 10 Christmas songs against 3 marches: Christmas comes up clearly more often (capped at once per offer).
        assertThat(offered.get("XMAS")).isGreaterThan(offered.get("MARCHES") * 3 / 2);
    }

    @Test
    void aMarchIsOnOfferAtLeastEveryFourthVote() {
        List<Boolean> marchOffered = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            State s = service.state(gameId, null);
            marchOffered.add(s.candidates().stream().anyMatch(c -> c.song().category().equals("MARCHES")));
            assertThat(s.candidates()).extracting(c -> c.song().category()).doesNotHaveDuplicates();
            service.report(gameId, s.nowPlaying().id(), Report.ENDED, null);
        }
        for (int i = 0; i + 4 <= marchOffered.size(); i++) {
            assertThat(marchOffered.subList(i, i + 4)).as("votes %d to %d", i + 1, i + 4).contains(true);
        }
    }

    @Test
    void aWeightedVoteCountsThreeAndBeatsTwoOrdinaryOnes() {
        State state = playing(200);
        List<String> offer = ids(state);
        vote(offer.get(0));
        vote(offer.get(0));
        State after = service.vote(gameId, UUID.randomUUID(), offer.get(1), 3);

        assertThat(after.candidates()).extracting(JukeboxService.Candidate::votes).containsExactly(2, 3, 0, 0);
        State next = service.report(gameId, state.nowPlaying().id(), Report.ENDED, null);
        assertThat(next.nowPlaying().id()).isEqualTo(offer.get(1));
    }

    @Test
    void playNowCutsTheSongShortAndStartsTheGivenOne() {
        State state = playing(200);
        String anthem = catalog.all().stream().filter(s -> !s.id().equals(state.nowPlaying().id()))
                .findFirst().orElseThrow().id();

        service.playNow(gameId, anthem);

        State now = service.state(gameId, null);
        assertThat(now.nowPlaying().id()).isEqualTo(anthem);
        assertThat(now.round().getNumber()).isEqualTo(2);
        assertThat(now.votingOpen()).isTrue();
        service.playNow(gameId, "not-a-song");   // unknown songs are ignored
        assertThat(service.state(gameId, null).nowPlaying().id()).isEqualTo(anthem);
    }

    @Test
    void mostVotesWins() {
        State state = playing(200);
        List<String> offer = ids(state);
        vote(offer.get(2));
        vote(offer.get(2));
        vote(offer.get(0));

        State next = service.report(gameId, state.nowPlaying().id(), Report.ENDED, null);

        assertThat(next.nowPlaying().id()).isEqualTo(offer.get(2));
        assertThat(next.round().getNumber()).isEqualTo(2);
    }

    @Test
    void aTieIsDrawnBetweenTheLeadersOnly() {
        State state = playing(200);
        List<String> offer = ids(state);
        vote(offer.get(1));
        vote(offer.get(3));

        random.next(0.99);   // the lot falls on the last of the leaders
        State next = service.report(gameId, state.nowPlaying().id(), Report.ENDED, null);
        assertThat(next.nowPlaying().id()).isEqualTo(offer.get(3));
    }

    @Test
    void withNoVotesEachOfTheFourHasTheSameChance() {
        double[] rolls = {0.0, 0.26, 0.51, 0.76};
        for (int pick = 0; pick < 4; pick++) {
            rounds.clear();
            votes.clear();
            State state = playing(200);
            random.next(rolls[pick]);
            State next = service.report(gameId, state.nowPlaying().id(), Report.ENDED, null);
            assertThat(next.nowPlaying().id()).isEqualTo(ids(state).get(pick));
        }
    }

    @Test
    void aNationMayChangeItsVoteButCountsOnce() {
        State state = playing(200);
        UUID me = UUID.randomUUID();
        service.vote(gameId, me, ids(state).get(0));
        State after = service.vote(gameId, me, ids(state).get(1));

        assertThat(after.myVote()).isEqualTo(ids(state).get(1));
        assertThat(after.candidates()).extracting(JukeboxService.Candidate::votes).containsExactly(0, 1, 0, 0);
    }

    @Test
    void theVoteClosesFifteenSecondsBeforeTheSongEnds() {
        State state = playing(200);
        assertThat(state.votingClosesAt()).isEqualTo(clock.instant().plusSeconds(185));

        clock.advance(Duration.ofSeconds(184));
        vote(ids(state).get(0));   // still open

        clock.advance(Duration.ofSeconds(1));
        State closed = service.state(gameId, null);
        assertThat(closed.votingOpen()).isFalse();
        assertThat(closed.next().id()).isEqualTo(ids(state).get(0));
        assertThatThrownBy(() -> vote(ids(state).get(1)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("closed");
    }

    @Test
    void onlyASongOnOfferCanBeVotedFor() {
        State state = playing(200);
        assertThatThrownBy(() -> vote(state.nowPlaying().id())).isInstanceOf(BadRequestException.class);
    }

    @Test
    void aReportAboutAnotherSongIsIgnored() {
        State state = playing(200);
        State same = service.report(gameId, "not-the-song", Report.ENDED, null);
        assertThat(same.round().getId()).isEqualTo(state.round().getId());

        service.report(gameId, state.nowPlaying().id(), Report.ENDED, null);
        State twice = service.report(gameId, state.nowPlaying().id(), Report.ENDED, null);   // a second screen
        assertThat(twice.round().getNumber()).isEqualTo(2);
    }

    @Test
    void aSongThatFailsToPlayIsSkippedAndNeverOfferedAgain() {
        State state = service.state(gameId, null);
        String broken = state.nowPlaying().id();

        State next = service.report(gameId, broken, Report.FAILED, null);
        assertThat(next.round().getNumber()).isEqualTo(2);

        for (int i = 0; i < 80; i++) {
            State s = service.state(gameId, null);
            assertThat(ids(s)).doesNotContain(broken);
            service.report(gameId, s.nowPlaying().id(), Report.ENDED, null);
        }
    }

    @Test
    void aSkippedSongMayComeBackLater() {
        State state = service.state(gameId, null);
        service.report(gameId, state.nowPlaying().id(), Report.SKIPPED, null);
        assertThat(failed).isEmpty();
    }

    @Test
    void recentlyPlayedSongsAreNotOfferedWhileOthersAreLeft() {
        List<String> marches = catalog.all().stream()
                .filter(s -> s.category().equals(JukeboxService.GUARANTEED_CATEGORY)).map(Song::id).toList();
        List<String> played = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            State s = service.state(gameId, null);
            played.add(s.nowPlaying().id());
            List<String> playedAgain = new ArrayList<>(ids(s));
            playedAgain.retainAll(played);
            // The one exception: once every march has played recently, the march guarantee offers one again.
            if (played.containsAll(marches)) {
                playedAgain.removeAll(marches);
            }
            assertThat(playedAgain).as("round %d offers a recently played song", i + 1).isEmpty();
            service.report(gameId, s.nowPlaying().id(), Report.ENDED, null);
        }
    }

    @Test
    void ifTheScreenNeverSaysTheSongEndedTheJukeboxMovesOnAMinuteLate() {
        State state = playing(120);
        clock.advance(Duration.ofSeconds(179));
        assertThat(service.state(gameId, null).round().getNumber()).isEqualTo(1);
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.state(gameId, null).round().getNumber()).isEqualTo(2);
        assertThat(service.state(gameId, null).nowPlaying().id()).isEqualTo(rounds.values().stream()
                .filter(r -> r.getNumber() == 1).findFirst().orElseThrow().getNextSongId());
        assertThat(state.round().getNumber()).isEqualTo(1);
    }

    @Test
    void theJukeboxStopsWhenTheGameIsOver() {
        State state = playing(200);
        game.setStatus(GameStatus.ENDED);

        assertThat(service.state(gameId, null).active()).isFalse();
        assertThatThrownBy(() -> vote(ids(state).get(0))).isInstanceOf(BadRequestException.class);
    }

    @Test
    void theMusicPlaysInTheLobbyAndWhilePaused() {
        game.setStatus(GameStatus.LOBBY);
        assertThat(playing(200).active()).isTrue();
        game.setStatus(GameStatus.PAUSED);
        assertThat(service.state(gameId, null).active()).isTrue();
    }

    @Test
    void withFewerThanFourCategoriesLeftTheOfferIsFilledUpAnyway() {
        Set<String> allButTwoCategories = catalog.all().stream()
                .filter(s -> !s.category().equals("XMAS") && !s.category().equals("ROCK"))
                .map(Song::id).collect(Collectors.toSet());
        List<Song> offer = service.drawCandidates(Set.of(), allButTwoCategories, null);
        assertThat(offer).hasSize(4).doesNotHaveDuplicates();
    }

    // ----- helpers -----

    /** The first round, with its song reported playing for {@code seconds}. */
    private State playing(int seconds) {
        State state = service.state(gameId, null);
        return service.report(gameId, state.nowPlaying().id(), Report.STARTED, seconds);
    }

    private void vote(String songId) {
        service.vote(gameId, UUID.randomUUID(), songId);
    }

    private static List<String> ids(State state) {
        return state.candidates().stream().map(c -> c.song().id()).toList();
    }

    /** Seeded random numbers, with the next few values set by a test when it needs a given outcome. */
    private static final class ScriptedRandom implements RandomSource {
        private final Random seeded;
        private final Deque<Double> queued = new ArrayDeque<>();

        ScriptedRandom(long seed) {
            seeded = new Random(seed);
        }

        void next(double value) {
            queued.add(value);
        }

        @Override
        public double nextDouble() {
            return queued.isEmpty() ? seeded.nextDouble() : queued.poll();
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
