package net.runelite.client.plugins.microbot.herbrun;

import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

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
                        + "Ardougne, Catherby), found 9 usable. Each patch needs 3 seeds of the same type, so 1 or 2 left over "
                        + "of a type are not counted. Bank more seeds, turn off a location in the Location toggles section, "
                        + "or turn on Allow Partial Runs.",
                HerbrunScript.bestAllotmentSeedShortfall(List.of("Ardougne", "Catherby"), 9, false));
    }

    @Test
    void skippedPatchNamesTheSelectedSeedAndTheSetting() {
        assertEquals("Skipping an allotment patch at Kourend (Hosidius): need 3 Sweetcorn seeds in your inventory (you have 0). "
                        + "Bring more, or change Allotment Seed Type in the Allotments section.",
                HerbrunScript.skippedAllotmentMessage("Kourend (Hosidius)", AllotmentSeedType.SWEETCORN, 0));
    }

    @Test
    void skippedPatchInBestModeExplainsTheSameTypeRule() {
        assertEquals("Skipping an allotment patch at Catherby: need 3 allotment seeds of the same type that you can plant "
                        + "at your Farming level. Bring more seeds for the next run.",
                HerbrunScript.skippedAllotmentMessage("Catherby", AllotmentSeedType.BEST, 0));
    }

    @Test
    void plantingSkipsLeftoversHeldInTheInventory() {
        HerbrunConfig config = mock(HerbrunConfig.class);
        when(config.allotmentSeedType()).thenReturn(AllotmentSeedType.BEST);
        Client client = mock(Client.class);
        when(client.getRealSkillLevel(Skill.FARMING)).thenReturn(51);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            inventory.when(() -> Rs2Inventory.itemQuantity(ItemID.WATERMELON_SEED)).thenReturn(1);
            inventory.when(() -> Rs2Inventory.itemQuantity(ItemID.STRAWBERRY_SEED)).thenReturn(20);

            assertEquals(AllotmentSeedType.STRAWBERRY,
                    new HerbrunScript(mock(HerbrunPlugin.class), config).getFirstAllotmentSeedInInventory());
        }
    }
}
