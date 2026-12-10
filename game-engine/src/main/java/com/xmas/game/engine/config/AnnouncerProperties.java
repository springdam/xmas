package com.xmas.game.engine.config;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The stadium announcer on the observer screen: a line spoken by an ElevenLabs voice when a player joins the lobby.
 * Without an API key there is no voice (the screen still shows the announcement).
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "game.announcer")
public class AnnouncerProperties {

    /** The ElevenLabs API key; blank switches the voice off. Set it through the ELEVENLABS_API_KEY variable. */
    private String apiKey = "";
    private String baseUrl = "https://api.elevenlabs.io";
    /** ElevenLabs' "Clyde": gravelly and deep, before the observer screen deepens it further. */
    private String voiceId = "2EiwWnXFnvU5JabPnv8n";
    private String modelId = "eleven_multilingual_v2";
    /** The welcomes, each with %s for the player's name; one is picked at random, never the same twice running. */
    private List<String> joinLines = new ArrayList<>(List.of("Give a hand to player %s, who just joined the game!!!"));
    private double stability = 0.35;
    private double similarityBoost = 0.85;
    private double style = 0.8;
    /** Clips kept in memory (one per name); the oldest are dropped past this. */
    private int cacheSize = 200;
}
