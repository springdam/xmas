package com.xmas.game.engine.domain;

import lombok.Getter;

/** What the UN can vote on. Targeted resolutions name one nation; the rest apply to everyone. */
@Getter
public enum UnResolutionType {
    CONDEMNATION("Formal Condemnation", true),
    ECONOMIC_SANCTIONS("Economic Sanctions", true),
    GLOBAL_CEASEFIRE("Global Ceasefire", false);

    private final String label;
    private final boolean targeted;

    UnResolutionType(String label, boolean targeted) {
        this.label = label;
        this.targeted = targeted;
    }
}
