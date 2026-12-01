package com.xmas.game.actions.espionage;

/**
 * What a spy operation was ordered with: how many spies it sends (only they count towards the odds and only
 * they can be caught) and whether it flies a false flag.
 */
public record SpyOrder(int spies, boolean falseFlag) {

    /** Every spy the nation has (capped at what is left when the operation resolves). */
    public static SpyOrder everySpy(boolean falseFlag) {
        return new SpyOrder(Integer.MAX_VALUE, falseFlag);
    }
}
