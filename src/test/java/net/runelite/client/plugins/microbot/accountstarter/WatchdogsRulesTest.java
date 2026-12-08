package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WatchdogsRulesTest {
    @Test
    void membersWorldNeedsAMemberUnlessQuestOnly() {
        assertTrue(Watchdogs.membersWorldAllowed(false, false, false));
        assertTrue(Watchdogs.membersWorldAllowed(false, true, true));
        assertTrue(Watchdogs.membersWorldAllowed(true, true, false));
        assertFalse(Watchdogs.membersWorldAllowed(false, true, false));
    }

    /** U2: with Recover when stuck off the strikes only log, until the cap, which still parks. */
    @Test
    void stuckStrikesAreCappedWhetherRecoveryIsOnOrOff() {
        assertNull(Watchdogs.stuckOutcome(false, 1));
        assertNull(Watchdogs.stuckOutcome(false, Watchdogs.STUCK_STRIKES - 1));
        Outcome off = Watchdogs.stuckOutcome(false, Watchdogs.STUCK_STRIKES);
        assertEquals(Outcome.Cause.BLOCKED, off.getCause());
        assertTrue(off.getReason().contains("Recover when stuck is off"), off.getReason());
        assertEquals(Outcome.Cause.RECOVERY_REQUIRED, Watchdogs.stuckOutcome(true, 1).getCause());
        assertEquals(Outcome.Cause.BLOCKED, Watchdogs.stuckOutcome(true, Watchdogs.STUCK_STRIKES).getCause());
    }
}
