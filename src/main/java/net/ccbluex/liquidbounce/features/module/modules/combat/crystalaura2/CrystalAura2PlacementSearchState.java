package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

final class CrystalAura2PlacementSearchState {
    boolean lowEfficiency;
    boolean noPlacement;
    boolean outOfRange;
    boolean blocked;

    void markOutOfRange() {
        outOfRange = true;
    }

    void markBlocked() {
        blocked = true;
    }

    void markNoPlacement() {
        noPlacement = true;
    }

    void markLowEfficiency() {
        lowEfficiency = true;
    }
}
