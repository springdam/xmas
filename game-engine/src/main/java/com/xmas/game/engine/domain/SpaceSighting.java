package com.xmas.game.engine.domain;

/**
 * What a spy satellite can make out of a rival's Mars programme from orbit: the hardware on the
 * pad, not the details. Spies (Infiltrate Space Program) learn the exact count and current work.
 */
public enum SpaceSighting {
    /** No launch tower: no sign of a programme. */
    NONE,
    /** A launch tower and nothing else yet. */
    LAUNCH_TOWER,
    /** 2-4 of the 10 parts. */
    EARLY,
    /** 5-7 of the 10 parts. */
    HALFWAY,
    /** 8-9 of the 10 parts. */
    NEARLY_DONE,
    /** Every part built: the ship can launch at any moment. */
    READY;

    /** The sighting for a programme with {@code built} of {@code total} parts. */
    public static SpaceSighting of(int built, int total) {
        if (built <= 0) {
            return NONE;
        }
        if (built >= total) {
            return READY;
        }
        if (built == 1) {
            return LAUNCH_TOWER;
        }
        if (built <= 4) {
            return EARLY;
        }
        return built <= 7 ? HALFWAY : NEARLY_DONE;
    }
}
