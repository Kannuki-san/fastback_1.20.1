package net.pcal.fastback.mod;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AutosaveTickGateTest {
    @Test
    void coalescesAllDimensionsIntoOneNotification() {
        AutosaveTickGate gate = new AutosaveTickGate();
        for (int i = 0; i < 28; i++) gate.recordSave(6000);
        assertTrue(gate.finishTick(6000));
        assertFalse(gate.finishTick(6000));
        gate.recordSave(12000);
        assertTrue(gate.finishTick(12000));
    }

    @Test
    void ignoresNonAutosaveTicksAndMissingSaves() {
        AutosaveTickGate gate = new AutosaveTickGate();
        gate.recordSave(0);
        assertFalse(gate.finishTick(0));
        gate.recordSave(5999);
        assertFalse(gate.finishTick(5999));
        assertFalse(gate.finishTick(6000));
    }

    @Test
    void discardsStaleEventsAndResetsBetweenWorlds() {
        AutosaveTickGate gate = new AutosaveTickGate();
        gate.recordSave(6000);
        assertFalse(gate.finishTick(6001));
        assertFalse(gate.finishTick(6000));
        gate.recordSave(12000);
        gate.reset();
        assertFalse(gate.finishTick(12000));
    }
}
