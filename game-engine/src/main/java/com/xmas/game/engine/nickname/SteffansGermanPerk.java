package com.xmas.game.engine.nickname;

import java.util.Locale;
import java.util.Set;

/**
 * A Christmas-party in-joke: when the player with the username "Steffanium" renames his nation to Germany, he gets
 * a German perk instead of the usual cost of a new name.
 *
 * <ul>
 *   <li>+5 popularity instead of -10, and no extra popularity damage afterwards;</li>
 *   <li>a veto in the UN (shown only on his own screen);</li>
 *   <li>his jukebox vote counts 3;</li>
 *   <li>the Deutschlandlied (full version) plays on the big screen at once.</li>
 * </ul>
 *
 * Nobody else gets it, whatever they call their nation.
 */
public final class SteffansGermanPerk {

    /** The only account that can get the perk. */
    public static final String USERNAME = "Steffanium";
    /** Names that count as Germany (compared without case, spaces or dashes). */
    public static final Set<String> GERMAN_NAMES = Set.of("tyskland", "germany", "deutschland");
    /** The anthem the jukebox plays when the perk kicks in (a song in jukebox-songs.json). */
    public static final String ANTHEM_SONG_ID = "cGpUP_jyqDE";
    public static final int POPULARITY_GAIN = 5;
    public static final int JUKEBOX_VOTE_WEIGHT = 3;

    private SteffansGermanPerk() {
    }

    /** Whether this account renaming its nation to this name gets the perk. */
    public static boolean applies(String username, String nickname) {
        return USERNAME.equalsIgnoreCase(username == null ? "" : username.trim())
                && GERMAN_NAMES.contains(normalise(nickname));
    }

    static String normalise(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[\\s\\-_.]", "");
    }
}
