package com.xmas.game.engine.diplomacy;

import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.engine.un.UnService;
import com.xmas.game.engine.worldevent.WorldEventService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Popularity boosts (parades, praise, aid) wear off: each one is scaled by decay^boostCount,
 * where the beneficiary's boost count grows with every boost and slowly recovers in the tick.
 * Parades also have a cooldown between them.
 */
@Service
@RequiredArgsConstructor
public class PopularityBoostService {

    private final PopularityProperties properties;
    private final ResearchModifierService researchModifierService;
    private final UnService unService;
    private final WorldEventService worldEventService;

    /** A boost of {@code baseBonus} after {@code boostCount} earlier ones, at {@code decayOwner}'s decay. */
    public int gain(int baseBonus, int boostCount, UUID decayOwner) {
        double decay = researchModifierService.paradePraiseDecay(decayOwner, properties.getParadePraiseDecay());
        return (int) Math.round(baseBonus * Math.pow(decay, boostCount));
    }

    /** A boost lifting {@code beneficiary}: weakened under a UN Asset Freeze, strengthened during a Christmas Truce. */
    public int gainFor(PlayerEntity beneficiary, int baseBonus, UUID decayOwner) {
        return (int) Math.round(gain(baseBonus, beneficiary.getPopularityBoostCount(), decayOwner)
                * unService.boostFactor(beneficiary) * worldEventService.boostFactor(beneficiary));
    }

    /** What the player's next parade would add to their popularity. */
    public int nextParadeGain(PlayerEntity player) {
        return gainFor(player, properties.getParadeBonus(), player.getId());
    }

    /** Parades the player may still hold before they must call an election. */
    public int paradesLeft(PlayerEntity player) {
        return Math.max(0, properties.getParadesPerElection() - player.getParadesSinceElection());
    }

    /** The first tick the player may hold a parade again (0 if they never held one). */
    public long paradeReadyAtTick(PlayerEntity player) {
        return player.getLastParadeTick() == null ? 0 : player.getLastParadeTick() + properties.getParadeCooldownTicks();
    }
}
