package com.xmas.game.actions.specialweapon;

import java.util.UUID;

/**
 * Seam for nuclear strikes (fission or fusion warheads). The engine implementation runs each warhead
 * against the target's ICBM/nuke defence batteries as they stand when the warheads arrive, applies destruction
 * for those that land and records a public news event. The warheads left the stockpile at launch.
 */
public interface SpecialWeaponResolver {

    void launch(UUID actorPlayerId, UUID targetPlayerId, int warheads, boolean fusion);
}
