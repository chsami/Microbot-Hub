package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
}
