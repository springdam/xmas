package com.xmas.game.engine.domain;

/**
 * Popularity runs from 0 up to a ceiling: 100, raised for a leader with Imperial Cult research by their cap bonus
 * (see ResearchModifierService.popularityCapBonus). The ceiling only stops gains: nothing pulls a leader who is
 * already above it back down, and losses stop only at 0.
 */
public final class Popularity {

    /** At 0 the people rise up and the government falls (see GameTickService). */
    public static final int MIN = 0;
    /** The ceiling without Imperial Cult. */
    public static final int MAX = 100;

    private Popularity() {
    }

    /** The highest popularity gains can bring a leader with this cap bonus to. */
    public static int cap(int capBonus) {
        return MAX + Math.max(0, capBonus);
    }

    /**
     * Popularity after a change of {@code delta}: never below 0, and a gain stops at the leader's cap (a leader
     * already above it, say after the cap was lowered, keeps what they have but gains nothing).
     */
    public static int change(int current, int delta, int capBonus) {
        int next = current + delta;
        if (delta > 0) {
            next = Math.min(next, Math.max(current, cap(capBonus)));
        }
        return Math.max(MIN, next);
    }

    /** Popularity after losing {@code amount}: never below 0, and the cap plays no part. */
    public static int lose(int current, int amount) {
        return Math.max(MIN, current - amount);
    }
}
