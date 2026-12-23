package net.runelite.client.plugins.microbot.farmtreerun;

import net.runelite.api.ItemID;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FarmTreeRunBankItemsTest {

    @Test
    void scriptKeepsNoSharedWithdrawalCollection() {
        for (Field field : FarmTreeRunScript.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            assertFalse(Collection.class.isAssignableFrom(field.getType()),
                    "FarmTreeRunScript must not share collection state across threads: " + field.getName());
        }
    }

    @Test
    void mergeSumsSameItemAndNotedFlag() {
        List<FarmingItem> input = new ArrayList<>();
        input.add(new FarmingItem(563, 10));
        input.add(new FarmingItem(554, 30));
        input.add(new FarmingItem(563, 5, false, true));
        input.add(new FarmingItem(995, 100, true));
        input.add(new FarmingItem(995, 50, false));

        List<FarmingItem> merged = FarmTreeRunScript.mergeItems(input);

        assertNotSame(input, merged);
        assertEquals(5, input.size());
        assertEquals(4, merged.size());
        assertEquals(563, merged.get(0).getItemId());
        assertEquals(15, merged.get(0).getQuantity());
        assertFalse(merged.get(0).isOptional());
        assertEquals(554, merged.get(1).getItemId());
        assertTrue(merged.get(2).isNoted());
        assertEquals(100, merged.get(2).getQuantity());
        assertFalse(merged.get(3).isNoted());
        assertEquals(50, merged.get(3).getQuantity());
    }

    @Test
    void houseTabletsCoverEverySelectedPatchWithMargin() {
        assertEquals(4, FarmTreeRunScript.houseTabletCount(1));
        assertEquals(18, FarmTreeRunScript.houseTabletCount(15));
        assertTrue(FarmTreeRunScript.houseTabletCount(20) > 20);
    }

    @Test
    void crystalTreeAxeIsBestOwnedAxeThePlayerCanUse() {
        Set<Integer> owned = Set.of(ItemID.DRAGON_AXE, ItemID.RUNE_AXE, ItemID.BRONZE_AXE);

        assertEquals(ItemID.DRAGON_AXE, FarmTreeRunScript.chooseAxe(78, owned::contains));
        assertEquals(ItemID.RUNE_AXE, FarmTreeRunScript.chooseAxe(50, owned::contains));
        assertEquals(ItemID.BRONZE_AXE, FarmTreeRunScript.chooseAxe(1, owned::contains));
        assertNull(FarmTreeRunScript.chooseAxe(99, id -> false));
    }

    @Test
    void crystalTreeAcceptsEveryWoodcuttingAxeVariant() {
        int[][] variants = {
                {ItemID.INFERNAL_AXE_UNCHARGED, 61},
                {ItemID.INFERNAL_AXE_OR, 61},
                {ItemID.DRAGON_AXE_OR, 61},
                {ItemID.CRYSTAL_AXE_INACTIVE, 71},
                {ItemID.CRYSTAL_FELLING_AXE, 71},
                {ItemID.DRAGON_FELLING_AXE, 61},
                {ItemID._3RD_AGE_AXE, 61},
                {ItemID._3RD_AGE_FELLING_AXE, 61},
                {ItemID.GILDED_AXE, 41},
                {ItemID.BRONZE_FELLING_AXE, 1}
        };
        for (int[] variant : variants) {
            assertEquals(variant[0], FarmTreeRunScript.chooseAxe(variant[1], id -> id == variant[0]));
            if (variant[1] > 1)
                assertNull(FarmTreeRunScript.chooseAxe(variant[1] - 1, id -> id == variant[0]));
        }
    }

    @Test
    void noAxeStopReasonNamesTheSettingToDisable() {
        assertTrue(FarmTreeRunScript.NO_AXE_STOP_REASON.contains("any woodcutting axe"));
        assertTrue(FarmTreeRunScript.NO_AXE_STOP_REASON.contains("'Prifddinas (Crystal)'"));
    }
}
