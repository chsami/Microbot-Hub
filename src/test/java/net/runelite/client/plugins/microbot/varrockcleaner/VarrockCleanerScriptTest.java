package net.runelite.client.plugins.microbot.varrockcleaner;

import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class VarrockCleanerScriptTest {

    private static final String KIT_MESSAGE = "You will need a full archaeology kit to clean your finds. Leather gloves and boots, rock pick, trowel and specimen brush. You can find them on the tool rack.";

    @Test
    void missingRockPickIsReported() {
        Set<String> worn = new HashSet<>(Arrays.asList("Leather gloves", "Leather boots"));
        Set<String> carried = new HashSet<>(Arrays.asList("Trowel", "Specimen brush", "Antique lamp"));

        assertEquals("Museum Cleaner stopped: missing Rock pick. Take it from the Tools rack and start again.",
                VarrockCleanerScript.kitProblem(worn::contains, carried::contains));
    }

    @Test
    void fullKitHasNoProblem() {
        Set<String> worn = new HashSet<>(Arrays.asList("Leather gloves", "Leather boots"));
        Set<String> carried = new HashSet<>(Arrays.asList("Rock pick", "Trowel", "Specimen brush"));

        assertNull(VarrockCleanerScript.kitProblem(worn::contains, carried::contains));
    }

    @Test
    void carriedGlovesAndBootsAreReportedAsNotWorn() {
        Set<String> carried = new HashSet<>(Arrays.asList("Rock pick", "Trowel", "Specimen brush", "Leather gloves", "Leather boots"));

        assertEquals("Museum Cleaner stopped: you are not wearing Leather gloves and Leather boots. Equip them and start again.",
                VarrockCleanerScript.kitProblem(name -> false, carried::contains));
    }

    @Test
    void severalMissingToolsAreJoinedWithAnd() {
        Set<String> worn = new HashSet<>(Arrays.asList("Leather gloves", "Leather boots"));
        Set<String> carried = new HashSet<>(Arrays.asList("Specimen brush"));

        assertEquals("Museum Cleaner stopped: missing Rock pick and Trowel. Take them from the Tools rack and start again.",
                VarrockCleanerScript.kitProblem(worn::contains, carried::contains));
        assertEquals("A, B and C", VarrockCleanerScript.joinList(List.of("A", "B", "C")));
    }

    @Test
    void missingAndNotWornItemsAreNamedInSeparateSentences() {
        Set<String> carried = new HashSet<>(Arrays.asList("Trowel", "Specimen brush", "Leather gloves"));

        assertEquals("Museum Cleaner stopped: you are missing Leather boots and Rock pick. You are not wearing Leather gloves. "
                        + "Wear leather gloves and boots, carry a rock pick, trowel and specimen brush from the Tools rack, then start again.",
                VarrockCleanerScript.kitProblem(name -> false, carried::contains));
    }

    @Test
    void kitRefusalGameMessageIsDetected() {
        assertTrue(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, KIT_MESSAGE));
        assertTrue(VarrockCleanerScript.isKitRefusal(ChatMessageType.MESBOX, KIT_MESSAGE));
    }

    @Test
    void otherMessagesAreNotKitRefusals() {
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, "You clean the find with your brush."));
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.PUBLICCHAT, KIT_MESSAGE));
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, null));
    }

    @Test
    void itemsThePlayerBroughtAreKept() {
        int staffOfAir = 1381;
        int hammer = 2347;
        int bones = 526;
        Set<Integer> starting = new HashSet<>(Arrays.asList(staffOfAir, hammer));

        assertTrue(VarrockCleanerScript.keepsItem(staffOfAir, "Staff of air", starting));
        assertTrue(VarrockCleanerScript.keepsItem(hammer, "Hammer", starting));
        assertTrue(VarrockCleanerScript.keepsItem(675, "Rock pick", starting));
        assertTrue(VarrockCleanerScript.keepsItem(4447, "Antique lamp", starting));
        assertFalse(VarrockCleanerScript.keepsItem(bones, "Bones", starting));
    }

    @Test
    void cleaningResultsInTheBagAtStartAreNotTreatedAsBrought() {
        Set<Integer> brought = VarrockCleanerScript.broughtItemIds(Stream.of(
                item(1381, "Staff of air"),
                item(2347, "Hammer"),
                item(1275, "Rune pickaxe"),
                item(526, "Bones"),
                item(1469, "Broken glass"),
                item(1203, "Iron dagger"),
                item(440, "Iron ore"),
                item(11175, "Uncleaned find"),
                item(11179, "Old coin")));

        assertEquals(new HashSet<>(Arrays.asList(1381, 2347, 1275)), brought);
        assertFalse(VarrockCleanerScript.keepsItem(526, "Bones", brought));
        assertTrue(VarrockCleanerScript.keepsItem(1275, "Rune pickaxe", brought));
    }

    @Test
    void cleanStopsWhenTheGameRefusesTheKit() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        script.currentState = VarrockCleanerScript.State.CLEAN_FIND;
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class, RETURNS_DEEP_STUBS);
        when(cache.query().interact(ObjectID.SPECIMEN_TABLE_24556, "Clean")).thenAnswer(i -> {
            script.onKitRefused();
            return true;
        });
        try (MockedStatic<Microbot> micro = mockMicrobot(cache);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            equipment.when(() -> Rs2Equipment.isWearing(anyString(), eq(true))).thenReturn(true);
            stubContains(inventory, name -> true);

            script.cleanFinds();

            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class));
            micro.verify(() -> Microbot.showMessage(VarrockCleanerScript.kitRefusedReason()));
            assertEquals(VarrockCleanerScript.State.CLEAN_FIND, script.currentState);
        }
    }

    @Test
    void cleanWithNoFindsMovesToTheCrate() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        script.currentState = VarrockCleanerScript.State.CLEAN_FIND;
        try (MockedStatic<Microbot> micro = mockMicrobot(mock(Rs2TileObjectCache.class, RETURNS_DEEP_STUBS));
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            equipment.when(() -> Rs2Equipment.isWearing(anyString(), eq(true))).thenReturn(true);
            stubContains(inventory, name -> !name.equals("Uncleaned find"));

            script.cleanFinds();

            assertEquals(VarrockCleanerScript.State.STORAGE_CRATE, script.currentState);
            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class), never());
        }
    }

    @Test
    void crateStopsAfterThreeFailedTriesAndNamesTheFinds() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        script.currentState = VarrockCleanerScript.State.STORAGE_CRATE;
        try (MockedStatic<Microbot> micro = mockMicrobot(mock(Rs2TileObjectCache.class, RETURNS_DEEP_STUBS));
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            stubContains(inventory, name -> true);
            inventory.when(Rs2Inventory::items).thenAnswer(i -> Stream.of(item(11179, "Old coin"), item(11185, "Pottery"), item(11179, "Old coin"), item(526, "Bones")));

            for (int i = 0; i < VarrockCleanerScript.MAX_CRATE_ATTEMPTS; i++) {
                script.storeFindsInCrate();
            }
            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class), never());

            script.storeFindsInCrate();

            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class));
            micro.verify(() -> Microbot.showMessage(VarrockCleanerScript.crateFailedReason(List.of("Old coin", "Pottery"))));
        }
    }

    @Test
    void dropWaitsForTheInventoryToUpdateBeforeStopping() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        script.currentState = VarrockCleanerScript.State.DROP_ITEMS;
        try (MockedStatic<Microbot> micro = mockMicrobot(mock(Rs2TileObjectCache.class, RETURNS_DEEP_STUBS));
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            inventory.when(() -> Rs2Inventory.dropAllExcept(any(Predicate.class))).thenReturn(true);
            inventory.when(Rs2Inventory::isFull).thenReturn(true, true, false);

            script.dropUnwantedItems();

            assertEquals(VarrockCleanerScript.State.TAKE_UNCLEANED, script.currentState);
            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class), never());
        }
    }

    @Test
    void dropStopsAndNamesKeptItemsWhenTheBagStaysFull() {
        VarrockCleanerScript script = new VarrockCleanerScript();
        script.currentState = VarrockCleanerScript.State.DROP_ITEMS;
        try (MockedStatic<Microbot> micro = mockMicrobot(mock(Rs2TileObjectCache.class, RETURNS_DEEP_STUBS));
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            inventory.when(() -> Rs2Inventory.dropAllExcept(any(Predicate.class))).thenReturn(true);
            inventory.when(Rs2Inventory::isFull).thenReturn(true);
            inventory.when(Rs2Inventory::items).thenAnswer(i -> Stream.of(item(675, "Rock pick"), item(676, "Trowel"), item(670, "Specimen brush"),
                    item(1381, "Staff of air"), item(2347, "Hammer"), item(2347, "Hammer")));

            script.dropUnwantedItems();

            micro.verify(() -> Microbot.stopPlugin(VarrockCleanerPlugin.class));
            micro.verify(() -> Microbot.showMessage("Museum Cleaner stopped: your inventory has no free slots for Uncleaned finds. Items taking space: Staff of air and Hammer x2. "
                    + "Bank some of them (keep your rock pick, trowel and specimen brush) and start again."));
        }
    }

    @Test
    void fullBagOfLampsLeadsWithTheLampCount() {
        Stream.Builder<Rs2ItemModel> items = Stream.builder();
        items.add(item(675, "Rock pick")).add(item(676, "Trowel")).add(item(670, "Specimen brush"));
        for (int i = 0; i < 25; i++) {
            items.add(item(4447, "Antique lamp"));
        }

        assertEquals("Museum Cleaner stopped: your inventory is full of Antique lamps (25). Rub or bank them, then start again.",
                VarrockCleanerScript.fullInventoryReason(items.build()));
    }

    private static MockedStatic<Microbot> mockMicrobot(Rs2TileObjectCache cache) {
        MockedStatic<Microbot> micro = mockStatic(Microbot.class);
        Client client = mock(Client.class);
        micro.when(Microbot::getClient).thenReturn(client);
        micro.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
        return micro;
    }

    private static void stubContains(MockedStatic<Rs2Inventory> inventory, Predicate<String> held) {
        inventory.when(() -> Rs2Inventory.contains(any(String[].class))).thenAnswer(i ->
                Arrays.stream((String[]) i.getRawArguments()[0]).anyMatch(held));
    }

    private static Rs2ItemModel item(int id, String name) {
        Rs2ItemModel item = mock(Rs2ItemModel.class);
        when(item.getId()).thenReturn(id);
        when(item.getName()).thenReturn(name);
        return item;
    }
}
