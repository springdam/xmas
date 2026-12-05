package com.xmas.game.engine.mapper;

import com.xmas.game.engine.api.model.JukeboxCandidate;
import com.xmas.game.engine.api.model.JukeboxSong;
import com.xmas.game.engine.api.model.JukeboxState;
import com.xmas.game.engine.jukebox.JukeboxCatalog.Song;
import com.xmas.game.engine.jukebox.JukeboxService;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

public final class JukeboxMapper {

    private JukeboxMapper() {
    }

    public static JukeboxState toState(JukeboxService.State state) {
        return new JukeboxState()
                .active(state.active())
                .roundId(state.round().getId())
                .nowPlaying(toSong(state.nowPlaying()))
                .startedAt(time(state.round().getStartedAt()))
                .durationSeconds(state.round().getDurationSeconds())
                .votingOpen(state.votingOpen())
                .votingClosesAt(time(state.votingClosesAt()))
                .candidates(state.candidates().stream()
                        .map(c -> new JukeboxCandidate().song(toSong(c.song())).votes(c.votes()))
                        .toList())
                .next(toSong(state.next()))
                .myVote(state.myVote())
                .serverTime(time(state.now()));
    }

    private static JukeboxSong toSong(Song song) {
        if (song == null) {
            return null;
        }
        return new JukeboxSong()
                .id(song.id())
                .category(song.category())
                .categoryLabel(song.categoryLabel())
                .artist(song.artist())
                .title(song.title());
    }

    private static OffsetDateTime time(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
