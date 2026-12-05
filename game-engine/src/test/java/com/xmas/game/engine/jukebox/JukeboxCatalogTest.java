package com.xmas.game.engine.jukebox;

import static org.assertj.core.api.Assertions.assertThat;

import com.xmas.game.engine.jukebox.JukeboxCatalog.Song;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class JukeboxCatalogTest {

    private final List<Song> songs = new JukeboxCatalog().all();

    @Test
    void theShippedSongListLoads() {
        assertThat(songs).hasSizeGreaterThanOrEqualTo(100);
        assertThat(songs).allSatisfy(s -> {
            assertThat(s.id()).matches("[A-Za-z0-9_-]{11}");   // a YouTube video id
            assertThat(s.title()).isNotBlank();
            assertThat(s.artist()).isNotBlank();
        });
    }

    @Test
    void thereAreEnoughCategoriesForFourDifferentOnesInEveryVote() {
        Map<String, Long> perCategory = songs.stream().collect(Collectors.groupingBy(Song::category, Collectors.counting()));
        assertThat(perCategory).hasSizeGreaterThanOrEqualTo(JukeboxService.CHOICES + 2);
        assertThat(perCategory.values()).allSatisfy(n -> assertThat(n).isGreaterThanOrEqualTo(5));
    }
}
