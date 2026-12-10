package net.runelite.client.plugins.microbot.giantsfoundry;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static net.runelite.client.plugins.microbot.giantsfoundry.enums.Stage.GRINDSTONE;
import static net.runelite.client.plugins.microbot.giantsfoundry.enums.Stage.POLISHING_WHEEL;
import static net.runelite.client.plugins.microbot.giantsfoundry.enums.Stage.TRIP_HAMMER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GiantsFoundryStateTest {

    private static final int[] LOW_RANGE = {30, 300};
    private static final int[] MED_RANGE = {370, 630};
    private static final int[] HIGH_RANGE = {700, 966};

    @Test
    void polishingWheelHeatsBeforeTheNextActionDropsBelowRange() {
        int change = GiantsFoundryState.getHeatChangeNeeded(39, LOW_RANGE, POLISHING_WHEEL, 9, TRIP_HAMMER);

        assertTrue(change > 0);
    }

    @Test
    void tripHammerHeatsBeforeTheNextActionDropsBelowRange() {
        int change = GiantsFoundryState.getHeatChangeNeeded(716, HIGH_RANGE, TRIP_HAMMER, 5, POLISHING_WHEEL);

        assertTrue(change > 0);
    }

    @Test
    void grindstoneCoolsBeforeTheNextActionRisesAboveRange() {
        int change = GiantsFoundryState.getHeatChangeNeeded(620, MED_RANGE, GRINDSTONE, 4, POLISHING_WHEEL);

        assertTrue(change < 0);
    }

    @Test
    void lookaheadIncludesPassiveDecayOverTheToolCycle() {
        assertTrue(GiantsFoundryState.getHeatChangeNeeded(LOW_RANGE[0] + 17, LOW_RANGE, POLISHING_WHEEL, 9, TRIP_HAMMER) > 0);
        assertTrue(GiantsFoundryState.getHeatChangeNeeded(HIGH_RANGE[0] + 27, HIGH_RANGE, TRIP_HAMMER, 5, POLISHING_WHEEL) > 0);
        assertTrue(GiantsFoundryState.getHeatChangeNeeded(MED_RANGE[1] - 13, MED_RANGE, GRINDSTONE, 4, POLISHING_WHEEL) < 0);
    }

    @Test
    void staysWhenHeatLandsExactlyOnTheBoundAfterDecay() {
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(LOW_RANGE[0] + 18, LOW_RANGE, POLISHING_WHEEL, 9, TRIP_HAMMER));
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(HIGH_RANGE[0] + 28, HIGH_RANGE, TRIP_HAMMER, 5, POLISHING_WHEEL));
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(MED_RANGE[1] - 14, MED_RANGE, GRINDSTONE, 4, POLISHING_WHEEL));
    }

    @Test
    void staysAtStationWhileTheNextActionRemainsInRange() {
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(60, LOW_RANGE, POLISHING_WHEEL, 9, TRIP_HAMMER));
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(800, HIGH_RANGE, TRIP_HAMMER, 5, POLISHING_WHEEL));
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(500, MED_RANGE, GRINDSTONE, 4, POLISHING_WHEEL));
    }

    @Test
    void finishesTheLastActionOfAStageInPlaceWhenTheNextStageUsesAnotherStation() {
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(39, LOW_RANGE, POLISHING_WHEEL, 1, TRIP_HAMMER));
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(716, HIGH_RANGE, TRIP_HAMMER, 1, GRINDSTONE));
        assertEquals(0, GiantsFoundryState.getHeatChangeNeeded(620, MED_RANGE, GRINDSTONE, 1, null));
    }

    @Test
    void stillLooksAheadOnTheLastActionWhenTheNextStageUsesTheSameStation() {
        int change = GiantsFoundryState.getHeatChangeNeeded(716, HIGH_RANGE, TRIP_HAMMER, 1, TRIP_HAMMER);

        assertTrue(change > 0);
    }

    @Test
    void emptyCrucibleNeedsTheFullConfiguredAmounts() {
        assertEquals(14, GiantsFoundryState.barsStillNeeded(14, 0));
        assertEquals(14, GiantsFoundryState.secondBarsNeeded(false, 14, 14, 0));
    }

    @Test
    void barsAlreadyInTheCrucibleAreNotWithdrawnAgain() {
        assertEquals(14, GiantsFoundryState.barsStillNeeded(14, 0));
        assertEquals(0, GiantsFoundryState.secondBarsNeeded(false, 14, 14, 14));
    }

    @Test
    void missedSecondFillOnlyNeedsTheSecondBarsAgain() {
        assertEquals(0, GiantsFoundryState.barsStillNeeded(14, 14));
        assertEquals(14, GiantsFoundryState.secondBarsNeeded(false, 14, 14, 0));
    }

    @Test
    void partlyAddedBarsOnlyNeedTheRemainder() {
        assertEquals(4, GiantsFoundryState.barsStillNeeded(14, 10));
        assertEquals(9, GiantsFoundryState.secondBarsNeeded(false, 14, 14, 5));
    }

    @Test
    void moreBarsInTheCrucibleThanConfiguredNeedsNone() {
        assertEquals(0, GiantsFoundryState.barsStillNeeded(14, 20));
        assertEquals(0, GiantsFoundryState.secondBarsNeeded(false, 14, 10, 28));
    }

    @Test
    void sameMetalForBothBarsCountsTheCrucibleOnce() {
        assertEquals(14, GiantsFoundryState.secondBarsNeeded(true, 14, 14, 0));
        assertEquals(14, GiantsFoundryState.secondBarsNeeded(true, 14, 14, 14));
        assertEquals(8, GiantsFoundryState.secondBarsNeeded(true, 14, 14, 20));
        assertEquals(0, GiantsFoundryState.secondBarsNeeded(true, 14, 14, 28));
    }

    @Test
    void outOfRangeHeatStillMovesTowardTheRange() {
        assertEquals(10, GiantsFoundryState.getHeatChangeNeeded(20, LOW_RANGE, POLISHING_WHEEL, 1, TRIP_HAMMER));
        assertEquals(-10, GiantsFoundryState.getHeatChangeNeeded(310, LOW_RANGE, POLISHING_WHEEL, 9, TRIP_HAMMER));
        assertEquals(20, GiantsFoundryState.getHeatChangeNeeded(680, HIGH_RANGE, TRIP_HAMMER, 1, TRIP_HAMMER));
        assertEquals(-10, GiantsFoundryState.getHeatChangeNeeded(640, MED_RANGE, GRINDSTONE, 4, POLISHING_WHEEL));
    }

    @Test
    void handsInAFinishedSword() {
        assertTrue(GiantsFoundryState.shouldHandIn(1000, true, false));
    }

    @Test
    void handsInARuinedSwordInsteadOfReheatingIt() {
        assertTrue(GiantsFoundryState.shouldHandIn(180, true, true));
    }

    @Test
    void doesNotHandInAFreshPreformOrWithoutOne() {
        assertFalse(GiantsFoundryState.shouldHandIn(0, true, false));
        assertFalse(GiantsFoundryState.shouldHandIn(180, true, false));
        assertFalse(GiantsFoundryState.shouldHandIn(0, false, true));
    }

    @Test
    void recognisesTheRuinedSwordGameMessage() {
        assertTrue(GiantsFoundryState.isRuinedMessage(
                "@mes_hl_red@This sword is too damaged to keep working. You should give it to Kovac and try again."));
        assertTrue(GiantsFoundryState.isRuinedMessage(
                "<col=ef1020>This sword is too damaged to keep working. You should give it to Kovac and try again.</col>"));
        assertFalse(GiantsFoundryState.isRuinedMessage(
                "Your attempt to overwork the preform causes you to miss the action altogether."));
        assertFalse(GiantsFoundryState.isRuinedMessage(null));
    }

    @Test
    void addItemDialogPicksTheAllOptionWhereverItIs() {
        assertEquals(4, GiantsFoundryState.addAllOptionIndex(Arrays.asList("1", "5", "10", "All")));
        assertEquals(2, GiantsFoundryState.addAllOptionIndex(Arrays.asList("1", "All")));
        assertEquals(1, GiantsFoundryState.addAllOptionIndex(Arrays.asList("<col=ffffff>Add all</col>", "Add one")));
    }

    @Test
    void addItemDialogWithFewerOptionsFallsBackToTheLastOptionInsteadOfAFixedKey() {
        assertEquals(2, GiantsFoundryState.addAllOptionIndex(Arrays.asList("1", "3")));
        assertEquals(3, GiantsFoundryState.addAllOptionIndex(Arrays.asList("Smallest", "1", "2")));
    }
}
