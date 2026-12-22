package net.runelite.client.plugins.microbot.revkiller;

import net.runelite.api.Client;
import net.runelite.api.ItemID;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileitem.Rs2TileItemCache;
import net.runelite.client.plugins.microbot.api.tileitem.Rs2TileItemQueryable;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2GroundItem;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

class RevKillerFightLootBankTest {

    @Test
    void fallbackGoblinSpotFightsGoblinsInsteadOfWalkingBackToImps() {
        WorldPoint goblinSpot = new WorldPoint(3226, 10067, 0);
        revKillerScript script = spy(new revKillerScript());
        script.selectedRev = "Revenant goblin";
        script.selectedWP = goblinSpot;
        doReturn(true).when(script).playerCheck();
        revKillerConfig config = mock(revKillerConfig.class);
        when(config.selectedRev()).thenReturn(revKillerConfig.RevSelections.IMP);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
        Rs2NpcQueryable goblins = mock(Rs2NpcQueryable.class);
        Rs2NpcQueryable imps = mock(Rs2NpcQueryable.class);
        when(cache.query()).thenReturn(query);
        when(query.withName("Revenant goblin")).thenReturn(goblins);
        when(query.withName("Revenant imp")).thenReturn(imps);
        when(goblins.nearest()).thenReturn(mock(Rs2NpcModel.class));
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);

            script.fightrev(config);
        }

        assertEquals("Revenant goblin", script.selectedRev);
        assertEquals(goblinSpot, script.selectedWP);
    }

    @Test
    @Timeout(10)
    void valuableLootThatCannotBeTakenIsTriedOnceThenLeftForTheNextTick() {
        revKillerScript script = spy(new revKillerScript());
        doReturn(true).when(script).isRunning();
        Rs2TileItemCache cache = mock(Rs2TileItemCache.class);
        Rs2TileItemQueryable query = mock(Rs2TileItemQueryable.class);
        when(cache.query()).thenReturn(query);
        when(query.where(any())).thenReturn(query);
        when(query.toList()).thenReturn(List.of());
        AtomicInteger attempts = new AtomicInteger();
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2GroundItem> ground = mockStatic(Rs2GroundItem.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getRs2TileItemCache).thenReturn(cache);
            ground.when(() -> Rs2GroundItem.isItemBasedOnValueOnGround(500, 12)).thenAnswer(i -> attempts.get() < 3);
            ground.when(() -> Rs2GroundItem.lootItemBasedOnValue(500, 12)).thenAnswer(i -> {
                attempts.incrementAndGet();
                return false;
            });

            script.loot();
        }

        assertEquals(1, attempts.get());
    }

    @Test
    @Timeout(10)
    void outOfAmmoTurnsThePluginOffAndSaysWhatToRestock() {
        List<String> events = bankRunWithEmptyBank(false);

        assertStoppedWith(events,
                "Revenant Killer stopped: 100 or fewer of your selected ammo in your bank. Put more than 100 of your selected ammo in your bank and start the plugin again.",
                "<html>Revenant Killer stopped: 100 or fewer of your selected ammo in your bank.<br>Put more than 100 of your selected ammo in your bank and start the plugin again.</html>");
        assertFalse(events.contains("log:Withdrawing Stamina potion"));
    }

    @Test
    @Timeout(10)
    void outOfSharksTurnsThePluginOffAndSaysWhatToRestock() {
        List<String> events = bankRunWithEmptyBank(true);

        assertStoppedWith(events,
                "Revenant Killer stopped: fewer than 10 Sharks in your bank. Put at least 10 Sharks in your bank and start the plugin again.",
                "<html>Revenant Killer stopped: fewer than 10 Sharks in your bank.<br>Put at least 10 Sharks in your bank and start the plugin again.</html>");
    }

    @Test
    void stockedDoseFollowsDoseOrderAndSkipsOneDose() {
        Rs2ItemModel oneDose = item("Stamina potion(1)", ItemID.STAMINA_POTION1, 8);
        Rs2ItemModel twoDose = item("Stamina potion(2)", ItemID.STAMINA_POTION2, 3);
        Rs2ItemModel threeDose = item("Stamina potion(3)", ItemID.STAMINA_POTION3, 5);

        assertSame(threeDose, revKillerScript.firstStockedDose(Stream.of(oneDose, twoDose, threeDose), revKillerScript.STAMINA_DOSES));
        assertSame(twoDose, revKillerScript.firstStockedDose(Stream.of(oneDose, twoDose), revKillerScript.STAMINA_DOSES));
        assertNull(revKillerScript.firstStockedDose(Stream.of(oneDose), revKillerScript.STAMINA_DOSES));
    }

    @Test
    @Timeout(10)
    void staminaWithdrawThatNeverHappensStopsAfterThreeTriesInsteadOfSpinning() {
        List<String> events = staminaBankPasses(false, false);

        assertTrue(events.contains("log:Could not take a Stamina potion(3) out of your bank (you have 5), trying again (1 of 3)"), events.toString());
        assertTrue(events.contains("log:Could not take a Stamina potion(3) out of your bank (you have 5), trying again (2 of 3)"), events.toString());
        assertFalse(events.contains("log:Could not take a Stamina potion(3) out of your bank (you have 5), trying again (3 of 3)"), events.toString());
        assertStoppedWith(events,
                "Revenant Killer stopped: could not withdraw Stamina potion(3) from your bank after 3 tries. Take a Stamina potion(3) out of your bank by hand and start the plugin again.",
                "<html>Revenant Killer stopped: could not withdraw Stamina potion(3) from your bank after 3 tries.<br>Take a Stamina potion(3) out of your bank by hand and start the plugin again.</html>");
    }

    @Test
    @Timeout(10)
    void staminaWithdrawThatClicksButNeverArrivesStopsAfterThreeTriesInsteadOfSpinning() {
        List<String> events = staminaBankPasses(true, false);

        assertTrue(events.contains("log:Could not take a Stamina potion(3) out of your bank (you have 5), trying again (1 of 3)"), events.toString());
        assertStoppedWith(events,
                "Revenant Killer stopped: could not withdraw Stamina potion(3) from your bank after 3 tries. Take a Stamina potion(3) out of your bank by hand and start the plugin again.",
                "<html>Revenant Killer stopped: could not withdraw Stamina potion(3) from your bank after 3 tries.<br>Take a Stamina potion(3) out of your bank by hand and start the plugin again.</html>");
    }

    @Test
    @Timeout(10)
    void fullInventoryWaitsForTheDepositAndSaysSoOnce() {
        List<String> events = staminaBankPasses(false, true);

        assertFalse(events.contains("stop"), events.toString());
        assertEquals(1, events.stream().filter("log:Your inventory is full, so the plugin will bank it before taking out a Stamina potion(3)."::equals).count(), events.toString());
        assertFalse(events.stream().anyMatch(e -> e.startsWith("log:Could not take")), events.toString());
    }

    private static List<String> staminaBankPasses(boolean withdrawClicks, boolean inventoryFull) {
        List<String> events = new ArrayList<>();
        revKillerScript script = spy(new revKillerScript());
        script.selectedRev = "Revenant imp";
        script.selectedArrow = ItemID.RUNE_ARROW;
        doNothing().when(script).handleBreaks();
        doReturn(false).when(script).isItTimeToGo();
        doReturn(true).when(script).equipChargedGloryAtBank();
        doReturn(true).when(script).equipDuelingRingAtBank();
        Rs2ItemModel stamina = item("Stamina potion(3)", ItemID.STAMINA_POTION3, 5);
        List<Rs2ItemModel> bankItems = List.of(item("Stamina potion(1)", ItemID.STAMINA_POTION1, 8), stamina);
        Rs2ItemModel rangingInInventory = item("Ranging potion(4)", ItemID.RANGING_POTION4, 1);
        Client client = mock(Client.class);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class)) {
            microbot.when(() -> Microbot.log(anyString())).thenAnswer(i -> {
                events.add("log:" + i.getArgument(0));
                return null;
            });
            microbot.when(() -> Microbot.stopPlugin(revKillerPlugin.class)).thenAnswer(i -> {
                events.add("stop");
                return true;
            });
            microbot.when(() -> Microbot.showMessage(anyString())).thenAnswer(i -> {
                events.add("popup:" + i.getArgument(0));
                return null;
            });
            microbot.when(Microbot::getClient).thenReturn(client);
            random.when(() -> Rs2Random.nextInt(anyInt(), anyInt(), anyDouble(), anyBoolean())).thenReturn(1);
            bank.when(Rs2Bank::isOpen).thenReturn(true);
            bank.when(() -> Rs2Bank.count(ItemID.RUNE_ARROW)).thenReturn(1000);
            bank.when(Rs2Bank::getAll).thenAnswer(i -> bankItems.stream());
            bank.when(() -> Rs2Bank.withdrawX(ItemID.STAMINA_POTION3, 1)).thenReturn(withdrawClicks);
            inventory.when(() -> Rs2Inventory.contains(any(Predicate.class)))
                    .thenAnswer(i -> ((Predicate<Rs2ItemModel>) i.getArgument(0)).test(rangingInInventory));
            inventory.when(() -> Rs2Inventory.count(ItemID.SHARK)).thenReturn(10);
            inventory.when(Rs2Inventory::isFull).thenReturn(inventoryFull);

            script.Bankfortrip();
            script.Bankfortrip();
            assertFalse(events.contains("stop"), events.toString());
            script.Bankfortrip();

            bank.verify(() -> Rs2Bank.withdrawX(ItemID.STAMINA_POTION3, 1), times(inventoryFull ? 0 : 3));
            bank.verify(() -> Rs2Bank.withdrawX(eq(ItemID.STAMINA_POTION1), anyInt()), never());
            bank.verify(() -> Rs2Bank.withdrawX(any(Predicate.class), anyInt()), never());
        }
        return events;
    }

    private static Rs2ItemModel item(String name, int id, int quantity) {
        Rs2ItemModel item = mock(Rs2ItemModel.class);
        when(item.getName()).thenReturn(name);
        when(item.getId()).thenReturn(id);
        when(item.getQuantity()).thenReturn(quantity);
        return item;
    }

    private static void assertStoppedWith(List<String> events, String message, String popup) {
        int logged = events.indexOf("log:" + message);
        int stopped = events.indexOf("stop");
        int shown = events.indexOf("popup:" + popup);
        assertTrue(logged >= 0, events.toString());
        assertTrue(stopped > logged, events.toString());
        assertTrue(shown > stopped, events.toString());
        assertEquals(1, events.stream().filter("stop"::equals).count());
    }

    private static List<String> bankRunWithEmptyBank(boolean ammoAndPotionsInBank) {
        List<String> events = new ArrayList<>();
        revKillerScript script = spy(new revKillerScript());
        script.selectedRev = "Revenant imp";
        script.selectedArrow = ItemID.RUNE_ARROW;
        doNothing().when(script).handleBreaks();
        doReturn(false).when(script).isItTimeToGo();
        doReturn(true).when(script).equipChargedGloryAtBank();
        doReturn(true).when(script).equipDuelingRingAtBank();
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class)) {
            microbot.when(() -> Microbot.log(anyString())).thenAnswer(i -> {
                events.add("log:" + i.getArgument(0));
                return null;
            });
            microbot.when(() -> Microbot.stopPlugin(revKillerPlugin.class)).thenAnswer(i -> {
                events.add("stop");
                return true;
            });
            microbot.when(() -> Microbot.showMessage(anyString())).thenAnswer(i -> {
                events.add("popup:" + i.getArgument(0));
                return null;
            });
            random.when(() -> Rs2Random.nextInt(anyInt(), anyInt(), anyDouble(), anyBoolean())).thenReturn(1);
            bank.when(Rs2Bank::isOpen).thenReturn(true);
            if (ammoAndPotionsInBank) {
                bank.when(() -> Rs2Bank.count(ItemID.RUNE_ARROW)).thenReturn(1000);
                List<Rs2ItemModel> bankItems = List.of(item("Stamina potion(4)", ItemID.STAMINA_POTION4, 1), item("Ranging potion(4)", ItemID.RANGING_POTION4, 1));
                bank.when(Rs2Bank::getAll).thenAnswer(i -> bankItems.stream());
            }

            script.Bankfortrip();
        }
        return events;
    }
}
