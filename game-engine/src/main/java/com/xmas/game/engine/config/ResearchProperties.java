package com.xmas.game.engine.config;

import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Research modifiers, one value per level (index 0 = level 1). Techs that only unlock
 * something (nuclear program, stealth, special forces, satellite network) have no entry here.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "game.research")
public class ResearchProperties {

    /** Research labs: a nation starts with one (in game.nations.start) and may run this many at most. */
    private int maxResearchLabs = 5;
    /** Price of the 2nd, 3rd, ... lab; labs past the list reuse its last price. */
    private List<Long> researchLabPrices = List.of(75_000L, 150_000L, 300_000L, 600_000L);
    /** Build time of the 2nd, 3rd, ... lab at normal speed. */
    private List<Long> researchLabBuildMillis = List.of(120_000L, 180_000L, 240_000L, 300_000L);
    /** Each lab beyond the first cuts research time by this share (4 more labs: -30%). */
    private double researchLabTimeReduction = 0.075;

    /** RESEARCH_ADVANCED_FARMING: income multiplier. */
    private List<Double> economyMultiplier = List.of(1.10, 1.20, 1.35);

    /** RESEARCH_ADVANCED_WEAPONRY: attack-power multiplier. */
    private List<Double> combatMultiplier = List.of(1.15, 1.30, 1.50);

    /** RESEARCH_CRYPTOGRAPHY: espionage strength multiplier. */
    private List<Double> espionageMultiplier = List.of(1.3, 1.6, 2.0);

    /** RESEARCH_INDUSTRIAL_AUTOMATION: factory + robot-factory income multiplier. */
    private List<Double> industrialAutomationMultiplier = List.of(1.2, 1.4, 1.7);
    /** RESEARCH_CENTRAL_BANKING: bank income multiplier. */
    private List<Double> centralBankingMultiplier = List.of(1.2, 1.4, 1.7);
    /** RESEARCH_WAR_ECONOMY: income multiplier while at war with someone. */
    private List<Double> warEconomyMultiplier = List.of(1.15, 1.30, 1.50);
    /** RESEARCH_FORTIFICATIONS: defender combat-power multiplier. */
    private List<Double> fortificationsMultiplier = List.of(1.2, 1.4, 1.7);
    /** RESEARCH_MIRV: each launched warhead counts as this many. */
    private List<Integer> mirvWarheadMultiplier = List.of(2, 3, 4);
    /** RESEARCH_COUNTER_INTELLIGENCE_DOCTRINE: counter-intel effectiveness multiplier on defense. */
    private List<Double> counterIntelMultiplier = List.of(1.3, 1.6, 2.0);
    /** RESEARCH_PRAETORIAN_GUARD: leadership protection (defense score) multiplier. */
    private List<Double> praetorianGuardMultiplier = List.of(1.3, 1.6, 2.0);
    /** RESEARCH_MASS_MEDIA: parade/praise decay used instead of the base (higher = slower falloff). */
    private List<Double> massMediaDecay = List.of(0.75, 0.85, 0.92);
    /** RESEARCH_PROPAGANDA_MINISTRY: fraction of popularity damage you take from enemy actions. */
    private List<Double> propagandaDamageMultiplier = List.of(0.80, 0.60, 0.40);   // 20%, 40%, 60% less
    /** RESEARCH_IMPERIAL_CULT: points popularity may rise above 100 (it raises the ceiling, not popularity). */
    private List<Integer> imperialCultPopularityCap = List.of(20);
}
