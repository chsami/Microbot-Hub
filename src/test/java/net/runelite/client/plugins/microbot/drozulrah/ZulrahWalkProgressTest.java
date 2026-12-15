package net.runelite.client.plugins.microbot.drozulrah;

import net.runelite.api.coords.LocalPoint;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class ZulrahWalkProgressTest
{
    private static final LocalPoint STUCK = new LocalPoint(7104, 6976);

    @Test public void recordedPillarStallSwitchesToMinimapAfterThreeCanvasClicks()
    {
        ZulrahWalkProgress progress = new ZulrahWalkProgress();
        for (int attempt = 1; attempt <= 3; attempt++)
        {
            assertEquals(attempt, progress.record(ZulrahRotation.Stand.WP, STUCK));
            assertFalse(progress.useMinimap());
        }
        assertEquals(4, progress.record(ZulrahRotation.Stand.WP, STUCK));
        assertTrue(progress.useMinimap());
        assertEquals("WP attempt 4", progress.describe());
    }

    @Test public void alternatesMethodsWhileThePlayerStaysPut()
    {
        ZulrahWalkProgress progress = new ZulrahWalkProgress();
        boolean[] expected = {false, false, false, true, true, true, false, false, false, true};
        for (boolean minimap : expected)
        {
            progress.record(ZulrahRotation.Stand.WP, STUCK);
            assertEquals(minimap, progress.useMinimap());
        }
    }

    @Test public void movementOrNewTargetRestartsTheCount()
    {
        ZulrahWalkProgress progress = new ZulrahWalkProgress();
        for (int i = 0; i < 4; i++) progress.record(ZulrahRotation.Stand.WP, STUCK);
        assertEquals(1, progress.record(ZulrahRotation.Stand.WP, new LocalPoint(7232, 6976)));
        assertFalse(progress.useMinimap());
        assertEquals(2, progress.record(ZulrahRotation.Stand.WP, new LocalPoint(7250, 7000)));
        assertEquals(1, progress.record(ZulrahRotation.Stand.EP, new LocalPoint(7250, 7000)));
        assertEquals("EP attempt 1", progress.describe());
    }

    @Test public void resetClearsTheHeartbeatTarget()
    {
        ZulrahWalkProgress progress = new ZulrahWalkProgress();
        progress.record(ZulrahRotation.Stand.WP, STUCK);
        progress.reset();
        assertEquals("NONE", progress.describe());
        assertFalse(progress.useMinimap());
        assertEquals(1, progress.record(ZulrahRotation.Stand.WP, STUCK));
    }
}
