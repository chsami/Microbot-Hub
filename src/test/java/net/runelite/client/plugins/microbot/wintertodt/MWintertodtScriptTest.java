package net.runelite.client.plugins.microbot.wintertodt;

import net.runelite.api.ItemID;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.wintertodt.enums.Brazier;
import net.runelite.client.plugins.microbot.wintertodt.enums.State;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MWintertodtScriptTest {

    private final State originalState = MWintertodtScript.state;

    @AfterEach
    void restoreState() {
        MWintertodtScript.state = originalState;
    }

    private State runAlmostDeadLoop(State startState, boolean hasKindling, boolean hasRoot, boolean inventoryFull) {
        MWintertodtScript script = new MWintertodtScript();
        script.wintertodtHp = 10;
        MWintertodtScript.state = startState;
        try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class)) {
            inventory.when(() -> Rs2Inventory.hasItem(ItemID.BRUMA_KINDLING)).thenReturn(hasKindling);
            inventory.when(() -> Rs2Inventory.hasItem(ItemID.BRUMA_ROOT)).thenReturn(hasRoot);
            inventory.when(Rs2Inventory::isFull).thenReturn(inventoryFull);
            script.handleMainLoop();
        }
        return MWintertodtScript.state;
    }

    @Test
    void almostDeadWithNothingToBurnChopsRoots() {
        assertEquals(State.CHOP_ROOTS, runAlmostDeadLoop(State.BURN_LOGS, false, false, false));
    }

    @Test
    void almostDeadWithRootsFeedsBrazier() {
        assertEquals(State.BURN_LOGS, runAlmostDeadLoop(State.CHOP_ROOTS, false, true, false));
    }

    @Test
    void almostDeadWithKindlingFeedsBrazierInsteadOfFletching() {
        assertEquals(State.BURN_LOGS, runAlmostDeadLoop(State.FLETCH_LOGS, true, true, false));
    }

    private Rs2TileObjectModel brazierWithSouthWestCorner(int x, int y) {
        Rs2TileObjectModel brazier = Mockito.mock(Rs2TileObjectModel.class);
        Mockito.when(brazier.getWorldLocation()).thenReturn(new WorldPoint(x, y, 0));
        Mockito.when(brazier.sizeX()).thenReturn(2);
        Mockito.when(brazier.sizeY()).thenReturn(2);
        Mockito.when(brazier.occupies(Mockito.any())).thenCallRealMethod();
        return brazier;
    }

    @Test
    void southEastBrazierMatchesByFootprintNotSouthWestCorner() {
        Rs2TileObjectModel brazier = brazierWithSouthWestCorner(1638, 3997);
        assertTrue(MWintertodtScript.isConfiguredBrazier(brazier, Brazier.SOUTH_EAST));
        assertFalse(MWintertodtScript.isConfiguredBrazier(brazier, Brazier.SOUTH_WEST));
    }

    @Test
    void southWestBrazierMatchesByFootprintNotSouthWestCorner() {
        Rs2TileObjectModel brazier = brazierWithSouthWestCorner(1620, 3997);
        assertTrue(MWintertodtScript.isConfiguredBrazier(brazier, Brazier.SOUTH_WEST));
        assertFalse(MWintertodtScript.isConfiguredBrazier(brazier, Brazier.SOUTH_EAST));
    }

    @Test
    void incapacitatedPyromancerOnlyCountsNearConfiguredBrazier() {
        WorldPoint southEastPyromancer = new WorldPoint(1641, 3996, 0);
        assertTrue(MWintertodtScript.isNearConfiguredBrazier(southEastPyromancer, Brazier.SOUTH_EAST));
        assertFalse(MWintertodtScript.isNearConfiguredBrazier(southEastPyromancer, Brazier.SOUTH_WEST));
        assertFalse(MWintertodtScript.isNearConfiguredBrazier(null, Brazier.SOUTH_EAST));
    }
}
