package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class HarlanClaimSaverTest {
    @Test
    void clearedSaverIsNotCalledAgain() {
        AtomicLong saved = new AtomicLong();
        HarlanClaim.load(0, saved::set);
        HarlanClaim.claimed(5);
        assertEquals(5, saved.get());
        HarlanClaim.clearSaver();
        HarlanClaim.claimed(9);
        assertEquals(5, saved.get());
        HarlanClaim.load(0, ms -> { });
    }
}
