package net.runelite.client.plugins.microbot.mmcaves;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MmCavesFallRecoveryTest {
    @Test
    void neverGivesUpWithoutAFall() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        assertFalse(recovery.shouldGiveUp(6377, 0));
        assertFalse(recovery.shouldGiveUp(6377, 10 * MmCavesFallRecovery.GIVE_UP_MS));
    }

    @Test
    void givesUpWhenTheWalkBackMakesNoProgressForAMinute() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        recovery.start(1000);
        assertFalse(recovery.shouldGiveUp(6377, 1000));
        assertFalse(recovery.shouldGiveUp(6377, 1000 + MmCavesFallRecovery.GIVE_UP_MS - 1));
        assertTrue(recovery.shouldGiveUp(6377, 1000 + MmCavesFallRecovery.GIVE_UP_MS));
    }

    @Test
    void gettingCloserToTheEntranceRestartsTheTimer() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        recovery.start(0);
        assertFalse(recovery.shouldGiveUp(6377, 0));
        assertFalse(recovery.shouldGiveUp(6370, 50000));
        assertFalse(recovery.shouldGiveUp(6375, 100000));
        assertTrue(recovery.shouldGiveUp(6375, 110000));
    }

    @Test
    void reachingTheEntranceClearsTheRecovery() {
        MmCavesFallRecovery recovery = new MmCavesFallRecovery();
        recovery.start(0);
        recovery.shouldGiveUp(6377, 0);
        recovery.clear();
        assertFalse(recovery.shouldGiveUp(6377, 10 * MmCavesFallRecovery.GIVE_UP_MS));
    }
}
