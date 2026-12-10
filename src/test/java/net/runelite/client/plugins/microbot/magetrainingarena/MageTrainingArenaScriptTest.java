package net.runelite.client.plugins.microbot.magetrainingarena;

import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.magetrainingarena.enums.Rooms;
import net.runelite.client.plugins.microbot.magetrainingarena.enums.TelekineticRooms;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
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
    void firstStuckTriesUseCanvasClick() {
        assertTrue(MageTrainingArenaScript.useCanvasClick(0));
        assertTrue(MageTrainingArenaScript.useCanvasClick(MageTrainingArenaScript.TELEKINETIC_CANVAS_ATTEMPTS - 1));
    }

    @Test
    void repeatedStuckTriesFallBackToWalker() {
        assertFalse(MageTrainingArenaScript.useCanvasClick(MageTrainingArenaScript.TELEKINETIC_CANVAS_ATTEMPTS));
    }

    @Test
    void stuckBelowLimitStaysInMaze() {
        assertFalse(MageTrainingArenaScript.shouldLeaveStuckMaze(MageTrainingArenaScript.TELEKINETIC_MAX_STUCK - 1));
    }

    @Test
    void stuckAtLimitLeavesMaze() {
        assertTrue(MageTrainingArenaScript.shouldLeaveStuckMaze(MageTrainingArenaScript.TELEKINETIC_MAX_STUCK));
    }

    @Test
    void walkerFallbackComesBeforeLeavingMaze() {
        assertTrue(MageTrainingArenaScript.TELEKINETIC_CANVAS_ATTEMPTS < MageTrainingArenaScript.TELEKINETIC_MAX_STUCK);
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
}
