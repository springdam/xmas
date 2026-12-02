package com.xmas.game.engine.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PopularityTest {

    @Test
    void theCeilingIsOneHundredPlusTheImperialCultBonus() {
        assertThat(Popularity.cap(0)).isEqualTo(100);
        assertThat(Popularity.cap(20)).isEqualTo(120);
        assertThat(Popularity.cap(-5)).isEqualTo(100);   // a bonus can never lower the ceiling
    }

    @Test
    void gainsStopAtTheCeiling() {
        assertThat(Popularity.change(97, 6, 0)).isEqualTo(100);
        assertThat(Popularity.change(97, 6, 20)).isEqualTo(103);
        assertThat(Popularity.change(117, 6, 20)).isEqualTo(120);
        assertThat(Popularity.change(120, 6, 20)).isEqualTo(120);
    }

    @Test
    void aLeaderAboveTheCeilingKeepsWhatTheyHaveButGainsNothing() {
        // The admin lowered the Imperial Cult bonus from 20 to 10 while this leader stood at 118.
        assertThat(Popularity.change(118, 6, 10)).isEqualTo(118);
        assertThat(Popularity.change(118, -3, 10)).isEqualTo(115);
    }

    @Test
    void lossesStopOnlyAtZeroAndNeverSnapToTheCeiling() {
        assertThat(Popularity.lose(115, 3)).isEqualTo(112);
        assertThat(Popularity.lose(5, 10)).isZero();
        assertThat(Popularity.change(5, -10, 20)).isZero();
    }
}
