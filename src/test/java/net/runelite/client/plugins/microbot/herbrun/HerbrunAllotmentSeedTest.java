package net.runelite.client.plugins.microbot.herbrun;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class HerbrunAllotmentSeedTest {

    private static AllotmentSeedType pick(List<AllotmentSeedType> candidates, Map<AllotmentSeedType, Integer> inventory) {
        return HerbrunScript.firstAllotmentSeedForPatch(candidates, seed -> inventory.getOrDefault(seed, 0));
    }

    @Test
    void leftoverOfBestSeedFallsThroughToNextType() {
        assertEquals(AllotmentSeedType.STRAWBERRY, pick(AllotmentSeedType.getPlantableSeeds(51), Map.of(
                AllotmentSeedType.WATERMELON, 1,
                AllotmentSeedType.STRAWBERRY, 20,
                AllotmentSeedType.SWEETCORN, 6)));
    }

    @Test
    void bestSeedIsUsedWhileAFullSetRemains() {
        assertEquals(AllotmentSeedType.WATERMELON, pick(AllotmentSeedType.getPlantableSeeds(51), Map.of(
                AllotmentSeedType.WATERMELON, 3,
                AllotmentSeedType.STRAWBERRY, 20)));
    }

    @Test
    void noSeedIsPickedWhenOnlyLeftoversRemain() {
        assertNull(pick(AllotmentSeedType.getPlantableSeeds(51), Map.of(
                AllotmentSeedType.WATERMELON, 1,
                AllotmentSeedType.STRAWBERRY, 2)));
    }

    @Test
    void selectedSeedNeedsAFullSet() {
        List<AllotmentSeedType> selected = List.of(AllotmentSeedType.SWEETCORN);

        assertNull(pick(selected, Map.of(AllotmentSeedType.SWEETCORN, 2, AllotmentSeedType.STRAWBERRY, 9)));
        assertEquals(AllotmentSeedType.SWEETCORN, pick(selected, Map.of(AllotmentSeedType.SWEETCORN, 3)));
    }

    @Test
    void onlyFullSetsAreWithdrawn() {
        assertEquals(9, HerbrunScript.allotmentSeedsToWithdraw(10, 36));
        assertEquals(18, HerbrunScript.allotmentSeedsToWithdraw(20, 27));
        assertEquals(9, HerbrunScript.allotmentSeedsToWithdraw(500, 9));
        assertEquals(0, HerbrunScript.allotmentSeedsToWithdraw(2, 36));
        assertEquals(0, HerbrunScript.allotmentSeedsToWithdraw(0, 36));
    }

    @Test
    void bestSeedShortfallExplainsThatLeftoversDoNotCount() {
        assertEquals("Not enough allotment seeds in the bank: need 12 (3 per patch, 2 patches at each of 2 locations: "
                        + "Ardougne, Catherby). Bank more seeds, turn off a location in the Location toggles section, "
                        + "or turn on Allow Partial Runs. Each patch needs 3 seeds of the same type, so 1 or 2 left over "
                        + "of a type are not counted.",
                HerbrunScript.bestAllotmentSeedShortfall(List.of("Ardougne", "Catherby"), false));
    }
}
