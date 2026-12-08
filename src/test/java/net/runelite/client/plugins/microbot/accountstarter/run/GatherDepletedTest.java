package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class GatherDepletedTest {

    @Test
    void stumpReplacesTree() {
        assertTrue(GatherActivity.depleted(1276, List.of(1342)));
    }

    @Test
    void sameObjectStillThere() {
        assertFalse(GatherActivity.depleted(1276, List.of(1276)));
    }

    @Test
    void emptyTileMeansGone() {
        assertTrue(GatherActivity.depleted(1276, List.of()));
    }

    @Test
    void clickedObjectAmongOthersIsNotDepleted() {
        assertFalse(GatherActivity.depleted(1276, List.of(5, 1276)));
    }
}
