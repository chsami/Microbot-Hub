package net.runelite.client.plugins.microbot.irkedmlm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

/** A full sack learnt from the game outranks a varbit still catching up, but not one that is emptying. */
class SackStateFullFactTest {

    @Test
    void aRefusalStaysFullWhileTheVarbitLags() {
        SackState s = new SackState();
        s.observe(90, 0, 1L);
        s.onHopperRefusal(2L);
        s.observe(95, 0, 3L);
        assertTrue(s.definitelyFull());
        assertEquals(SackState.SACK_SIZE, s.countOrUnknown());
    }

    @Test
    void theFullFactClearsWhenTheSackStartsEmptying() {
        SackState s = new SackState();
        s.observe(108, 0, 1L);
        s.onSackIsFullChat(2L);
        s.observe(108, 0, 3L);
        s.observe(80, 0, 4L);
        assertFalse(s.definitelyFull());
        assertEquals(80, s.countOrUnknown());
    }

    @Test
    void aPartialDepositThatUsesUpTheRoomFillsTheSackUntilItIsEmptied() {
        SackState s = new SackState();
        s.observe(107, 0, 1L);
        s.onPartialDeposit(107, 1, 2L);
        s.observe(107, 0, 3L);
        assertTrue(s.definitelyFull());
        s.observe(80, 0, 4L);
        assertEquals(80, s.countOrUnknown());
        s.observe(0, 0, 5L);
        assertEquals(0, s.countOrUnknown());
    }

    @Test
    void aPartialDepositWithRoomLeftIsNotFull() {
        SackState s = new SackState();
        s.observe(90, 0, 1L);
        s.onPartialDeposit(90, 10, 2L);
        assertFalse(s.definitelyFull());
        assertEquals(90, s.countOrUnknown());
    }

    @Test
    void acceptedPayDirtAlreadyInTheVarbitIsNotCountedTwice() {
        SackState s = new SackState();
        s.observe(90, 0, 1L);
        s.observe(100, 0, 2L);
        s.onPartialDeposit(90, 10, 3L);
        assertFalse(s.definitelyFull());
        assertEquals(100, s.countOrUnknown());
    }

    @Test
    void aPartialDepositUsesTheUpgradedCapacity() {
        SackState s = new SackState();
        s.observe(107, 1, 1L);
        s.onPartialDeposit(107, 1, 2L);
        assertFalse(s.definitelyFull());
        s.observe(188, 1, 3L);
        s.onPartialDeposit(188, 1, 4L);
        assertTrue(s.definitelyFull());
    }

    @Test
    void aPartialDepositProvesNothingWithoutAnUnbrokenCount() {
        SackState s = new SackState();
        s.onPartialDeposit(SackState.UNKNOWN, 27, 1L);
        assertFalse(s.isKnown());
        s.observe(107, 0, 2L);
        s.invalidate("test");
        s.onPartialDeposit(107, 1, 3L);
        assertFalse(s.isKnown());
        s.observe(50, 0, 4L);
        s.onPartialDeposit(107, 1, 5L);
        assertEquals(50, s.countOrUnknown());
    }

    @Test
    void invalidatingForgetsTheFullFact() {
        SackState s = new SackState();
        s.observe(50, 0, 1L);
        s.onHopperRefusal(2L);
        s.invalidate("test");
        s.observe(50, 0, 3L);
        assertEquals(50, s.countOrUnknown());
    }
}
