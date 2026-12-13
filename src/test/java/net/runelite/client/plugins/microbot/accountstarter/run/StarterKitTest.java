package net.runelite.client.plugins.microbot.accountstarter.run;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarterKitTest {
    @Test
    void anyOfTheFourKitsCountsAsClaimed() {
        for (int kit : new int[]{24130, 24859, 24860, 24861}) {
            assertTrue(SnapshotReader.kitOwned(Map.of(kit, 1), Map.of(), Map.of()), "kit " + kit);
        }
        assertFalse(SnapshotReader.kitOwned(Map.of(995, 5), Map.of(), Map.of()));
    }
}
