package net.pcal.fastback.mod;

/**
 * Coalesces per-dimension Forge save events at the vanilla Minecraft 1.20.1
 * autosave cadence (6000 server ticks). The caller must only record saves
 * on the active server thread and consume them at the END of that tick.
 */
public final class AutosaveTickGate {
    private static final int AUTOSAVE_INTERVAL = 6000;
    private Integer pendingTick;

    public void recordSave(int tick) {
        if (tick > 0 && tick % AUTOSAVE_INTERVAL == 0) {
            pendingTick = tick;
        }
    }

    public boolean finishTick(int tick) {
        boolean notify = pendingTick != null && pendingTick == tick;
        pendingTick = null;
        return notify;
    }

    public void reset() {
        pendingTick = null;
    }
}
