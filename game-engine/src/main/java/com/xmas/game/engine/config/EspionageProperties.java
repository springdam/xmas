package com.xmas.game.engine.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "game.espionage")
public class EspionageProperties {

    /** Smoothing constant so a defender with zero counter-intel is not automatically breached. */
    private double baseResistance = 2.0;

    /** Fraction of the target's cash stolen on a successful heist. */
    private double heistCashFraction = 0.2;
    /** ...but never more than this many ticks of the target's income, so hoards aren't a jackpot. */
    private double heistMaxIncomeTicks = 24.0;

    /** Fraction of the target's military destroyed on a successful sabotage. */
    private double sabotageFraction = 0.15;

    /** Strike strength of a successful cyber attack: each building is destroyed with chance this × its fragility. */
    private double cyberFraction = 0.2;

    /**
     * Stoking an insurgency is a street battle between the attacker's spies and the target's secret
     * police, by headcount (no research). Each side loses its own count x this x the other side's
     * share x (0.5 + its own roll), which averages to the same number on both sides: an even trade,
     * so the op's fee is always the attacker's net cost. Higher means bloodier fighting.
     */
    private double insurgencyCasualtyScale = 0.3;

    /** Fraction of the target's cash lost when their leader is assassinated. */
    private double assassinationCashPenalty = 0.25;

    /** Defensive weight each protection asset adds against assassination. */
    private double ninjaBodyguardDefense = 5.0;
    private double doublegangerDefense = 3.0;

    /** On a failed operation, each spy is caught with chance spyCaptureRate * defense / (attack + defense). */
    private double spyCaptureRate = 0.5;
    /** How many nations a false flag points at when the spies are caught (the true sender may be one of them). */
    private int falseFlagSuspects = 4;
    /** Recon: range half-width fraction at zero clarity (tighter as clarity rises to 1). */
    private double reconMaxUncertainty = 0.5;
    /** Infiltrate Space Program: confidence added when the actor also watches from orbit (satellite intel). */
    private double satelliteSpaceIntelBonus = 0.2;
}
