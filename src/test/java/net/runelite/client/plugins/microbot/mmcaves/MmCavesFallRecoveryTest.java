package net.runelite.client.plugins.microbot.mmcaves;

import net.runelite.api.coords.WorldPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MmCavesFallRecoveryTest {
    private static final WorldPoint FALL_SPOT = new WorldPoint(2342, 9165, 1);

    @Test
    void neverGivesUpWithoutAFall() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        assertFalse(recovery.shouldGiveUp(FALL_SPOT, 0));
        assertFalse(recovery.shouldGiveUp(FALL_SPOT, 10 * MmCavesFallRecovery.GIVE_UP_MS));
    }

    @Test
    void givesUpAfterStandingStillForAMinute() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        recovery.start(1000);
        assertFalse(recovery.shouldGiveUp(FALL_SPOT, 1000));
        assertFalse(recovery.shouldGiveUp(FALL_SPOT, 1000 + MmCavesFallRecovery.GIVE_UP_MS - 1));
        assertTrue(recovery.shouldGiveUp(FALL_SPOT, 1000 + MmCavesFallRecovery.GIVE_UP_MS));
    }

    @Test
    void walkingAwayFromTheEntranceStillCountsAsProgress() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        recovery.start(0);
        assertFalse(recovery.shouldGiveUp(FALL_SPOT, 0));
        assertFalse(recovery.shouldGiveUp(new WorldPoint(2342, 9180, 1), 50000));
        assertFalse(recovery.shouldGiveUp(new WorldPoint(2330, 9190, 1), 100000));
        assertFalse(recovery.shouldGiveUp(new WorldPoint(2330, 9190, 1), 159999));
        assertTrue(recovery.shouldGiveUp(new WorldPoint(2330, 9190, 1), 160000));
    }

    @Test
    void reachingTheEntranceClearsTheRecovery() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        recovery.start(0);
        recovery.shouldGiveUp(FALL_SPOT, 0);
        recovery.clear();
        assertFalse(recovery.shouldGiveUp(FALL_SPOT, 10 * MmCavesFallRecovery.GIVE_UP_MS));
    }

    @Test
    void countsFallsInARowUntilTheRouteIsCompleted() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        for (int fall = 1; fall < MmCavesFallRecovery.MAX_FALLS_IN_A_ROW; fall++) {
            recovery.start(0);
            recovery.start(0);
            assertEquals(fall, recovery.falls());
            assertFalse(recovery.tooManyFalls());
            recovery.clear();
        }
        recovery.start(0);
        assertTrue(recovery.tooManyFalls());
        recovery.clear();
        recovery.routeCompleted();
        recovery.start(0);
        assertEquals(1, recovery.falls());
        assertFalse(recovery.tooManyFalls());
    }

    @Test
    void resetForgetsEarlierFalls() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        recovery.start(0);
        recovery.reset();
        assertEquals(0, recovery.falls());
        assertFalse(recovery.shouldGiveUp(FALL_SPOT, 10 * MmCavesFallRecovery.GIVE_UP_MS));
    }
}
