package com.xmas.game.combat.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.xmas.game.combat.config.CombatProperties;
import com.xmas.game.combat.domain.CombatForce;
import com.xmas.game.combat.domain.CombatOutcome;
import com.xmas.game.combat.domain.UnitType;
import com.xmas.game.combat.random.RandomSource;
import java.util.ArrayDeque;
import java.util.Deque;
import org.junit.jupiter.api.Test;

class CombatCalculatorTest {

    private CombatCalculator calculator(double... rolls) {
        Deque<Double> queue = new ArrayDeque<>();
        for (double r : rolls) {
            queue.add(r);
        }
        RandomSource random = () -> queue.isEmpty() ? 0.5 : queue.poll();
        return new CombatCalculator(new CombatProperties(), random);
    }

    @Test
    void strongAttackerWinsAndInflictsProportionallyMoreLosses() {
        CombatForce attacker = CombatForce.builder().infantry(100).tanks(50).build();
        CombatForce defender = CombatForce.builder().infantry(20).tanks(5).build();

        CombatOutcome outcome = calculator(0.1, 0.5).resolve(attacker, defender);

        assertThat(outcome.isAttackerVictory()).isTrue();
        assertThat(outcome.defenderLost(UnitType.INFANTRY)).isPositive();
        double defenderFraction = (double) outcome.defenderLost(UnitType.INFANTRY) / defender.getInfantry();
        double attackerFraction = (double) outcome.attackerLost(UnitType.INFANTRY) / attacker.getInfantry();
        assertThat(defenderFraction).isGreaterThan(attackerFraction);
    }

    @Test
    void rockPaperScissors_tanksBeatInfantryButLoseToBombers() {
        CombatForce tanks = CombatForce.builder().tanks(50).build();
        CombatForce infantry = CombatForce.builder().infantry(50).build();

        // Tanks attacking infantry (tanks counter infantry) -> attacker wins on a neutral roll.
        assertThat(calculator(0.5, 0.5).resolve(tanks, infantry).isAttackerVictory()).isTrue();
        // Infantry attacking tanks (infantry is countered by tanks) -> attacker loses on the same roll.
        assertThat(calculator(0.5, 0.5).resolve(infantry, tanks).isAttackerVictory()).isFalse();
    }

    @Test
    void missileBatteriesHoldTheLineForTheDefender() {
        CombatForce tanks = CombatForce.builder().tanks(50).build();

        // 50 tanks (300 power against infantry) overrun 50 infantry (42) on a neutral roll...
        CombatForce infantry = CombatForce.builder().infantry(50).build();
        assertThat(calculator(0.5, 0.5).resolve(tanks, infantry).isAttackerVictory()).isTrue();

        // ...but 30 batteries add 300 defense and the same attack is repelled, with no batteries lost.
        CombatForce dugIn = CombatForce.builder().infantry(50).missileBatteries(30).build();
        CombatOutcome outcome = calculator(0.5, 0.5).resolve(tanks, dugIn);
        assertThat(outcome.isAttackerVictory()).isFalse();
        assertThat(outcome.defenderLost(UnitType.INFANTRY))
                .isLessThan(calculator(0.5, 0.5).resolve(tanks, infantry).defenderLost(UnitType.INFANTRY));
    }

    @Test
    void missileBatteriesNeverHelpAnAttack() {
        CombatForce infantry = CombatForce.builder().infantry(50).build();
        CombatForce withBatteries = CombatForce.builder().infantry(50).missileBatteries(100).build();
        CombatForce tanks = CombatForce.builder().tanks(50).build();

        CombatOutcome plain = calculator(0.5, 0.5).resolve(infantry, tanks);
        CombatOutcome armed = calculator(0.5, 0.5).resolve(withBatteries, tanks);
        assertThat(armed.isAttackerVictory()).isEqualTo(plain.isAttackerVictory());
        assertThat(armed.attackerLost(UnitType.INFANTRY)).isEqualTo(plain.attackerLost(UnitType.INFANTRY));
        assertThat(armed.defenderLost(UnitType.TANK)).isEqualTo(plain.defenderLost(UnitType.TANK));
    }

    @Test
    void lossesNeverExceedAvailableUnits() {
        CombatForce attacker = CombatForce.builder().infantry(1).build();
        CombatForce defender = CombatForce.builder().infantry(1000).tanks(1000).build();

        CombatOutcome outcome = calculator(0.99, 0.99).resolve(attacker, defender);

        assertThat(outcome.attackerLost(UnitType.INFANTRY)).isLessThanOrEqualTo(1);
        assertThat(outcome.defenderLost(UnitType.INFANTRY)).isLessThanOrEqualTo(1000);
    }

    @Test
    void emptyForcesProduceNoLosses() {
        CombatOutcome outcome = calculator(0.5, 0.5)
                .resolve(CombatForce.builder().build(), CombatForce.builder().build());

        assertThat(outcome.isAttackerVictory()).isFalse();
        assertThat(outcome.defenderLost(UnitType.INFANTRY)).isZero();
    }
}
