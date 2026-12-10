package net.runelite.client.plugins.microbot.tempoross;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporossTetherTest
{
    @Test
    void tetherRetryKeepsClickingWhileTheWaveIsIncoming()
    {
        assertFalse(TemporossScript.isTetherSettled(true, false));
    }

    @Test
    void tetherRetryStopsOnceTethered()
    {
        assertTrue(TemporossScript.isTetherSettled(true, true));
    }

    @Test
    void tetherRetryStopsOnceTheWaveHasPassed()
    {
        assertTrue(TemporossScript.isTetherSettled(false, false));
    }

    @Test
    void tetheredAfterTheWaveHasPassedMustUntether()
    {
        assertTrue(TemporossScript.shouldUntether(false, true));
    }

    @Test
    void tetheredDuringAnIncomingWaveStaysTethered()
    {
        assertFalse(TemporossScript.shouldUntether(true, true));
    }

    @Test
    void untetheredNeverUntethers()
    {
        assertFalse(TemporossScript.shouldUntether(false, false));
        assertFalse(TemporossScript.shouldUntether(true, false));
    }
}
