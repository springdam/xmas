package com.xmas.game.engine.economy;

/** Multipliers on what each kind of building yields (world events nudge these). */
public record YieldFactors(double farms, double factories, double robotFactories, double banks) {

    public static final YieldFactors NONE = new YieldFactors(1, 1, 1, 1);

    public YieldFactors times(YieldFactors other) {
        return new YieldFactors(farms * other.farms, factories * other.factories,
                robotFactories * other.robotFactories, banks * other.banks);
    }
}
