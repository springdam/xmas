package com.xmas.game.engine.config;

import com.xmas.game.common.domain.Nation;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** The UN: how proposals are filed and voted on, and how strong each resolution is. Times are in ticks. */
@Getter
@Setter
@ConfigurationProperties(prefix = "game.un")
public class UnProperties {

    /** Permanent members: a nation held by a standing player can veto any proposal. */
    private List<Nation> vetoNations = List.of(Nation.USA, Nation.UK, Nation.FRANCE, Nation.CHINA, Nation.RUSSIA);
    /** How long a vote stays open (120 ticks = 10 minutes at 5 s a tick). */
    private long votingTicks = 120;
    /** Cash the proposer pays to put a resolution to the vote. */
    private long filingFee = 10_000;
    /** After its last proposal closes, a nation waits this long before filing another. */
    private long proposalCooldownTicks = 60;
    /** Proposals that may be open in one game at the same time. */
    private int maxOpenProposals = 3;
    /** Share of standing nations that must vote (abstaining counts) for a proposal to pass. */
    private double quorum = 0.5;
    /** Popularity a nation loses each time it uses its veto. */
    private int vetoPopularityCost = 5;
    /**
     * Popularity the proposer loses when the UN votes its proposal down (more against than for). A proposal that
     * fails for too few votes, is vetoed or is dropped costs nothing.
     */
    private int rejectedProposalPenalty = 3;

    private int condemnationPopularityPenalty = 15;
    /** Income multiplier while sanctioned, and for how long. */
    private double sanctionsIncomeFactor = 0.75;
    private long sanctionsTicks = 300;
    private long ceasefireTicks = 120;
    private long armsEmbargoTicks = 240;
    private long nonProliferationTicks = 360;
    /** Share of its cash every other standing nation pays into an aid package. */
    private double aidShare = 0.02;
    private long peacekeepingTicks = 120;
    private long assetFreezeTicks = 240;
    /** Parades and praise for a frozen nation are scaled by this. */
    private double assetFreezeBoostFactor = 0.5;
    private long espionageConventionTicks = 180;
    private long spaceMoratoriumTicks = 180;
}
