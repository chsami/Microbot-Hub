package net.runelite.client.plugins.microbot.banksbankstander;

import net.runelite.client.plugins.microbot.util.inventory.InteractOrder;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class BanksBankStanderFastPathTest {

    private static final int GRIMY_RANARR = 207;
    private static final int RANARR = 257;

    @Test
    void secondItemTextWithZeroQuantityStillUsesFastPath() {
        BanksBankStanderConfig config = config("clean ranarr weed", 0, 0, 0);
        assertTrue(BanksBankStanderScript.usesOnlyFirstItem(config));
    }

    @Test
    void blankSecondItemWithDefaultQuantityStillUsesFastPath() {
        assertTrue(BanksBankStanderScript.usesOnlyFirstItem(config("", 27, 0, 0)));
        assertTrue(BanksBankStanderScript.usesOnlyFirstItem(config("", 27, 5, 5)));
    }

    @Test
    void anyLaterItemWithTextAndQuantityDisablesFastPath() {
        assertFalse(BanksBankStanderScript.usesOnlyFirstItem(config("Vial of water", 14, 0, 0)));
        assertFalse(BanksBankStanderScript.usesOnlyFirstItem(config("", 0, "Swamp tar", 1, "", 0)));
        assertFalse(BanksBankStanderScript.usesOnlyFirstItem(config("", 0, "", 0, "Pestle and mortar", 1)));
    }

    @Test
    void slotsComeFromCurrentInventoryFilteredToFirstItem() {
        List<Rs2ItemModel> inventory = Arrays.asList(item(RANARR, 0), item(GRIMY_RANARR, 1), item(GRIMY_RANARR, 4), item(RANARR, 5), item(GRIMY_RANARR, 7));
        try (MockedStatic<Rs2Inventory> rs2Inventory = mockStatic(Rs2Inventory.class, Mockito.CALLS_REAL_METHODS)) {
            rs2Inventory.when(Rs2Inventory::items).thenAnswer(invocation -> inventory.stream());
            List<Rs2ItemModel> slots = BanksBankStanderScript.slotsInOrder(GRIMY_RANARR, InteractOrder.EFFICIENT_ROW);
            assertEquals(Arrays.asList(1, 7, 4), slots.stream().map(Rs2ItemModel::getSlot).collect(Collectors.toList()));
        }
    }

    @Test
    void slotsAreRebuiltAfterInventoryChanges() {
        try (MockedStatic<Rs2Inventory> rs2Inventory = mockStatic(Rs2Inventory.class, Mockito.CALLS_REAL_METHODS)) {
            rs2Inventory.when(Rs2Inventory::items).thenAnswer(invocation -> Collections.<Rs2ItemModel>emptyList().stream());
            assertTrue(BanksBankStanderScript.slotsInOrder(GRIMY_RANARR, InteractOrder.STANDARD).isEmpty());

            List<Rs2ItemModel> restocked = Arrays.asList(item(GRIMY_RANARR, 0), item(GRIMY_RANARR, 1));
            rs2Inventory.when(Rs2Inventory::items).thenAnswer(invocation -> restocked.stream());
            assertEquals(2, BanksBankStanderScript.slotsInOrder(GRIMY_RANARR, InteractOrder.STANDARD).size());
        }
    }

    private static BanksBankStanderConfig config(String secondItem, int secondQuantity, int thirdQuantity, int fourthQuantity) {
        return config(secondItem, secondQuantity, "", thirdQuantity, "", fourthQuantity);
    }

    private static BanksBankStanderConfig config(String secondItem, int secondQuantity, String thirdItem, int thirdQuantity, String fourthItem, int fourthQuantity) {
        BanksBankStanderConfig config = mock(BanksBankStanderConfig.class);
        when(config.secondItemIdentifier()).thenReturn(secondItem);
        when(config.secondItemQuantity()).thenReturn(secondQuantity);
        when(config.thirdItemIdentifier()).thenReturn(thirdItem);
        when(config.thirdItemQuantity()).thenReturn(thirdQuantity);
        when(config.fourthItemIdentifier()).thenReturn(fourthItem);
        when(config.fourthItemQuantity()).thenReturn(fourthQuantity);
        return config;
    }

    private static Rs2ItemModel item(int id, int slot) {
        Rs2ItemModel item = mock(Rs2ItemModel.class);
        when(item.getId()).thenReturn(id);
        when(item.getSlot()).thenReturn(slot);
        return item;
    }
}
