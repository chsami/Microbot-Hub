package net.runelite.client.plugins.microbot.herbihunter;

import java.util.List;
import net.runelite.api.ChatMessageType;
import org.junit.jupiter.api.Test;

import static net.runelite.client.plugins.microbot.herbihunter.HerbiboarRules.*;
import static org.junit.jupiter.api.Assertions.*;

class HerbiboarRulesTest
{
    @Test
    void receiptNeedsTheExactTextAndAChatTypeLootTrackerAccepts()
    {
        assertTrue(isHarvestReceipt(ChatMessageType.GAMEMESSAGE, HARVEST_RECEIPT));
        assertTrue(isHarvestReceipt(ChatMessageType.SPAM, HARVEST_RECEIPT));
        assertFalse(isHarvestReceipt(ChatMessageType.PUBLICCHAT, HARVEST_RECEIPT));
        assertFalse(isHarvestReceipt(ChatMessageType.GAMEMESSAGE, "You harvest herbs from the herbiboar"));
    }

    @Test
    void reclickOnlyWhenIdleLongEnoughWithNoReceiptAndTheSameBoarStillOffersHarvest()
    {
        assertTrue(reclickDue(true, 1000, 300, false, true, 0, 2500));
        assertFalse(reclickDue(false, 400, 300, false, true, 0, 2500), "walking or harvesting");
        assertFalse(reclickDue(true, 900, 300, false, true, 0, 2500), "no tick yet for the chat message");
        assertFalse(reclickDue(true, 1000, 300, true, true, 0, 2500), "receipt came");
        assertFalse(reclickDue(true, 1000, 300, false, false, 0, 2500), "boar gone or not offering Harvest");
        assertFalse(reclickDue(true, 1000, 300, false, true, RECLICK_MAX, 2500), "extra clicks used up");
        assertFalse(reclickDue(true, 4000, 300, false, true, 0, 900), "the character has not had time to start");
        assertFalse(harvestUnconfirmed(HARVEST_CONFIRM_MS));
        assertTrue(harvestUnconfirmed(HARVEST_CONFIRM_MS + 1));
    }

    @Test
    void unknownStockIsNeverNone()
    {
        assertEquals(-1, stockOrUnknown(false, 0));
        assertEquals(0, stockOrUnknown(true, 0));
        assertEquals(Placement.NOT_PLACED, placementOutcome(0));
        assertEquals(Placement.ONE, placementOutcome(1));
        assertEquals(Placement.AMBIGUOUS, placementOutcome(2), "several matches: adopt none");
        assertFalse(outOfSuppliesVerdict(false, false, false), "unknown stock never logs out");
        assertFalse(outOfSuppliesVerdict(true, true, false));
        assertTrue(outOfSuppliesVerdict(true, false, false));
        assertFalse(outOfSuppliesVerdict(true, false, true), "storage may still hold it: retry, do not log out");
    }

    @Test
    void restockGateBuysOnlyWhenBothReadZero()
    {
        assertEquals(RestockGate.LOOK, restockGate(false, -1, 0));
        assertEquals(RestockGate.LOOK, restockGate(false, 0, -1));
        assertEquals(RestockGate.HAVE_STOCK, restockGate(true, 4, 0));
        assertEquals(RestockGate.HAVE_STOCK, restockGate(false, -1, 8), "confirmed stock beats an unreadable other side");
        assertEquals(RestockGate.HAVE_STOCK, restockGate(false, 0, 4));
        assertEquals(RestockGate.BUY, restockGate(false, 0, 0));
        assertEquals(RestockGate.NOT_DELIVERED, restockGate(true, 0, 0));
    }

    @Test
    void anOfferThePlayerPlacedIsNeverAdopted()
    {
        assertFalse(adoptable(false, false, true), "no placement tried by this restock");
        assertFalse(adoptable(true, true, true), "the slot already held an identical offer before the buy");
        assertFalse(adoptable(true, false, false));
        assertTrue(adoptable(true, false, true), "newly appeared in any slot that was free before");
    }

    @Test
    void buyGateKeepsOffOtherOffersAndOpenOfferScreens()
    {
        assertEquals(BuyGate.UNKNOWN, buyGate(false, false, false));
        assertEquals(BuyGate.CLOSE_OFFER_SCREEN, buyGate(true, true, false));
        assertEquals(BuyGate.BUY, buyGate(true, false, false));
        assertEquals(BuyGate.BLOCKED, buyGate(true, false, true));
    }

    @Test
    void bankOpenLimitCountsOnlyUnmovedFailures()
    {
        int fails = 0;
        for (int i = 0; i < BANK_OPEN_LIMIT - 1; i++) fails = bankOpenFails(fails, false, false);
        assertFalse(bankOpenGiveUp(fails));
        assertEquals(0, bankOpenFails(fails, false, true));
        assertEquals(0, bankOpenFails(fails, true, false));
        assertTrue(bankOpenGiveUp(bankOpenFails(fails, false, false)));
    }

    @Test
    void bankPassProgressAndBagCheck()
    {
        assertTrue(bagHoldsOnly(List.of(3), List.of(3, 5)));
        assertTrue(bagHoldsOnly(List.of(), List.of(3)));
        assertFalse(bagHoldsOnly(List.of(3, 9), List.of(3, 5)));
        // A pass that always ends with the bag clean but still needing the bank never makes progress: gives up at 3.
        int passes = 0;
        for (int pass = 0; pass < 5 && passes < 3; pass++)
        {
            passes++;
            if (bankPassProgress(false, true)) passes = 0;
        }
        assertEquals(3, passes);
        assertTrue(bankPassProgress(true, true), "the retried deposit completed");
        assertFalse(bankPassProgress(true, false));
    }

    @Test
    void lockOptionsAreReleasedOnlyOnceTheLiveValuesMatch()
    {
        assertFalse(lockOptionsRestored(0, 0, 1, 0));
        assertTrue(lockOptionsRestored(0, 1, 0, 1));
    }

    @Test
    void optionUnderCursorMustMatch()
    {
        assertTrue(optionMatches(null, "anything"));
        assertTrue(optionMatches("View offer", "<col=ff9040>View offer</col>"));
        assertFalse(optionMatches("View offer", "Walk here"));
        assertFalse(optionMatches("View offer", null));
    }
}
