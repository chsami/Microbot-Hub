package net.runelite.client.plugins.microbot.magetrainingarena;

import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Skill;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.magetrainingarena.enums.Rooms;
import net.runelite.client.plugins.microbot.magetrainingarena.enums.TelekineticRooms;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2RunePouch;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Runes;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class MageTrainingArenaScriptTest {

    private static Widget item(int itemId) {
        Widget widget = mock(Widget.class);
        when(widget.getItemId()).thenReturn(itemId);
        return widget;
    }

    @Test
    void unloadedRewardListHasNoReward() {
        assertEquals(-1, MageTrainingArenaScript.findRewardIndex(null, 6908));
    }

    @Test
    void missingRewardIsNotClicked() {
        Widget[] widgets = {item(6908), item(6910)};
        assertEquals(-1, MageTrainingArenaScript.findRewardIndex(widgets, 6912));
    }

    @Test
    void matchingRewardReturnsItsIndex() {
        Widget[] widgets = {item(6908), null, item(6910)};
        assertEquals(2, MageTrainingArenaScript.findRewardIndex(widgets, 6910));
    }

    @Test
    void unknownPlayerLocationHasNoTelekineticRoom() {
        assertNull(MageTrainingArenaScript.findTelekineticRoom(null));
    }

    @Test
    void locationOutsideMazesHasNoTelekineticRoom() {
        assertNull(MageTrainingArenaScript.findTelekineticRoom(new WorldPoint(3363, 3318, 0)));
    }

    @Test
    void locationInsideMazeFindsItsTelekineticRoom() {
        assertEquals(TelekineticRooms.A, MageTrainingArenaScript.findTelekineticRoom(TelekineticRooms.A.getMaze()));
    }

    @Test
    void unknownPlayerLocationHasNotLeftTelekineticRoom() {
        assertFalse(MageTrainingArenaScript.hasLeftTelekineticRoom(null, TelekineticRooms.A));
    }

    @Test
    void locationInsideMazeHasNotLeftTelekineticRoom() {
        assertFalse(MageTrainingArenaScript.hasLeftTelekineticRoom(TelekineticRooms.A.getMaze(), TelekineticRooms.A));
    }

    @Test
    void locationInOtherMazeHasLeftTelekineticRoom() {
        assertTrue(MageTrainingArenaScript.hasLeftTelekineticRoom(TelekineticRooms.J.getMaze(), TelekineticRooms.A));
    }

    @Test
    void unknownPlayerLocationIsNotAwayFromTarget() {
        assertFalse(MageTrainingArenaScript.isAwayFrom(null, new WorldPoint(3334, 9718, 0)));
    }

    @Test
    void playerOnTargetIsNotAwayFromTarget() {
        WorldPoint target = new WorldPoint(3334, 9718, 0);
        assertFalse(MageTrainingArenaScript.isAwayFrom(new WorldPoint(3334, 9718, 0), target));
    }

    @Test
    void playerElsewhereIsAwayFromTarget() {
        assertTrue(MageTrainingArenaScript.isAwayFrom(new WorldPoint(3335, 9718, 0), new WorldPoint(3334, 9718, 0)));
    }

    @Test
    void unchangedPositionAfterClickIsStuck() {
        assertTrue(MageTrainingArenaScript.isStuck(new WorldPoint(3335, 9718, 1), new WorldPoint(3335, 9718, 1)));
    }

    @Test
    void changedPositionAfterClickIsNotStuck() {
        assertFalse(MageTrainingArenaScript.isStuck(new WorldPoint(3335, 9718, 1), new WorldPoint(3336, 9718, 1)));
    }

    @Test
    void unknownPositionBeforeClickIsNotStuck() {
        assertFalse(MageTrainingArenaScript.isStuck(null, new WorldPoint(3335, 9718, 1)));
    }

    @Test
    void unknownPositionAfterClickIsNotStuck() {
        assertFalse(MageTrainingArenaScript.isStuck(new WorldPoint(3335, 9718, 1), null));
    }

    @Test
    void clickThatDoesNotMoveThePlayerAddsAStuckTry() {
        WorldPoint tile = new WorldPoint(3347, 9690, 1);
        assertEquals(3, MageTrainingArenaScript.nextStuckCount(tile, tile, 2));
    }

    @Test
    void clickThatMovesThePlayerClearsStuckTries() {
        assertEquals(0, MageTrainingArenaScript.nextStuckCount(new WorldPoint(3347, 9690, 1), new WorldPoint(3346, 9690, 1), 4));
    }

    @Test
    void playerThatNeverMovesSwitchesToWalkerThenLeavesMaze() {
        WorldPoint tile = new WorldPoint(3347, 9690, 1);
        List<String> actions = new ArrayList<>();
        int stuckCount = 0;
        for (int click = 0; click < 20; click++) {
            actions.add(MageTrainingArenaScript.useCanvasClick(stuckCount) ? "canvas" : "walker");
            stuckCount = MageTrainingArenaScript.nextStuckCount(tile, tile, stuckCount);
            if (MageTrainingArenaScript.shouldLeaveStuckMaze(stuckCount)) {
                actions.add("leave");
                break;
            }
        }
        assertEquals(List.of("canvas", "canvas", "walker", "walker", "walker", "leave"), actions);
    }

    @Test
    void movementBetweenStuckClicksKeepsPlayerInMaze() {
        WorldPoint first = new WorldPoint(3347, 9690, 1);
        WorldPoint second = new WorldPoint(3346, 9690, 1);
        int stuckCount = 0;
        for (int click = 0; click < 20; click++) {
            WorldPoint before = click % 4 == 3 ? first : second;
            WorldPoint after = click % 4 == 3 ? second : before;
            stuckCount = MageTrainingArenaScript.nextStuckCount(before, after, stuckCount);
            assertFalse(MageTrainingArenaScript.shouldLeaveStuckMaze(stuckCount));
        }
    }

    @Test
    void stuckResetsBelowLimitKeepScriptRunning() {
        assertFalse(MageTrainingArenaScript.shouldStopAfterResets(MageTrainingArenaScript.TELEKINETIC_MAX_RESETS - 1));
    }

    @Test
    void stuckResetsAtLimitStopScript() {
        assertTrue(MageTrainingArenaScript.shouldStopAfterResets(MageTrainingArenaScript.TELEKINETIC_MAX_RESETS));
    }

    private static WorldView worldViewOnPlane(int plane) {
        WorldView worldView = mock(WorldView.class);
        when(worldView.getPlane()).thenReturn(plane);
        when(worldView.getBaseX()).thenReturn(3312);
        when(worldView.getBaseY()).thenReturn(9656);
        when(worldView.getSizeX()).thenReturn(104);
        when(worldView.getSizeY()).thenReturn(104);
        return worldView;
    }

    @Test
    void groundPlaneTargetResolvesOnUpperMazePlane() {
        WorldView worldView = worldViewOnPlane(2);
        WorldPoint target = new WorldPoint(3351, 9710, 0);
        assertNull(LocalPoint.fromWorld(worldView, target));
        assertEquals(LocalPoint.fromWorld(worldView, 3351, 9710), MageTrainingArenaScript.toLocalTarget(worldView, target));
    }

    @Test
    void groundPlaneTargetResolvesOnGroundMaze() {
        WorldView worldView = worldViewOnPlane(0);
        WorldPoint target = new WorldPoint(3339, 9713, 0);
        assertEquals(LocalPoint.fromWorld(worldView, target), MageTrainingArenaScript.toLocalTarget(worldView, target));
    }

    @Test
    void targetOutsideSceneHasNoLocalTarget() {
        assertNull(MageTrainingArenaScript.toLocalTarget(worldViewOnPlane(1), new WorldPoint(3363, 3318, 0)));
    }

    @Test
    void missingTargetHasNoLocalTarget() {
        assertNull(MageTrainingArenaScript.toLocalTarget(worldViewOnPlane(1), null));
    }

    @Test
    void unknownPlayerLocationHasNoRoom() {
        assertNull(MageTrainingArenaScript.findRoom(null));
    }

    @Test
    void locationInsideMazeIsTelekineticRoom() {
        assertEquals(Rooms.TELEKINETIC, MageTrainingArenaScript.findRoom(TelekineticRooms.A.getMaze()));
    }

    @Test
    void locationInsideRoomAreaFindsRoom() {
        assertEquals(Rooms.ALCHEMIST, MageTrainingArenaScript.findRoom(Rooms.ALCHEMIST.getExit()));
    }

    @Test
    void locationOutsideRoomsHasNoRoom() {
        assertNull(MageTrainingArenaScript.findRoom(new WorldPoint(3363, 3318, 0)));
    }

    @Test
    void unknownPlayerLocationIsNotFartherThanDistance() {
        assertFalse(MageTrainingArenaScript.isFartherThan(null, new WorldPoint(3363, 9640, 0), 10));
    }

    @Test
    void distantPlayerIsFartherThanDistance() {
        assertTrue(MageTrainingArenaScript.isFartherThan(new WorldPoint(3350, 9640, 0), new WorldPoint(3363, 9640, 0), 10));
    }

    @Test
    void nearbyPlayerIsNotFartherThanDistance() {
        assertFalse(MageTrainingArenaScript.isFartherThan(new WorldPoint(3360, 9640, 0), new WorldPoint(3363, 9640, 0), 10));
    }

    @Test
    void fullInventoryOfDragonstonesWithoutOrbsIsNotDeposited() {
        assertFalse(MageTrainingArenaScript.shouldDepositOrbs(true, false, true));
    }

    @Test
    void fullInventoryWithoutOrbsIsNotDeposited() {
        assertFalse(MageTrainingArenaScript.shouldDepositOrbs(true, false, false));
    }

    @Test
    void fullInventoryWithOrbsAndDragonstonesCastsBeforeDepositing() {
        assertFalse(MageTrainingArenaScript.shouldDepositOrbs(true, true, true));
    }

    @Test
    void fullInventoryWithOrbsIsDeposited() {
        assertTrue(MageTrainingArenaScript.shouldDepositOrbs(true, true, false));
    }

    @Test
    void inventoryWithFreeSlotsIsNotDeposited() {
        assertFalse(MageTrainingArenaScript.shouldDepositOrbs(false, true, false));
    }

    @Test
    void dragonstonesAreLootedWhileShapeSlotsRemainFree() {
        assertTrue(MageTrainingArenaScript.shouldLootDragonstone(MageTrainingArenaScript.ENCHANT_SHAPE_SLOTS + 1));
    }

    @Test
    void dragonstonesAreNotLootedIntoReservedShapeSlots() {
        assertFalse(MageTrainingArenaScript.shouldLootDragonstone(MageTrainingArenaScript.ENCHANT_SHAPE_SLOTS));
    }

    @Test
    void dragonstonesAreNotLootedIntoFullInventory() {
        assertFalse(MageTrainingArenaScript.shouldLootDragonstone(0));
    }

    private static Rs2ItemModel carried(int itemId, int quantity) {
        Rs2ItemModel item = mock(Rs2ItemModel.class);
        when(item.getId()).thenReturn(itemId);
        when(item.getQuantity()).thenReturn(quantity);
        return item;
    }

    private static void assertRoomCastable(boolean expected, Integer expectedStaff, Rooms room, int magicLevel, Map<Runes, Integer> pouchRunes, Rs2ItemModel shield, Rs2ItemModel... items) {
        Client client = mock(Client.class);
        when(client.getRealSkillLevel(Skill.MAGIC)).thenReturn(magicLevel);
        when(client.getBoostedSkillLevel(Skill.MAGIC)).thenReturn(magicLevel);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Equipment> equipment = mockStatic(Rs2Equipment.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2RunePouch> pouch = mockStatic(Rs2RunePouch.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            equipment.when(() -> Rs2Equipment.get(EquipmentInventorySlot.SHIELD)).thenReturn(shield);
            inventory.when(() -> Rs2Inventory.items()).thenAnswer(invocation -> Stream.of(items));
            inventory.when(Rs2Inventory::hasRunePouch).thenReturn(!pouchRunes.isEmpty());
            pouch.when(Rs2RunePouch::getRunes).thenReturn(pouchRunes);
            assertEquals(expected, room.getRequirements().getAsBoolean());
            if (expectedStaff == null)
                inventory.verify(() -> Rs2Inventory.wear(anyInt()), never());
            else
                inventory.verify(() -> Rs2Inventory.wear(expectedStaff.intValue()));
        }
    }

    @Test
    void everyRoomIsCastableWithRunesAndNoStaff() {
        for (Rooms room : Rooms.values())
            assertRoomCastable(true, null, room, 83, Map.of(), null,
                    carried(ItemID.AIRRUNE, 100), carried(ItemID.WATERRUNE, 100), carried(ItemID.EARTHRUNE, 100), carried(ItemID.FIRERUNE, 100),
                    carried(ItemID.LAWRUNE, 100), carried(ItemID.COSMICRUNE, 100), carried(ItemID.NATURERUNE, 100));
    }

    @Test
    void missingRunesWithoutStaffAreNotCastable() {
        assertRoomCastable(false, null, Rooms.TELEKINETIC, 83, Map.of(), null, carried(ItemID.LAWRUNE, 100));
    }

    @Test
    void pouchRunesCountWithoutStaff() {
        assertRoomCastable(true, null, Rooms.TELEKINETIC, 83, Map.of(Runes.LAW, 1), null, carried(ItemID.AIRRUNE, 1));
    }

    @Test
    void equippedTomeCoversRunesWithoutStaff() {
        assertRoomCastable(true, null, Rooms.ALCHEMIST, 83, Map.of(), carried(ItemID.TOME_OF_FIRE, 1), carried(ItemID.NATURERUNE, 1));
    }

    @Test
    void staffThatSavesRunesIsStillEquipped() {
        assertRoomCastable(true, ItemID.STAFF_OF_AIR, Rooms.TELEKINETIC, 83, Map.of(), null,
                carried(ItemID.AIRRUNE, 100), carried(ItemID.LAWRUNE, 1), carried(ItemID.STAFF_OF_FIRE, 1), carried(ItemID.STAFF_OF_AIR, 1));
    }

    @Test
    void alchemistRoomChecksTheAlchemySpellForTheLevel() {
        assertRoomCastable(false, null, Rooms.ALCHEMIST, 55, Map.of(), null, carried(ItemID.FIRERUNE, 4), carried(ItemID.NATURERUNE, 1));
        assertRoomCastable(true, null, Rooms.ALCHEMIST, 54, Map.of(), null, carried(ItemID.FIRERUNE, 3), carried(ItemID.NATURERUNE, 1));
    }

    @Test
    void highLevelEnchantsNeedEarthRunes() {
        assertRoomCastable(false, null, Rooms.ENCHANTMENT, 68, Map.of(), null,
                carried(ItemID.COSMICRUNE, 1), carried(ItemID.WATERRUNE, 15), carried(ItemID.EARTHRUNE, 14));
        assertRoomCastable(false, null, Rooms.ENCHANTMENT, 87, Map.of(), null,
                carried(ItemID.COSMICRUNE, 1), carried(ItemID.FIRERUNE, 20), carried(ItemID.EARTHRUNE, 19));
        assertRoomCastable(true, null, Rooms.ENCHANTMENT, 87, Map.of(), null,
                carried(ItemID.COSMICRUNE, 1), carried(ItemID.FIRERUNE, 20), carried(ItemID.EARTHRUNE, 20));
    }

    @Test
    void failedPeachesCheckIsRetriedOnTheNextCast() {
        try (MockedStatic<Rs2Magic> magic = mockStatic(Rs2Magic.class)) {
            magic.when(() -> Rs2Magic.canCast(MagicAction.BONES_TO_PEACHES)).thenReturn(false, true);
            assertEquals(MagicAction.BONES_TO_BANANAS, MageTrainingArenaScript.getBonesSpell());
            assertEquals(MagicAction.BONES_TO_PEACHES, MageTrainingArenaScript.getBonesSpell());
        }
    }
}
