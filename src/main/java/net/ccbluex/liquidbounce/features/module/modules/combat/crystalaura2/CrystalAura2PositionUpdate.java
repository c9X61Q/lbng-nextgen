package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

final class CrystalAura2PositionUpdate {
    private boolean pending;

    void request() {
        pending = true;
    }

    boolean consume(boolean rotationChanged) {
        boolean requested = pending;
        pending = false;
        return requested && rotationChanged;
    }

    void reset() {
        pending = false;
    }
}
