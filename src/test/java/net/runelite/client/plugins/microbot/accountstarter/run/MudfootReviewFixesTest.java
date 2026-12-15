package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.NpcID;
import org.junit.jupiter.api.Test;

class MudfootReviewFixesTest {
    @Test
    void harlansCooldownStartsOnlyWhenSomethingArrived() {
        Map<Integer, Integer> before = Map.of(ItemID.BRONZE_ARROW, 20, ItemID.SHORTBOW, 0);
        assertFalse(MudfootActivity.itemsArrived(before, Map.of(ItemID.BRONZE_ARROW, 20, ItemID.SHORTBOW, 0)));
        assertTrue(MudfootActivity.itemsArrived(before, Map.of(ItemID.BRONZE_ARROW, 20, ItemID.SHORTBOW, 1)));
        assertTrue(MudfootActivity.itemsArrived(before, Map.of(ItemID.BRONZE_ARROW, 40, ItemID.SHORTBOW, 0)));
    }

    @Test
    void mudfootWaitsAtTheOtherFightsSpot() {
        assertEquals(MudfootActivity.RANGER_AT, MudfootActivity.mudfootWaitSpot(MudfootActivity.Step.MAGE));
        assertEquals(MudfootActivity.MAGE_AT, MudfootActivity.mudfootWaitSpot(MudfootActivity.Step.WARRIOR));
    }

    @Test
    void staffOfAirCoversAirRunes() {
        assertTrue(MudfootActivity.airCovered(true, 0));
        assertTrue(MudfootActivity.airCovered(false, 5));
        assertFalse(MudfootActivity.airCovered(false, 0));
    }

    @Test
    void aFullBagOnlyTakesAStackItAlreadyHolds() {
        assertTrue(MudfootActivity.needsFreeSlot(ItemID.SHORTBOW, true, true));
        assertTrue(MudfootActivity.needsFreeSlot(ItemID.BRONZE_ARROW, false, true));
        assertFalse(MudfootActivity.needsFreeSlot(ItemID.BRONZE_ARROW, true, true));
        assertFalse(MudfootActivity.needsFreeSlot(ItemID.SHORTBOW, false, false));
    }

    @Test
    void foodRunIsAllowedAtAnyStepExceptMidFightOrUnknownBank() {
        int fight = MudfootActivity.Step.MAGE.ordinal();
        int start = MudfootActivity.Step.START.ordinal();
        assertTrue(MudfootActivity.foodRunWanted(start, false, false, 0, 0, true));
        assertTrue(MudfootActivity.foodRunWanted(fight, false, true, 0, 0, true));
        assertFalse(MudfootActivity.foodRunWanted(fight, true, true, 0, 0, true));
        assertFalse(MudfootActivity.foodRunWanted(fight, false, false, 0, 0, true));
        assertFalse(MudfootActivity.foodRunWanted(fight, false, true, 0, 7, true));
        assertFalse(MudfootActivity.foodRunWanted(fight, false, true, MudfootActivity.MIN_FOOD, 0, true));
        assertFalse(MudfootActivity.foodRunWanted(fight, false, true, 0, 0, false));
    }

    @Test
    void followerVarpHighBitsAreNotSignExtended() {
        assertTrue(MudfootActivity.followsWithSpear(NpcID.MBA_MUDFOOT_FOLLOWER_SPEAR << 16));
        assertFalse(MudfootActivity.followsWithSpear(0xFFFF0000));
    }
}
