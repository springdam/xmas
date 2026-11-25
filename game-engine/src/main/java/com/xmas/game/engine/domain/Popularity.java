package com.xmas.game.engine.domain;

public final class Popularity {

    /** At 0 the people rise up and the government falls (see GameTickService). */
    public static final int MIN = 0;
    public static final int MAX = 100;

    private Popularity() {
    }

    public static int clamp(int value) {
        return Math.max(MIN, Math.min(MAX, value));
    }
}
