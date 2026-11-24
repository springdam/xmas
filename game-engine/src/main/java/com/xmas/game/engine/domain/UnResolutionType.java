package com.xmas.game.engine.domain;

import lombok.Getter;

/**
 * What the UN can vote on. Targeted resolutions name one nation; a repeal names a resolution in
 * force; the rest apply to everyone.
 */
@Getter
public enum UnResolutionType {
    CONDEMNATION("Formal Condemnation", true),
    ECONOMIC_SANCTIONS("Economic Sanctions", true),
    GLOBAL_CEASEFIRE("Global Ceasefire", false),
    ARMS_EMBARGO("Arms Embargo", true),
    NUCLEAR_NON_PROLIFERATION("Nuclear Non-Proliferation Order", true),
    AID_PACKAGE("UN Aid Package", true),
    PEACEKEEPING_MISSION("Peacekeeping Mission", true),
    ASSET_FREEZE("Asset Freeze", true),
    ESPIONAGE_CONVENTION("Espionage Convention", true),
    SPACE_MORATORIUM("Space Race Moratorium", true),
    REPEAL("Repeal", false);

    private final String label;
    private final boolean targeted;

    UnResolutionType(String label, boolean targeted) {
        this.label = label;
        this.targeted = targeted;
    }

    /** How the title names the nation: help is "for" it, everything else "against" it. */
    public String preposition() {
        return this == AID_PACKAGE || this == PEACEKEEPING_MISSION ? "for" : "against";
    }

    /** Whether the proposal names a resolution in force rather than a nation. */
    public boolean targetsResolution() {
        return this == REPEAL;
    }
}
