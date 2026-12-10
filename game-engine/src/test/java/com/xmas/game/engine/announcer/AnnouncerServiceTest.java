package com.xmas.game.engine.announcer;

import static org.assertj.core.api.Assertions.assertThat;

import com.xmas.game.engine.config.AnnouncerProperties;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AnnouncerServiceTest {

    private final List<String> spoken = new ArrayList<>();

    private AnnouncerService announcer(String apiKey) {
        AnnouncerProperties properties = new AnnouncerProperties();
        properties.setApiKey(apiKey);
        return new AnnouncerService(properties) {
            @Override
            protected byte[] speak(String text) {
                spoken.add(text);
                return text.getBytes();
            }
        };
    }

    @Test
    void speaksTheJoinLineOncePerName() {
        AnnouncerService announcer = announcer("key");

        assertThat(announcer.joinAnnouncement("Steffanium")).get()
                .extracting(AnnouncerService.Announcement::text)
                .isEqualTo("Give a hand to player Steffanium, who just joined the game!!!");
        assertThat(announcer.joinAnnouncement("Steffanium")).isPresent();   // from the cache
        assertThat(announcer.joinAnnouncement("Gunder")).isPresent();

        assertThat(spoken).containsExactly(
                "Give a hand to player Steffanium, who just joined the game!!!",
                "Give a hand to player Gunder, who just joined the game!!!");
    }

    @Test
    void picksAmongTheWelcomesNeverTheSameTwiceRunning() {
        AnnouncerProperties properties = new AnnouncerProperties();
        properties.setApiKey("key");
        properties.setJoinLines(List.of("Hail %s!", "Make some noise for %s!", "Here comes %s!"));
        AnnouncerService announcer = new AnnouncerService(properties) {
            @Override
            protected byte[] speak(String text) {
                return text.getBytes();
            }
        };

        Set<String> heard = new HashSet<>();
        String previous = null;
        for (int i = 0; i < 60; i++) {
            String text = announcer.joinAnnouncement("Gunder").orElseThrow().text();
            assertThat(text).isNotEqualTo(previous).contains("Gunder");
            heard.add(text);
            previous = text;
        }
        assertThat(heard).hasSize(3);
    }

    @Test
    void noKeyNoVoice() {
        AnnouncerService announcer = announcer("");

        assertThat(announcer.enabled()).isFalse();
        assertThat(announcer.joinAnnouncement("Steffanium")).isEmpty();
        assertThat(spoken).isEmpty();
    }

    @Test
    void aFailedRequestGivesNoClipAndIsTriedAgainNextTime() {
        AnnouncerProperties properties = new AnnouncerProperties();
        properties.setApiKey("key");
        int[] calls = {0};
        AnnouncerService announcer = new AnnouncerService(properties) {
            @Override
            protected byte[] speak(String text) throws IOException {
                calls[0]++;
                throw new IOException("HTTP 401");
            }
        };

        assertThat(announcer.joinAnnouncement("Ansban")).isEmpty();
        assertThat(announcer.joinAnnouncement("Ansban")).isEmpty();
        assertThat(calls[0]).isEqualTo(2);
    }

    @Test
    void namesAreSafelyQuotedInTheRequest() {
        assertThat(AnnouncerService.json("Mr \"Boom\" \\ 1")).isEqualTo("\"Mr \\\"Boom\\\" \\\\ 1\"");
    }
}
