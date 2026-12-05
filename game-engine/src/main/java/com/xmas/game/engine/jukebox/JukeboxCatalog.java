package com.xmas.game.engine.jukebox;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

/**
 * The songs the UN jukebox can play (jukebox-songs.json on the classpath): YouTube videos, each in a category.
 * A song's id is its YouTube video id.
 */
@Slf4j
@Component
public class JukeboxCatalog {

    static final String RESOURCE = "jukebox-songs.json";

    /** One song: what the screens show, and the video the observer screen plays. */
    public record Song(String id, String category, String categoryLabel, String artist, String title) {
    }

    private final Map<String, Song> songs;

    public JukeboxCatalog() {
        this(load());
    }

    JukeboxCatalog(List<Song> songs) {
        Map<String, Song> byId = new LinkedHashMap<>();
        songs.forEach(s -> byId.putIfAbsent(s.id(), s));
        this.songs = Collections.unmodifiableMap(byId);
        log.info("Loaded {} jukebox songs", byId.size());
    }

    public List<Song> all() {
        return List.copyOf(songs.values());
    }

    public Optional<Song> find(String id) {
        return Optional.ofNullable(id).map(songs::get);
    }

    private static List<Song> load() {
        try (InputStream in = JukeboxCatalog.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                log.warn("No {} on the classpath: the jukebox has no songs", RESOURCE);
                return List.of();
            }
            Object parsed = new Yaml().load(in);   // JSON is YAML
            List<Song> list = new ArrayList<>();
            if (parsed instanceof List<?> items) {
                for (Object item : items) {
                    if (item instanceof Map<?, ?> map) {
                        Song song = parse(map);
                        if (song != null) {
                            list.add(song);
                        }
                    }
                }
            }
            return list;
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read {}: {}", RESOURCE, e.getMessage());
            return List.of();
        }
    }

    private static Song parse(Map<?, ?> map) {
        String id = text(map, "youtubeId");
        String category = text(map, "category");
        String title = text(map, "title");
        if (id == null || category == null || title == null || id.length() > 32) {
            log.warn("Skipping a song in {}: it needs youtubeId, category and title", RESOURCE);
            return null;
        }
        String label = text(map, "categoryLabel");
        String artist = text(map, "artist");
        return new Song(id, category, label == null ? category : label, artist == null ? "" : artist, title);
    }

    private static String text(Map<?, ?> map, String key) {
        Object value = map.get(key);
        return value == null || value.toString().isBlank() ? null : value.toString().trim();
    }
}
