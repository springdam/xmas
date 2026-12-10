package com.xmas.game.actions.domain;

import lombok.Getter;

@Getter
public enum ActionType {

    BUILD_FARM(ActionCategory.ECONOMY),
    BUILD_FACTORY(ActionCategory.ECONOMY),
    BUILD_ROBOT_FACTORY(ActionCategory.ECONOMY),
    BUILD_BANK(ActionCategory.ECONOMY),
    BUILD_RESEARCH_LAB(ActionCategory.ECONOMY),
    RECLAIM_LAND(ActionCategory.ECONOMY),
    BUILD_MONUMENT(ActionCategory.ECONOMY),
    BUILD_EARLY_WARNING_RADAR(ActionCategory.ECONOMY),
    DEMOLISH_FARM(ActionCategory.ECONOMY),
    DEMOLISH_FACTORY(ActionCategory.ECONOMY),
    DEMOLISH_ROBOT_FACTORY(ActionCategory.ECONOMY),
    DEMOLISH_BANK(ActionCategory.ECONOMY),
    // Scrapping the sub: not an ARMY action, so arms embargoes and steel shortages never stop it.
    DEMOLISH_NUCLEAR_SUB(ActionCategory.ECONOMY),
    DEMOLISH_AIR_DEFENSE_BATTERY(ActionCategory.ECONOMY),

    RECRUIT_INFANTRY(ActionCategory.ARMY),
    RECRUIT_TANK(ActionCategory.ARMY),
    BUILD_MISSILE_BATTERY(ActionCategory.ARMY),   // shown to players as "defensive drone unit"
    BUILD_AIR_DEFENSE_BATTERY(ActionCategory.ARMY),
    BUILD_STEALTH_BOMBER(ActionCategory.ARMY),
    RECRUIT_SPECIAL_OPS(ActionCategory.ARMY),
    BUILD_NUCLEAR_SUB(ActionCategory.ARMY),       // never fights: a fallen nation's last strike

    BUILD_ESPIONAGE_SATELLITE(ActionCategory.SPECIAL_WEAPONS),
    POINT_SATELLITE(ActionCategory.SPECIAL_WEAPONS),
    RELEASE_SATELLITE(ActionCategory.SPECIAL_WEAPONS),
    LAUNCH_ASAT(ActionCategory.SPECIAL_WEAPONS),
    BUILD_NUKE(ActionCategory.SPECIAL_WEAPONS),
    BUILD_FUSION_NUKE(ActionCategory.SPECIAL_WEAPONS),

    HIRE_SPIES(ActionCategory.ESPIONAGE),
    HIRE_COUNTER_INTEL(ActionCategory.ESPIONAGE),
    PERFORM_CYBER_ATTACK(ActionCategory.ESPIONAGE),
    PERFORM_SABOTAGE(ActionCategory.ESPIONAGE),
    PERFORM_HEIST(ActionCategory.ESPIONAGE),
    STEAL_TECHNOLOGY(ActionCategory.ESPIONAGE),
    GATHER_INTELLIGENCE(ActionCategory.ESPIONAGE),
    INFILTRATE_SPACE_PROGRAM(ActionCategory.ESPIONAGE),
    ASSASSINATE_LEADER(ActionCategory.ESPIONAGE),
    VANDALIZE_PALACE(ActionCategory.ESPIONAGE),
    TOPPLE_MONUMENT(ActionCategory.ESPIONAGE),
    STOKE_INSURGENCY(ActionCategory.ESPIONAGE),

    HIRE_DOUBLEGANGER(ActionCategory.PERSONAL_PROTECTION),
    BUILD_SECRET_BUNKER(ActionCategory.PERSONAL_PROTECTION),
    HIRE_NINJA_BODYGUARDS(ActionCategory.PERSONAL_PROTECTION),

    RESEARCH_ADVANCED_FARMING(ActionCategory.RESEARCH),
    RESEARCH_ADVANCED_WEAPONRY(ActionCategory.RESEARCH),
    RESEARCH_CRYPTOGRAPHY(ActionCategory.RESEARCH),
    RESEARCH_NUCLEAR_PROGRAM(ActionCategory.RESEARCH),
    RESEARCH_THERMONUCLEAR_PROGRAM(ActionCategory.RESEARCH),
    RESEARCH_SATELLITE_NETWORK(ActionCategory.RESEARCH),
    RESEARCH_ASAT_PROGRAM(ActionCategory.RESEARCH),
    RESEARCH_INDUSTRIAL_AUTOMATION(ActionCategory.RESEARCH),
    RESEARCH_CENTRAL_BANKING(ActionCategory.RESEARCH),
    RESEARCH_WAR_ECONOMY(ActionCategory.RESEARCH),
    RESEARCH_FORTIFICATIONS(ActionCategory.RESEARCH),
    RESEARCH_MIRV(ActionCategory.RESEARCH),
    RESEARCH_COUNTER_INTELLIGENCE_DOCTRINE(ActionCategory.RESEARCH),
    RESEARCH_PRAETORIAN_GUARD(ActionCategory.RESEARCH),
    RESEARCH_MASS_MEDIA(ActionCategory.RESEARCH),
    RESEARCH_PROPAGANDA_MINISTRY(ActionCategory.RESEARCH),
    RESEARCH_IMPERIAL_CULT(ActionCategory.RESEARCH),
    RESEARCH_NUCLEAR_SUBMARINES(ActionCategory.RESEARCH),

    DECLARE_WAR(ActionCategory.DIPLOMACY),
    DECLARE_PEACE(ActionCategory.DIPLOMACY),
    SEND_MONEY(ActionCategory.DIPLOMACY),
    TRANSFER_TECHNOLOGY(ActionCategory.DIPLOMACY),
    HOLD_PARADE(ActionCategory.DIPLOMACY),
    PRAISE_LEADER(ActionCategory.DIPLOMACY),
    HOLD_ELECTION(ActionCategory.DIPLOMACY),
    HOLD_FEAST(ActionCategory.DIPLOMACY),
    SET_DEFCON(ActionCategory.DIPLOMACY),         // quantity is the level, 5 (peace) to 1 (war is imminent); for show only
    CREATE_ALLIANCE(ActionCategory.DIPLOMACY),    // takes an alliance name
    JOIN_ALLIANCE(ActionCategory.DIPLOMACY),      // takes an alliance id; waits for the leader's approval
    ATTACK(ActionCategory.DIPLOMACY),
    SPECIAL_WEAPON_ATTACK(ActionCategory.DIPLOMACY),
    THERMONUCLEAR_STRIKE(ActionCategory.DIPLOMACY),

    SPACE_LAUNCH_TOWER(ActionCategory.SPACE),
    SPACE_ENGINES(ActionCategory.SPACE),
    SPACE_FIRST_STAGE(ActionCategory.SPACE),
    SPACE_SECOND_STAGE(ActionCategory.SPACE),
    SPACE_THIRD_STAGE(ActionCategory.SPACE),
    SPACE_PRIMARY_BOOSTERS(ActionCategory.SPACE),
    SPACE_SECONDARY_BOOSTERS(ActionCategory.SPACE),
    SPACE_COMMAND_MODULE(ActionCategory.SPACE),
    SPACE_LANDING_MODULE(ActionCategory.SPACE),
    SPACE_SUPPORT_MODULE(ActionCategory.SPACE),
    SPACE_LAUNCH(ActionCategory.SPACE);

    private final ActionCategory category;

    ActionType(ActionCategory category) {
        this.category = category;
    }

    /**
     * Spy operations that can fly a false flag: if the spies are caught, the evidence points to a handful of
     * random nations instead of the true sender. Stoking an insurgency never fails, so it has none.
     */
    public boolean supportsFalseFlag() {
        return switch (this) {
            case PERFORM_HEIST, PERFORM_SABOTAGE, PERFORM_CYBER_ATTACK, STEAL_TECHNOLOGY, GATHER_INTELLIGENCE,
                 INFILTRATE_SPACE_PROGRAM, ASSASSINATE_LEADER, VANDALIZE_PALACE, TOPPLE_MONUMENT -> true;
            default -> false;
        };
    }

    /** A launch of warheads at a rival: fission or fusion. */
    public boolean isNuclearStrike() {
        return this == SPECIAL_WEAPON_ATTACK || this == THERMONUCLEAR_STRIKE;
    }

    /** The quantity when a request gives none: an attack's is the share of the army sent, all of it by default. */
    public int defaultQuantity() {
        return this == ATTACK ? 100 : 1;
    }

    /**
     * Building an economy building, or an ICBM/nuke defence battery, takes a plot of the nation's land (demolishing
     * frees one).
     */
    public boolean usesLand() {
        return this == BUILD_FARM || this == BUILD_FACTORY || this == BUILD_ROBOT_FACTORY || this == BUILD_BANK
                || this == BUILD_RESEARCH_LAB || this == BUILD_AIR_DEFENSE_BATTERY;
    }
}
