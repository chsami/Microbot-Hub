package net.runelite.client.plugins.microbot.barrows;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

class BarrowsBreakLockTest
{
    @BeforeEach
    @AfterEach
    void resetLock()
    {
        BarrowsScript.clearBreakLock();
    }

    @Test
    void stoppingReleasesTheLockBarrowsSet()
    {
        BarrowsScript.holdBreakLock(BarrowsScript.RUN_GENERATION.get());
        assertTrue(BreakHandlerScript.isLockState());

        stopScript();

        assertFalse(BreakHandlerScript.isLockState());
    }

    @Test
    void iterationStillRunningAfterStopCannotSetTheLockAgain()
    {
        int generation = BarrowsScript.RUN_GENERATION.get();
        BarrowsScript.holdBreakLock(generation);
        stopScript();

        BarrowsScript.holdBreakLock(generation);

        assertFalse(BreakHandlerScript.isLockState());
    }

    @Test
    void stoppingKeepsALockAnotherPluginSet()
    {
        BreakHandlerScript.setLockState(true);
        BarrowsScript.holdBreakLock(BarrowsScript.RUN_GENERATION.get());

        stopScript();

        assertTrue(BreakHandlerScript.isLockState());
    }

    @Test
    void stoppingAfterBankingKeepsALockAnotherPluginSetLater()
    {
        BarrowsScript.holdBreakLock(BarrowsScript.RUN_GENERATION.get());
        BarrowsScript.clearBreakLock();
        BreakHandlerScript.setLockState(true);

        stopScript();

        assertTrue(BreakHandlerScript.isLockState());
    }

    private static void stopScript()
    {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Combat> combat = mockStatic(Rs2Combat.class))
        {
            new BarrowsScript().shutdown();
        }
    }
}
