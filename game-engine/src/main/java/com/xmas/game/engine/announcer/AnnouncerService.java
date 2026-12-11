package com.xmas.game.engine.announcer;

import com.xmas.game.engine.config.AnnouncerProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Speaks the stadium announcer's lines through ElevenLabs. Each line is fetched once and kept in memory, so a name
 * costs one request however often it is announced. The key is the observer's own when their screen sends one (it is
 * used for that request only, and never stored or logged), otherwise the server's. Without any key, or if ElevenLabs
 * fails, there is no clip.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnnouncerService {

    private final AnnouncerProperties properties;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Map<String, byte[]> cache = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > properties.getCacheSize();
        }
    });

    /** What the announcer says, and the clip of it being said. */
    public record Announcement(String text, byte[] mp3) {
    }

    private int lastLine = -1;

    /** Whether there is a voice: the observer's key (if it looks like one) or the server's. */
    public boolean enabled(String observerKey) {
        return key(observerKey) != null;
    }

    /** The key to speak with: the observer's when it looks like an ElevenLabs key, otherwise the server's, or null. */
    private String key(String observerKey) {
        if (looksLikeKey(observerKey)) {
            return observerKey.strip();
        }
        String own = properties.getApiKey();
        return own == null || own.isBlank() ? null : own;
    }

    /** A plausible API key: letters, digits, '_' and '-' only, so it is safe to put in a request header. */
    static boolean looksLikeKey(String key) {
        return key != null && key.strip().matches("[A-Za-z0-9_-]{16,200}");
    }

    /** One of the welcomes ("Make some noise for ALICE!!!") with its clip, if there is a voice. */
    public Optional<Announcement> joinAnnouncement(String name, String observerKey) {
        List<String> lines = properties.getJoinLines();
        String key = key(observerKey);
        if (key == null || name == null || name.isBlank() || lines == null || lines.isEmpty()) {
            return Optional.empty();
        }
        String text = lines.get(pickLine(lines.size())).formatted(name.strip());
        byte[] clip = cache.get(text);
        if (clip == null) {
            try {
                clip = speak(text, key);
            } catch (IOException e) {
                log.warn("The announcer could not get a clip from ElevenLabs: {}", e.getMessage());
                return Optional.empty();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            cache.put(text, clip);
        }
        return Optional.of(new Announcement(text, clip));
    }

    /** A random line, never the one used last time (when there is a choice). */
    synchronized int pickLine(int count) {
        int pick = ThreadLocalRandom.current().nextInt(count);
        if (count > 1 && pick == lastLine) {
            pick = (pick + 1 + ThreadLocalRandom.current().nextInt(count - 1)) % count;
        }
        lastLine = pick;
        return pick;
    }

    /** One text-to-speech request: the line in the configured voice, as an MP3, paid for by this key. */
    protected byte[] speak(String text, String key) throws IOException, InterruptedException {
        String body = String.format(Locale.ROOT,
                "{\"text\":%s,\"model_id\":%s,\"voice_settings\":{\"stability\":%.2f,\"similarity_boost\":%.2f,"
                        + "\"style\":%.2f,\"use_speaker_boost\":true}}",
                json(text), json(properties.getModelId()), properties.getStability(), properties.getSimilarityBoost(),
                properties.getStyle());
        HttpRequest request = HttpRequest.newBuilder(URI.create("%s/v1/text-to-speech/%s?output_format=mp3_44100_128"
                        .formatted(properties.getBaseUrl(), properties.getVoiceId())))
                .timeout(Duration.ofSeconds(30))
                .header("xi-api-key", key)
                .header("Content-Type", "application/json")
                .header("Accept", "audio/mpeg")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP %d: %s".formatted(response.statusCode(),
                    new String(response.body(), 0, Math.min(200, response.body().length))));
        }
        return response.body();
    }

    /** A JSON string literal. */
    static String json(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append("\\u%04x".formatted((int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
