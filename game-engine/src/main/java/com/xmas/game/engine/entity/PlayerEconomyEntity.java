package com.xmas.game.engine.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "player_economy")
public class PlayerEconomyEntity {

    @Id
    @Column(name = "player_id", nullable = false, updatable = false)
    private UUID playerId;

    @Column(name = "farms", nullable = false)
    private int farms;

    @Column(name = "factories", nullable = false)
    private int factories;

    @Column(name = "robot_factories", nullable = false)
    private int robotFactories;

    @Column(name = "banks", nullable = false)
    private int banks;

    /** Research labs: one research project at a time per lab, and faster research. Each takes a plot. */
    @Column(name = "research_labs", nullable = false)
    private int researchLabs;

    /** Plots won (+) or lost (-) in battle, on top of the starting land. */
    @Column(name = "land_change", nullable = false)
    private int landChange;

    /** Plots reclaimed from the sea, on top of the starting land. */
    @Column(name = "land_reclaimed", nullable = false)
    private int landReclaimed;

    /** Monuments for the masses: each raises the popularity the people settle at. They take no land. */
    @Column(name = "monuments", nullable = false)
    private int monuments;

    /** Early warning radars: strikes and attacks on this nation land later. They take no land. */
    @Column(name = "early_warning_radars", nullable = false)
    private int earlyWarningRadars;

    /** All the land the nation has: the start, plus reclaimed plots, plus or minus plots won or lost in battle. */
    public int land(int startingLand) {
        return startingLand + landChange + landReclaimed;
    }
}
