package net.runelite.client.plugins.microbot.gotr;

import net.runelite.api.coords.WorldPoint;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GotrPortalDecisionTest
{
    private static final WorldPoint PORTAL = new WorldPoint(3615, 9487, 0);
    private static final WorldPoint LARGE_MINE_ARROW = new WorldPoint(3640, 9498, 0);

    @Test
    void arrowOnALivePortalDuringARoundIsTaken()
    {
        assertTrue(GotrScript.isLivePortalArrow(PORTAL, PORTAL, true));
        assertTrue(GotrScript.isLivePortalArrow(PORTAL, new WorldPoint(3616, 9488, 0), true));
    }

    @Test
    void staleArrowWithoutAPortalObjectIsIgnored()
    {
        assertFalse(GotrScript.isLivePortalArrow(LARGE_MINE_ARROW, null, true));
        assertFalse(GotrScript.isLivePortalArrow(PORTAL, null, true));
    }

    @Test
    void arrowAwayFromThePortalIsIgnored()
    {
        assertFalse(GotrScript.isLivePortalArrow(LARGE_MINE_ARROW, PORTAL, true));
        assertFalse(GotrScript.isLivePortalArrow(PORTAL, new WorldPoint(3615, 9487, 1), true));
    }

    @Test
    void arrowIsIgnoredOnceTheRoundIsOver()
    {
        GotrPortalClock clock = new GotrPortalClock();
        clock.portalSpawned(Instant.parse("2026-11-29T16:28:59Z"));
        assertTrue(GotrScript.isLivePortalArrow(PORTAL, PORTAL, clock.isRoundRunning()));
        clock.reset();
        assertFalse(GotrScript.isLivePortalArrow(PORTAL, PORTAL, clock.isRoundRunning()));
    }

    @Test
    void missingArrowPointIsIgnored()
    {
        assertFalse(GotrScript.isLivePortalArrow(null, PORTAL, true));
    }
}
