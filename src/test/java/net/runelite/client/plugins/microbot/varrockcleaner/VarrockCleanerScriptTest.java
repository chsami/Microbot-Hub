package net.runelite.client.plugins.microbot.varrockcleaner;

import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.stubbing.Answer;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class VarrockCleanerScriptTest {

    private static final String REFUSAL = "You will need a full archaeology kit to clean your finds. Leather gloves and boots, rock pick, trowel and specimen brush. You can find them on the tool rack.";
    private static final Answer<Object> TRUE_FOR_BOOLEANS = invocation -> invocation.getMethod().getReturnType() == boolean.class
            ? Boolean.TRUE
            : RETURNS_DEFAULTS.answer(invocation);

    @AfterEach
    public void clearStatus() {
        Microbot.status = null;
    }

    @Test
    public void detectsKitRefusalFromTheGame() {
        assertTrue(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, REFUSAL));
        assertTrue(VarrockCleanerScript.isKitRefusal(ChatMessageType.MESBOX, REFUSAL));
    }

    @Test
    public void ignoresOtherMessages() {
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, "You clean the find with your brush."));
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.PUBLICCHAT, REFUSAL));
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, null));
    }

    @Test
    public void listsOnlyTheMissingTools() {
        List<String> carried = Arrays.asList("Trowel", "Specimen brush");
        assertEquals(Collections.singletonList("Rock pick"), VarrockCleanerScript.missingItems(VarrockCleanerScript.CARRIED_KIT, carried::contains));
        assertTrue(VarrockCleanerScript.missingItems(VarrockCleanerScript.WORN_KIT, Arrays.asList("Leather gloves", "Leather boots")::contains).isEmpty());
    }

    @Test
    public void keepsTheItemsThePlayerBroughtAndTheKit() {
        Map<Integer, Integer> brought = VarrockCleanerScript.countItems(Arrays.asList(
                item(1, "Staff of air", 0), item(2, "Hammer", 1), item(3, "Bones", 2), item(4, "Uncleaned find", 3)));
        List<Rs2ItemModel> carried = Arrays.asList(
                item(1, "Staff of air", 0), item(2, "Hammer", 1), item(3, "Bones", 2), item(3, "Bones", 3),
                item(5, "Broken glass", 4), item(6, "Antique lamp", 5), item(7, "Trowel", 6), item(8, "Rock pick", 7),
                item(9, "Specimen brush", 8), item(10, "Leather gloves", 9), item(11, "Leather boots", 10));
        assertEquals(new HashSet<>(Arrays.asList(3, 4)), VarrockCleanerScript.slotsToDrop(carried, brought));
    }

    @Test
    public void keepsABroughtItemThatWasMovedToAnotherSlot() {
        Map<Integer, Integer> brought = VarrockCleanerScript.countItems(Collections.singletonList(item(1, "Staff of air", 0)));
        assertTrue(VarrockCleanerScript.slotsToDrop(Collections.singletonList(item(1, "Staff of air", 20)), brought).isEmpty());
    }

    @Test
    public void fullBagWithNothingToCleanStopsWithAReason() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        List<Rs2ItemModel> bag = Collections.singletonList(item(3, "Bones", 0));
        List<String> kit = Arrays.asList("Rock pick", "Trowel", "Specimen brush");
        try (MockedStatic<Microbot> micro = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class, TRUE_FOR_BOOLEANS)) {
            inventory.when(() -> Rs2Inventory.contains(any(String[].class))).thenAnswer(invocation -> kit.contains(invocation.<String>getArgument(0)));
            inventory.when(Rs2Inventory::items).thenAnswer(invocation -> bag.stream());
            inventory.when(Rs2Inventory::isFull).thenReturn(true);

            script.takeUncleanedFinds();

            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class));
            micro.verify(Microbot::getRs2TileObjectCache, never());
            assertEquals(VarrockCleanerScript.FULL_BAG_REASON, Microbot.status);
        }
    }

    @Test
    public void missingKitReasonNamesTheItemsAndTheRack() {
        assertEquals("Museum Cleaner stopped: take Rock pick from the Tools rack next to the specimen table, then start again.",
                VarrockCleanerScript.missingKitReason(Collections.singletonList("Rock pick")));
        assertEquals("Museum Cleaner stopped: take Leather gloves, Rock pick and Specimen brush from the Tools rack next to the specimen table, then start again.",
                VarrockCleanerScript.missingKitReason(Arrays.asList("Leather gloves", "Rock pick", "Specimen brush")));
    }

    @Test
    public void stopsInsteadOfClickingAgainWhenTheTableRefusesTheKit() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        Client client = mock(Client.class);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class, RETURNS_DEEP_STUBS);
        when(cache.query().interact(ObjectID.SPECIMEN_TABLE_24556, "Clean")).thenAnswer(invocation -> {
            script.onKitRefused();
            return true;
        });
        try (MockedStatic<Microbot> micro = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class, TRUE_FOR_BOOLEANS);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class, TRUE_FOR_BOOLEANS)) {
            micro.when(Microbot::getClient).thenReturn(client);
            micro.when(Microbot::getRs2TileObjectCache).thenReturn(cache);

            script.cleanFinds();

            verify(cache.query(), times(1)).interact(ObjectID.SPECIMEN_TABLE_24556, "Clean");
            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class));
            assertEquals(VarrockCleanerScript.KIT_REFUSED_REASON, Microbot.status);
        }
    }

    @Test
    public void doesNotSwapOutTheGlovesThePlayerIsWearing() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        Rs2ItemModel barrowsGloves = mock(Rs2ItemModel.class);
        when(barrowsGloves.getName()).thenReturn("Barrows gloves");
        try (MockedStatic<Microbot> micro = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class, TRUE_FOR_BOOLEANS);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class)) {
            equipment.when(() -> Rs2Equipment.isWearing(anyString(), anyBoolean())).thenAnswer(invocation -> "Leather boots".equals(invocation.getArgument(0)));
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.GLOVES)).thenReturn(barrowsGloves);

            assertFalse(script.prepareKit());

            inventory.verify(() -> Rs2Inventory.wield(any(String[].class)), never());
            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class));
            assertEquals("Museum Cleaner stopped: take off your Barrows gloves and wear Leather gloves instead, then start again.", Microbot.status);
        }
    }

    @Test
    public void asksForRoomBeforeUsingTheRackWithAFullBag() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        try (MockedStatic<Microbot> micro = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class, TRUE_FOR_BOOLEANS)) {
            inventory.when(() -> Rs2Inventory.contains(any(String[].class))).thenAnswer(invocation -> !"Rock pick".equals(invocation.getArgument(0)));
            inventory.when(Rs2Inventory::emptySlotCount).thenReturn(0);

            assertFalse(script.prepareKit());

            micro.verify(Microbot::getRs2TileObjectCache, never());
            assertEquals("Museum Cleaner stopped: make room in your inventory for Rock pick from the Tools rack, then start again.", Microbot.status);
        }
    }

    private static Rs2ItemModel item(int id, String name, int slot) {
        Rs2ItemModel item = mock(Rs2ItemModel.class);
        when(item.getId()).thenReturn(id);
        when(item.getName()).thenReturn(name);
        when(item.getSlot()).thenReturn(slot);
        return item;
    }
}
