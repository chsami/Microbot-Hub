package net.runelite.client.plugins.microbot.tempoross;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporossFillFlagTest
{
    @Test
    void loadingAtTheCrateHoldsTheFire()
    {
        assertTrue(TemporossScript.isLoadInProgress(true, true, false));
    }

    @Test
    void walkingToTheCrateHoldsTheFire()
    {
        assertTrue(TemporossScript.isLoadInProgress(true, false, true));
    }

    @Test
    void interruptedLoadLeavesAStaleFlagThatMustNotHoldTheFire()
    {
        assertFalse(TemporossScript.isLoadInProgress(true, false, false));
    }

    @Test
    void animatingWithoutAFillIsNotALoad()
    {
        assertFalse(TemporossScript.isLoadInProgress(false, true, true));
    }

    @Test
    void blockedCrateClickWalksInsteadOfMarkingTheFill()
    {
        AtomicInteger approaches = new AtomicInteger();

        boolean filling = TemporossScript.fillOrApproachCrate("crate", crate -> false, approaches::incrementAndGet);

        assertFalse(filling);
        assertEquals(1, approaches.get());
    }

    @Test
    void acceptedCrateClickMarksTheFillWithoutWalking()
    {
        AtomicInteger approaches = new AtomicInteger();

        boolean filling = TemporossScript.fillOrApproachCrate("crate", crate -> true, approaches::incrementAndGet);

        assertTrue(filling);
        assertEquals(0, approaches.get());
    }

    @Test
    void crateThatIsGoneIsNeitherClickedNorReportedAsHidden()
    {
        AtomicInteger clicks = new AtomicInteger();
        AtomicInteger approaches = new AtomicInteger();

        boolean filling = TemporossScript.fillOrApproachCrate(null, crate -> clicks.incrementAndGet() > 0,
                approaches::incrementAndGet);

        assertFalse(filling);
        assertEquals(0, clicks.get());
        assertEquals(0, approaches.get());
    }

    @Test
    void firstBlockedCrateClickAwayFromTheMastSaysItIsWalking()
    {
        assertEquals(TemporossScript.CRATE_COVERED_WALKING, TemporossScript.blockedCrateNotice(null, false));
    }

    @Test
    void repeatedBlockedCrateClicksOnTheWayAreNotLoggedAgain()
    {
        assertNull(TemporossScript.blockedCrateNotice(TemporossScript.CRATE_COVERED_WALKING, false));
    }

    @Test
    void arrivingAtTheMastStillBlockedSwitchesToTheInterfaceHint()
    {
        assertEquals(TemporossScript.CRATE_COVERED_AT_MAST,
                TemporossScript.blockedCrateNotice(TemporossScript.CRATE_COVERED_WALKING, true));
    }

    @Test
    void standingAtTheMastStillBlockedIsOnlyWarnedOnce()
    {
        assertNull(TemporossScript.blockedCrateNotice(TemporossScript.CRATE_COVERED_AT_MAST, true));
    }

    @Test
    void blockedCrateNoticesDoNotShowRawCoordinates()
    {
        assertFalse(TemporossScript.CRATE_COVERED_WALKING.contains("WorldPoint"));
        assertFalse(TemporossScript.CRATE_COVERED_AT_MAST.contains("WorldPoint"));
    }
}
