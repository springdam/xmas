package com.xmas.game.engine.military;

import com.xmas.game.engine.config.UpkeepProperties;
import com.xmas.game.engine.entity.PlayerEspionageEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.stereotype.Service;

/**
 * Upkeep: every tick a nation pays for its infantry, tanks, stealth bombers, special ops and nuclear subs, and for its
 * spies and secret police. Defenses (batteries) and ninja bodyguards are free. A nation that can't pay loses a share
 * of each fighting unit type, and of its spies and police, to desertion (a submarine at sea has nowhere to desert to).
 */
@Service
@RequiredArgsConstructor
public class UpkeepService {

    private final UpkeepProperties properties;

    /** Units that walked off in one unpaid tick. */
    @Value
    public static class Deserters {
        int infantry;
        int tanks;
        int stealthBombers;
        int specialOps;
        int spies;
        int counterIntel;

        public boolean any() {
            return infantry + tanks + stealthBombers + specialOps + spies + counterIntel > 0;
        }
    }

    /** What the army and the intelligence services cost per tick, all told: what the tick charges. */
    public long perTick(PlayerMilitaryEntity military, PlayerEspionageEntity espionage) {
        return (military == null ? 0 : perTick(military)) + (espionage == null ? 0 : perTick(espionage));
    }

    /** What the spies and secret police cost per tick. */
    public long perTick(PlayerEspionageEntity espionage) {
        return espionage.getSpies() * properties.getSpy() + espionage.getCounterIntel() * properties.getCounterIntel();
    }

    /** What the army costs per tick. */
    public long perTick(PlayerMilitaryEntity military) {
        return military.getInfantry() * properties.getInfantry()
                + military.getTanks() * properties.getTank()
                + military.getStealthBombers() * properties.getStealthBomber()
                + military.getSpecialOps() * properties.getSpecialOps()
                + military.getNuclearSubs() * properties.getNuclearSub();
    }

    /**
     * Removes the deserting share of each unit type, spies and police included (at least one of any kind still
     * standing). Either side may be null (nothing of it to desert).
     */
    public Deserters desert(PlayerMilitaryEntity military, PlayerEspionageEntity espionage) {
        Deserters deserters = new Deserters(
                military == null ? 0 : deserting(military.getInfantry()),
                military == null ? 0 : deserting(military.getTanks()),
                military == null ? 0 : deserting(military.getStealthBombers()),
                military == null ? 0 : deserting(military.getSpecialOps()),
                espionage == null ? 0 : deserting(espionage.getSpies()),
                espionage == null ? 0 : deserting(espionage.getCounterIntel()));
        if (military != null) {
            military.setInfantry(military.getInfantry() - deserters.getInfantry());
            military.setTanks(military.getTanks() - deserters.getTanks());
            military.setStealthBombers(military.getStealthBombers() - deserters.getStealthBombers());
            military.setSpecialOps(military.getSpecialOps() - deserters.getSpecialOps());
        }
        if (espionage != null) {
            // Spies away on an operation may be among them: the operation goes ahead with those still on the books.
            espionage.setSpies(espionage.getSpies() - deserters.getSpies());
            espionage.setCounterIntel(espionage.getCounterIntel() - deserters.getCounterIntel());
        }
        return deserters;
    }

    private int deserting(int units) {
        return Math.min(units, (int) Math.ceil(units * properties.getDesertionFraction()));
    }
}
