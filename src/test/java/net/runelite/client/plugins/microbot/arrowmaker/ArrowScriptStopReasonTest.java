package net.runelite.client.plugins.microbot.arrowmaker;

import net.runelite.client.plugins.microbot.arrowmaker.enums.Darts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArrowScriptStopReasonTest {

    private static final Darts AMETHYST = Darts.AMETHYST_DART;

    @Test
    void levelTooLowGivesLevelReason() {
        String reason = ArrowScript.stopReason(AMETHYST.getItem1(), AMETHYST.getItem2(), 86, AMETHYST.getLvlreq(), false);
        assertNotNull(reason);
        assertTrue(reason.contains("Fletching level 90"));
        assertTrue(reason.contains("you have 86"));
    }

    @Test
    void levelReasonWinsOverFullInventory() {
        String reason = ArrowScript.stopReason(AMETHYST.getItem1(), AMETHYST.getItem2(), 86, AMETHYST.getLvlreq(), true);
        assertNotNull(reason);
        assertTrue(reason.contains("Fletching level 90"));
    }

    @Test
    void fullInventoryGivesSpaceReason() {
        String reason = ArrowScript.stopReason(AMETHYST.getItem1(), AMETHYST.getItem2(), 92, AMETHYST.getLvlreq(), true);
        assertNotNull(reason);
        assertTrue(reason.contains("inventory is full"));
    }

    @Test
    void noReasonWhenLevelIsEnoughAndInventoryHasSpace() {
        assertNull(ArrowScript.stopReason(AMETHYST.getItem1(), AMETHYST.getItem2(), 90, AMETHYST.getLvlreq(), false));
    }

    @Test
    void unknownLevelIsNotTreatedAsTooLow() {
        assertNull(ArrowScript.stopReason(AMETHYST.getItem1(), AMETHYST.getItem2(), 0, AMETHYST.getLvlreq(), false));
    }
}
