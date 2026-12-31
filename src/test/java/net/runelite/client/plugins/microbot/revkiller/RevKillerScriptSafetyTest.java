package net.runelite.client.plugins.microbot.revkiller;

import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.ItemID;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.kit.KitType;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.player.Rs2PlayerModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Pvp;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RevKillerScriptSafetyTest {

    @Test
    void onlyChargedDuelingRingCanTeleport() {
        assertTrue(hasDuelingTeleport("Ring of dueling(8)"));
        assertTrue(hasDuelingTeleport("Ring of dueling(1)"));
        assertFalse(hasDuelingTeleport("Ring of wealth (2)"));
        assertFalse(hasDuelingTeleport("Ring of dueling(#)"));
        assertFalse(hasDuelingTeleport(null));
    }

    @Test
    void onlyChargedGloryCanTeleport() {
        assertTrue(hasGloryTeleport("Amulet of glory(4)"));
        assertTrue(hasGloryTeleport("Amulet of glory(t6)"));
        assertTrue(hasGloryTeleport("Amulet of eternal glory"));
        assertFalse(hasGloryTeleport("Amulet of glory"));
        assertFalse(hasGloryTeleport("Amulet of glory(t)"));
        assertFalse(hasGloryTeleport("Amulet of power"));
        assertFalse(hasGloryTeleport(null));
    }

    @Test
    @Timeout(10)
    void fleeWithRingOfWealthRunsToFeroxInsteadOfTeleporting() {
        Rs2ItemModel ring = mock(Rs2ItemModel.class);
        when(ring.getName()).thenReturn("Ring of wealth (2)");
        assertFleesOnFoot(15, ring, null, EquipmentInventorySlot.RING, 0,
                "No charged Ring of dueling equipped, running to Ferox Enclave on foot. Wear a Ring of dueling to teleport out of the caves.");
    }

    @Test
    @Timeout(10)
    void fleeWithUnchargedGloryRunsToFeroxInsteadOfTeleporting() {
        Rs2ItemModel amulet = mock(Rs2ItemModel.class);
        when(amulet.getName()).thenReturn("Amulet of glory");
        assertFleesOnFoot(25, null, amulet, EquipmentInventorySlot.AMULET, 0,
                "No charged Amulet of glory equipped, running to Ferox Enclave on foot. Wear a charged Amulet of glory to teleport out of the caves.");
    }

    @Test
    @Timeout(10)
    void fleeAtLevelTwentyWithoutEitherItemNamesBoth() {
        assertFleesOnFoot(20, null, null, EquipmentInventorySlot.RING, 0,
                "No charged Ring of dueling or Amulet of glory equipped, running to Ferox Enclave on foot. Wear a Ring of dueling (and a charged glory) to teleport out of the caves.");
    }

    @Test
    @Timeout(10)
    void fleeStopsTeleportingAfterFiveFailedDuelingRingClicks() {
        Rs2ItemModel ring = mock(Rs2ItemModel.class);
        when(ring.getName()).thenReturn("Ring of dueling(8)");
        assertFleesOnFoot(15, ring, null, EquipmentInventorySlot.RING, revKillerScript.MAX_FLEE_TELEPORT_ATTEMPTS,
                "Teleport with Ring of dueling(8) failed 5 times, running to Ferox Enclave on foot.");
    }

    @Test
    @Timeout(10)
    void fleeStopsTeleportingAfterFiveFailedGloryClicks() {
        Rs2ItemModel amulet = mock(Rs2ItemModel.class);
        when(amulet.getName()).thenReturn("Amulet of glory(4)");
        assertFleesOnFoot(25, null, amulet, EquipmentInventorySlot.AMULET, revKillerScript.MAX_FLEE_TELEPORT_ATTEMPTS,
                "Teleport with Amulet of glory(4) failed 5 times, running to Ferox Enclave on foot.");
    }

    private static void assertFleesOnFoot(int wildernessLevel, Rs2ItemModel ring, Rs2ItemModel amulet, EquipmentInventorySlot teleportSlot, int expectedTeleportClicks, String expectedLog) {
        revKillerScript script = spy(new revKillerScript());
        doReturn(true).when(script).isRunning();
        script.shouldFlee = true;
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Pvp> pvp = mockStatic(Rs2Pvp.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            random.when(() -> Rs2Random.nextInt(anyInt(), anyInt(), anyDouble(), anyBoolean())).thenReturn(1);
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.RING)).thenReturn(ring);
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.AMULET)).thenReturn(amulet);
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3200, 10100, 0));
            player.when(Rs2Player::isTeleBlocked).thenReturn(false);
            pvp.when(() -> Rs2Pvp.getWildernessLevelFrom(any())).thenReturn(wildernessLevel);

            script.getAwayFromPker();

            equipment.verify(() -> Rs2Equipment.interact(eq(teleportSlot), anyString()), times(expectedTeleportClicks));
            walker.verify(() -> Rs2Walker.walkTo(BankLocation.FEROX_ENCLAVE.getWorldPoint()));
            microbot.verify(() -> Microbot.log(expectedLog));
            assertFalse(script.shouldFlee);
        }
    }

    private static boolean hasDuelingTeleport(String name) {
        Rs2ItemModel ring = name == null ? null : mock(Rs2ItemModel.class);
        if (ring != null) when(ring.getName()).thenReturn(name);
        try (MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class)) {
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.RING)).thenReturn(ring);
            return revKillerScript.hasDuelingTeleport();
        }
    }

    private static boolean hasGloryTeleport(String name) {
        Rs2ItemModel amulet = name == null ? null : mock(Rs2ItemModel.class);
        if (amulet != null) when(amulet.getName()).thenReturn(name);
        try (MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class)) {
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.AMULET)).thenReturn(amulet);
            return revKillerScript.hasGloryTeleport();
        }
    }

    @Test
    void onlyChargedGloryIsTakenFromTheBank() {
        assertTrue(revKillerScript.isChargedGlory(item("Amulet of glory(4)", ItemID.AMULET_OF_GLORY4)));
        assertTrue(revKillerScript.isChargedGlory(item("Amulet of glory(t6)", ItemID.AMULET_OF_GLORY_T6)));
        assertTrue(revKillerScript.isChargedGlory(item("Amulet of eternal glory", ItemID.AMULET_OF_ETERNAL_GLORY)));
        assertFalse(revKillerScript.isChargedGlory(item("Amulet of glory", ItemID.AMULET_OF_GLORY)));
        assertFalse(revKillerScript.isChargedGlory(item("Amulet of glory(t)", ItemID.AMULET_OF_GLORY_T)));
        assertFalse(revKillerScript.isChargedGlory(item("Amulet of power", ItemID.AMULET_OF_POWER)));
        assertFalse(revKillerScript.isChargedGlory(null));
    }

    @Test
    @Timeout(10)
    void ringOfWealthIsSwappedForAnyChargedRingOfDueling() {
        Rs2ItemModel wealth = item("Ring of wealth (1)", ItemID.RING_OF_WEALTH_1);
        BankRun run = runBankStep(EquipmentInventorySlot.RING, wealth, List.of(item("Ring of dueling(3)", ItemID.RING_OF_DUELING3)), false);

        assertTrue(run.result);
        assertEquals("Ring of dueling(3)", run.equipped.getName());
        assertTrue(run.inventory.isEmpty());
        assertTrue(run.events.contains("deposit:Ring of wealth (1)"));
        assertTrue(run.events.contains("log:Swapped your Ring of wealth (1) for the Ring of dueling(3) from your bank. Your Ring of wealth (1) is in your bank. The plugin needs a Ring of dueling to teleport out of the caves."));
        assertFalse(run.events.contains("stop"));
    }

    @Test
    @Timeout(10)
    void bankWithoutChargedRingOfDuelingStopsBeforeShowingWhy() {
        Rs2ItemModel wealth = item("Ring of wealth (1)", ItemID.RING_OF_WEALTH_1);
        BankRun run = runBankStep(EquipmentInventorySlot.RING, wealth, List.of(item("Ring of wealth (5)", ItemID.RING_OF_WEALTH_5)), false);

        assertFalse(run.result);
        assertEquals(List.of("log:Getting a Ring of dueling", "log:" + revKillerScript.NO_DUELING_RING_MESSAGE, "stop", "popup:" + revKillerScript.NO_DUELING_RING_POPUP), run.events);
        assertEquals(wealth, run.equipped);
    }

    @Test
    @Timeout(10)
    void bankLeavesWornRingOfDuelingAlone() {
        Rs2ItemModel dueling = item("Ring of dueling(5)", ItemID.RING_OF_DUELING5);
        BankRun run = runBankStep(EquipmentInventorySlot.RING, dueling, List.of(item("Ring of dueling(8)", ItemID.RING_OF_DUELING8)), false);

        assertTrue(run.result);
        assertEquals(dueling, run.equipped);
        assertTrue(run.events.isEmpty());
    }

    @Test
    @Timeout(10)
    void otherAmuletIsSwappedForChargedGlory() {
        Rs2ItemModel power = item("Amulet of power", ItemID.AMULET_OF_POWER);
        BankRun run = runBankStep(EquipmentInventorySlot.AMULET, power, List.of(
                item("Amulet of glory", ItemID.AMULET_OF_GLORY),
                item("Amulet of glory(t)", ItemID.AMULET_OF_GLORY_T),
                item("Amulet of glory(6)", ItemID.AMULET_OF_GLORY6)), true);

        assertTrue(run.result);
        assertEquals("Amulet of glory(6)", run.equipped.getName());
        assertTrue(run.inventory.isEmpty());
        assertTrue(run.events.contains("withdraw:Amulet of glory(6)"));
        assertTrue(run.events.contains("log:Swapped your Amulet of power for the Amulet of glory(6) from your bank. Your Amulet of power is in your bank. The plugin needs a charged Amulet of glory to teleport out of the caves."));
        assertFalse(run.events.contains("stop"));
    }

    @Test
    @Timeout(10)
    void emptyAmuletSlotWearsChargedGlory() {
        BankRun run = runBankStep(EquipmentInventorySlot.AMULET, null, List.of(item("Amulet of glory(4)", ItemID.AMULET_OF_GLORY4)), true);

        assertTrue(run.result);
        assertEquals("Amulet of glory(4)", run.equipped.getName());
        assertTrue(run.inventory.isEmpty());
        assertFalse(run.events.contains("stop"));
    }

    @Test
    @Timeout(10)
    void bankWithoutChargedGloryStopsBeforeShowingWhy() {
        Rs2ItemModel uncharged = item("Amulet of glory", ItemID.AMULET_OF_GLORY);
        BankRun run = runBankStep(EquipmentInventorySlot.AMULET, uncharged, List.of(item("Amulet of glory", ItemID.AMULET_OF_GLORY)), true);

        assertFalse(run.result);
        assertEquals(List.of("log:Getting a charged Amulet of glory", "log:" + revKillerScript.NO_GLORY_MESSAGE, "stop", "popup:" + revKillerScript.NO_GLORY_POPUP), run.events);
        assertEquals(uncharged, run.equipped);
    }

    @Test
    @Timeout(10)
    void bankLeavesWornChargedGloryAlone() {
        Rs2ItemModel glory = item("Amulet of glory(2)", ItemID.AMULET_OF_GLORY2);
        BankRun run = runBankStep(EquipmentInventorySlot.AMULET, glory, List.of(item("Amulet of glory(6)", ItemID.AMULET_OF_GLORY6)), true);

        assertTrue(run.result);
        assertEquals(glory, run.equipped);
        assertTrue(run.events.isEmpty());
    }

    @Test
    @Timeout(10)
    void bankLeavesWornEternalGloryAlone() {
        Rs2ItemModel eternal = item("Amulet of eternal glory", ItemID.AMULET_OF_ETERNAL_GLORY);
        BankRun run = runBankStep(EquipmentInventorySlot.AMULET, eternal, List.of(item("Amulet of glory(6)", ItemID.AMULET_OF_GLORY6)), true);

        assertTrue(run.result);
        assertEquals(eternal, run.equipped);
        assertTrue(run.inventory.isEmpty());
        assertTrue(run.events.isEmpty());
    }

    @Test
    @Timeout(10)
    void bankWithoutGloryDoesNotStopWhileEternalGloryIsWorn() {
        Rs2ItemModel eternal = item("Amulet of eternal glory", ItemID.AMULET_OF_ETERNAL_GLORY);
        BankRun run = runBankStep(EquipmentInventorySlot.AMULET, eternal, List.of(), true);

        assertTrue(run.result);
        assertEquals(eternal, run.equipped);
        assertFalse(run.events.contains("stop"));
        assertTrue(run.events.isEmpty());
    }

    @Test
    @Timeout(10)
    void unchargedTrimmedGloryIsSwappedForChargedGlory() {
        Rs2ItemModel trimmed = item("Amulet of glory(t)", ItemID.AMULET_OF_GLORY_T);
        BankRun run = runBankStep(EquipmentInventorySlot.AMULET, trimmed, List.of(item("Amulet of glory(4)", ItemID.AMULET_OF_GLORY4)), true);

        assertTrue(run.result);
        assertEquals("Amulet of glory(4)", run.equipped.getName());
        assertTrue(run.events.contains("deposit:Amulet of glory(t)"));
        assertFalse(run.events.contains("stop"));
    }

    private static final class BankRun {
        boolean result;
        Rs2ItemModel equipped;
        final List<Rs2ItemModel> inventory = new ArrayList<>();
        final List<String> events = new ArrayList<>();
    }

    private static Rs2ItemModel item(String name, int id) {
        Rs2ItemModel item = mock(Rs2ItemModel.class);
        when(item.getName()).thenReturn(name);
        when(item.getId()).thenReturn(id);
        return item;
    }

    @SuppressWarnings("unchecked")
    private static BankRun runBankStep(EquipmentInventorySlot slot, Rs2ItemModel worn, List<Rs2ItemModel> bankItems, boolean glory) {
        BankRun run = new BankRun();
        run.equipped = worn;
        int wornId = worn == null ? -1 : worn.getId();
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            microbot.when(() -> Microbot.log(anyString())).thenAnswer(i -> {
                run.events.add("log:" + i.getArgument(0));
                return null;
            });
            microbot.when(() -> Microbot.stopPlugin(revKillerPlugin.class)).thenAnswer(i -> {
                run.events.add("stop");
                return true;
            });
            microbot.when(() -> Microbot.showMessage(anyString())).thenAnswer(i -> {
                run.events.add("popup:" + i.getArgument(0));
                return null;
            });
            random.when(() -> Rs2Random.nextInt(anyInt(), anyInt(), anyDouble(), anyBoolean())).thenReturn(1);
            equipment.when(() -> Rs2Equipment.get(slot)).thenAnswer(i -> run.equipped);
            inventory.when(() -> Rs2Inventory.contains(any(Predicate.class)))
                    .thenAnswer(i -> run.inventory.stream().anyMatch(i.<Predicate<Rs2ItemModel>>getArgument(0)));
            inventory.when(() -> Rs2Inventory.contains(wornId)).thenAnswer(i -> run.inventory.contains(worn));
            bank.when(() -> Rs2Bank.get(any(Predicate.class)))
                    .thenAnswer(i -> bankItems.stream().filter(i.<Predicate<Rs2ItemModel>>getArgument(0)).findFirst().orElse(null));
            bank.when(() -> Rs2Bank.withdrawX(any(Predicate.class), eq(1))).thenAnswer(i -> {
                Rs2ItemModel taken = bankItems.stream().filter(i.<Predicate<Rs2ItemModel>>getArgument(0)).findFirst().orElse(null);
                if (taken == null) return false;
                run.events.add("withdraw:" + taken.getName());
                run.inventory.add(taken);
                return true;
            });
            inventory.when(() -> Rs2Inventory.interact(any(Predicate.class), eq("Wear"))).thenAnswer(i -> {
                Rs2ItemModel picked = run.inventory.stream().filter(i.<Predicate<Rs2ItemModel>>getArgument(0)).findFirst().orElse(null);
                if (picked == null) return false;
                run.inventory.remove(picked);
                if (run.equipped != null) run.inventory.add(run.equipped);
                run.equipped = picked;
                return true;
            });
            bank.when(() -> Rs2Bank.depositOne(wornId)).thenAnswer(i -> {
                run.events.add("deposit:" + worn.getName());
                return run.inventory.remove(worn);
            });

            revKillerScript script = new revKillerScript();
            run.result = glory ? script.equipChargedGloryAtBank() : script.equipDuelingRingAtBank();
        }
        return run;
    }

    @Test
    void cavesCheckKeepsLastKnownAnswerWhilePlayerLocationIsMissing() {
        revKillerScript script = new revKillerScript();
        try (MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            assertFalse(script.WeAreInTheCaves());

            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3200, 10100, 0));
            assertTrue(script.WeAreInTheCaves());

            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            assertTrue(script.WeAreInTheCaves());

            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3130, 3630, 0));
            assertFalse(script.WeAreInTheCaves());

            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            assertFalse(script.WeAreInTheCaves());
        }
    }

    @Test
    @Timeout(10)
    void fleeKeepsGoingWhenPlayerLocationGoesMissing() {
        Rs2ItemModel amulet = mock(Rs2ItemModel.class);
        when(amulet.getName()).thenReturn("Amulet of glory(4)");
        revKillerScript script = spy(new revKillerScript());
        doReturn(true).when(script).isRunning();
        script.shouldFlee = true;
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Pvp> pvp = mockStatic(Rs2Pvp.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            random.when(() -> Rs2Random.nextInt(anyInt(), anyInt(), anyDouble(), anyBoolean())).thenReturn(1);
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.AMULET)).thenReturn(amulet);
            player.when(Rs2Player::isTeleBlocked).thenReturn(false);
            pvp.when(() -> Rs2Pvp.getWildernessLevelFrom(any())).thenReturn(25);
            pvp.when(() -> Rs2Pvp.getWildernessLevelFrom(isNull())).thenThrow(new NullPointerException());
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3200, 10100, 0));
            assertTrue(script.WeAreInTheCaves());
            assertEquals(25, script.wildernessLevel());
            player.when(Rs2Player::getWorldLocation).thenReturn(null);

            script.getAwayFromPker();

            equipment.verify(() -> Rs2Equipment.interact(eq(EquipmentInventorySlot.AMULET), anyString()), times(revKillerScript.MAX_FLEE_TELEPORT_ATTEMPTS));
            walker.verify(() -> Rs2Walker.walkTo(BankLocation.FEROX_ENCLAVE.getWorldPoint()));
            assertFalse(script.shouldFlee);
        }
    }

    @Test
    @Timeout(10)
    void fleeFromDeepWildernessRetriesInsteadOfRunningOnFootWhilePlayerLocationIsMissing() {
        Rs2ItemModel ring = mock(Rs2ItemModel.class);
        when(ring.getName()).thenReturn("Ring of dueling(8)");
        Rs2ItemModel amulet = mock(Rs2ItemModel.class);
        when(amulet.getName()).thenReturn("Amulet of glory(4)");
        revKillerScript script = spy(new revKillerScript());
        doReturn(true).when(script).isRunning();
        script.shouldFlee = true;
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Pvp> pvp = mockStatic(Rs2Pvp.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            random.when(() -> Rs2Random.nextInt(anyInt(), anyInt(), anyDouble(), anyBoolean())).thenReturn(1);
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.RING)).thenReturn(ring);
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.AMULET)).thenReturn(amulet);
            player.when(Rs2Player::isTeleBlocked).thenReturn(false);
            pvp.when(() -> Rs2Pvp.getWildernessLevelFrom(any())).thenReturn(35);
            pvp.when(() -> Rs2Pvp.getWildernessLevelFrom(isNull())).thenThrow(new NullPointerException());
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3200, 10100, 0));
            assertTrue(script.WeAreInTheCaves());
            assertEquals(35, script.wildernessLevel());
            player.when(Rs2Player::getWorldLocation).thenReturn(null);

            script.getAwayFromPker();

            walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt()), never());
            walker.verify(() -> Rs2Walker.walkTo(BankLocation.FEROX_ENCLAVE.getWorldPoint()), never());
            equipment.verify(() -> Rs2Equipment.interact(any(EquipmentInventorySlot.class), anyString()), never());
            microbot.verify(() -> Microbot.log("Could not read our position while fleeing, retrying the escape."));
            microbot.verify(() -> Microbot.log(revKillerScript.noChargedTeleportMessage(35)), never());
            assertFalse(script.shouldFlee);
        }
    }

    @Test
    void failedPkCheckDoesNotLeaveTheFleeFlagSet() {
        revKillerScript script = spy(new revKillerScript());
        script.selectedRev = "Revenant imp";
        doReturn(true).when(script).isPkerAround();
        doThrow(new NullPointerException()).when(script).getAwayFromPker();
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            script.futurePKCheck();

            assertFalse(script.shouldFlee);
        }
    }

    @Test
    void emptyAmmoSlotHasNoAmmo() {
        try (MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class)) {
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.AMMO)).thenReturn(null);

            assertFalse(revKillerScript.hasEquippedAmmoAbove(50));
        }
    }

    @Test
    void ammoQuantityIsComparedAgainstThreshold() {
        Rs2ItemModel ammo = mock(Rs2ItemModel.class);
        when(ammo.getQuantity()).thenReturn(51);
        try (MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class)) {
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.AMMO)).thenReturn(ammo);

            assertTrue(revKillerScript.hasEquippedAmmoAbove(50));
            assertFalse(revKillerScript.hasEquippedAmmoAbove(51));
        }
    }

    @Test
    void playerAttackingUsIsAPkerWithoutReadingRawActorName() {
        Player local = mock(Player.class);
        Rs2PlayerModel attacker = attackerInteractingWith(local);

        assertTrue(isPkerAround(local, attacker));
        verify(local, never()).getName();
    }

    @Test
    void playerAttackingSomeoneElseIsNotAPker() {
        Player local = mock(Player.class);
        Actor other = mock(Actor.class);
        Rs2PlayerModel attacker = attackerInteractingWith(other);

        assertFalse(isPkerAround(local, attacker));
        verify(other, never()).getName();
    }

    @Test
    @Timeout(10)
    void kiteEndsQuietlyWhenTheKnightDisappearsDuringTheWait() {
        Rs2NpcModel knight = knightAt(new WorldPoint(3239, 10225, 0));

        kiteFrom(new WorldPoint(3244, 10225, 0), knight, knight, null);

        verify(knight, never()).click(anyString());
    }

    @Test
    @Timeout(10)
    void kiteEndsQuietlyWhenTheKnightIsAlreadyGoneAtTheWaitTile() {
        kiteFrom(new WorldPoint(3244, 10225, 0), new Rs2NpcModel[]{null});
    }

    @Test
    @Timeout(10)
    void kiteEndsQuietlyWhenTheKnightDisappearsBeforeWeReattackTheJam() {
        Rs2NpcModel knight = knightAt(new WorldPoint(3244, 10224, 0));

        kiteFrom(new WorldPoint(3248, 10225, 0), knight, null);

        verify(knight, never()).click(anyString());
    }

    @Test
    @Timeout(10)
    void jammedKnightIsStillAttacked() {
        Rs2NpcModel knight = knightAt(new WorldPoint(3244, 10224, 0));
        when(knight.click("Attack")).thenReturn(true);

        kiteFrom(new WorldPoint(3248, 10225, 0), knight);

        verify(knight).click("Attack");
    }

    private static Rs2NpcModel knightAt(WorldPoint tile) {
        Rs2NpcModel knight = mock(Rs2NpcModel.class);
        when(knight.getWorldLocation()).thenReturn(tile);
        return knight;
    }

    private static void kiteFrom(WorldPoint kiteTile, Rs2NpcModel... lookups) {
        WorldPoint startTile = new WorldPoint(3237, 10225, 0);
        AtomicInteger lookup = new AtomicInteger();
        AtomicReference<WorldPoint> position = new AtomicReference<>(kiteTile);
        revKillerScript script = spy(new revKillerScript());
        doReturn(true).when(script).isRunning();
        doReturn(false).when(script).isPkerAround();
        doReturn(false).when(script).playerCheck();
        doReturn(false).when(script).goodLootOnGround();
        doReturn(true).when(script).areWeEquipped();
        doReturn(false).when(script).isItTimeToGo();
        doReturn(false).when(script).weAreInCombat();
        doNothing().when(script).moveCameraToTile(any());
        doAnswer(i -> position.get().equals(startTile)
                ? knightAt(startTile)
                : lookups[Math.min(lookup.getAndIncrement(), lookups.length - 1)]).when(script).revenentKnight();
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            microbot.when(Microbot::isLoggedIn).thenReturn(true);
            random.when(() -> Rs2Random.between(anyInt(), anyInt())).thenReturn(20);
            random.when(() -> Rs2Random.nextInt(anyInt(), anyInt(), anyDouble(), anyBoolean())).thenReturn(1);
            player.when(Rs2Player::getWorldLocation).thenAnswer(i -> position.get());
            walker.when(() -> Rs2Walker.walkCanvas(any())).thenAnswer(i -> {
                position.set(i.getArgument(0));
                return null;
            });

            assertDoesNotThrow(script::kiteTheKnight);

            microbot.verify(() -> Microbot.logStackTrace(anyString(), any()), never());
        }
    }

    private static Rs2PlayerModel attackerInteractingWith(Actor target) {
        Rs2PlayerModel attacker = mock(Rs2PlayerModel.class);
        when(attacker.getName()).thenReturn("Attacker");
        when(attacker.getInteracting()).thenReturn(target);
        return attacker;
    }

    private static boolean isPkerAround(Player local, Rs2PlayerModel attacker) {
        Client client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(local);
        Map<KitType, String> gear = new EnumMap<>(KitType.class);
        gear.put(KitType.WEAPON, "Rune scimitar");
        gear.put(KitType.TORSO, "Rune platebody");
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Pvp> pvp = mockStatic(Rs2Pvp.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::isLoggedIn).thenReturn(true);
            microbot.when(Microbot::getClient).thenReturn(client);
            pvp.when(Rs2Pvp::isInWilderness).thenReturn(true);
            player.when(Rs2Player::getPlayersInCombatLevelRange).thenReturn(List.of(attacker));
            player.when(() -> Rs2Player.getPlayerEquipmentNames(attacker)).thenReturn(gear);

            return new revKillerScript().isPkerAround();
        }
    }
}
