package net.runelite.client.plugins.microbot.wintertodt;

import net.runelite.api.ItemID;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.wintertodt.enums.Brazier;
import net.runelite.client.plugins.microbot.wintertodt.enums.State;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MWintertodtScriptTest {

    private final State originalState = MWintertodtScript.state;
    private final MWintertodtConfig originalConfig = MWintertodtScript.config;

    @AfterEach
    void restoreState() throws Exception {
        MWintertodtScript.state = originalState;
        MWintertodtScript.config = originalConfig;
        Field lockState = MWintertodtScript.class.getDeclaredField("lockState");
        lockState.setAccessible(true);
        lockState.setBoolean(null, false);
    }

    private MWintertodtConfig config(boolean relightBrazier) {
        MWintertodtConfig config = Mockito.mock(MWintertodtConfig.class);
        Mockito.when(config.relightBrazier()).thenReturn(relightBrazier);
        Mockito.when(config.brazierLocation()).thenReturn(Brazier.SOUTH_EAST);
        return config;
    }

    private MWintertodtScript scriptWithPyromancer(Rs2NpcModel pyromancer) {
        MWintertodtScript script = Mockito.spy(new MWintertodtScript());
        Mockito.doReturn(pyromancer).when(script).findIncapacitatedPyromancer();
        return script;
    }

    private void stubRejuvenationPotion(MockedStatic<Rs2Inventory> inventory, boolean hasPotion) {
        inventory.when(() -> Rs2Inventory.hasItem(ItemID.REJUVENATION_POTION_4, ItemID.REJUVENATION_POTION_3,
                ItemID.REJUVENATION_POTION_2, ItemID.REJUVENATION_POTION_1)).thenReturn(hasPotion);
    }

    @Test
    void relightOffNeverEntersLightBrazier() {
        MWintertodtScript.config = config(false);
        MWintertodtScript.state = State.BURN_LOGS;
        MWintertodtScript script = scriptWithPyromancer(null);
        Rs2TileObjectModel unlitBrazier = Mockito.mock(Rs2TileObjectModel.class);
        assertFalse(script.shouldLightBrazier(true, false, null, unlitBrazier));
        assertEquals(State.BURN_LOGS, MWintertodtScript.state);
    }

    @Test
    void relightOnEntersLightBrazierWhenPyromancerIsUp() {
        MWintertodtScript.config = config(true);
        MWintertodtScript.state = State.BURN_LOGS;
        MWintertodtScript script = scriptWithPyromancer(null);
        Rs2TileObjectModel unlitBrazier = Mockito.mock(Rs2TileObjectModel.class);
        try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class)) {
            stubRejuvenationPotion(inventory, false);
            assertTrue(script.shouldLightBrazier(true, false, null, unlitBrazier));
        }
        assertEquals(State.LIGHT_BRAZIER, MWintertodtScript.state);
    }

    @Test
    void downedPyromancerWithoutPotionKeepsWorkingAndLogsOnce() {
        MWintertodtScript.config = config(true);
        MWintertodtScript.state = State.BURN_LOGS;
        MWintertodtScript script = scriptWithPyromancer(Mockito.mock(Rs2NpcModel.class));
        Rs2TileObjectModel unlitBrazier = Mockito.mock(Rs2TileObjectModel.class);
        try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class);
             MockedStatic<Microbot> microbot = Mockito.mockStatic(Microbot.class)) {
            stubRejuvenationPotion(inventory, false);
            assertFalse(script.shouldLightBrazier(true, false, null, unlitBrazier));
            assertFalse(script.shouldLightBrazier(true, false, null, unlitBrazier));
            microbot.verify(() -> Microbot.log(Mockito.contains("south-east brazier is down")), Mockito.times(1));
            microbot.verify(() -> Microbot.log(Mockito.contains("Turn on 'Rejuvenation Potions' (Food section)")), Mockito.times(1));
        }
        assertEquals(State.BURN_LOGS, MWintertodtScript.state);
    }

    @Test
    void healPyromancerWaitsWhilePlayerIsStillWalkingOver() {
        MWintertodtScript.config = config(true);
        Rs2NpcModel pyromancer = Mockito.mock(Rs2NpcModel.class);
        MWintertodtScript script = scriptWithPyromancer(pyromancer);
        try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = Mockito.mockStatic(Rs2Player.class)) {
            stubRejuvenationPotion(inventory, true);
            player.when(Rs2Player::isMoving).thenReturn(true);
            assertTrue(script.healPyromancer());
        }
        Mockito.verify(pyromancer, Mockito.never()).click(Mockito.anyString());
    }

    @Test
    void downedPyromancerWithPotionStillEntersLightBrazierToHeal() {
        MWintertodtScript.config = config(true);
        MWintertodtScript.state = State.BURN_LOGS;
        MWintertodtScript script = scriptWithPyromancer(Mockito.mock(Rs2NpcModel.class));
        Rs2TileObjectModel unlitBrazier = Mockito.mock(Rs2TileObjectModel.class);
        try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class)) {
            stubRejuvenationPotion(inventory, true);
            assertTrue(script.shouldLightBrazier(true, false, null, unlitBrazier));
        }
        assertEquals(State.LIGHT_BRAZIER, MWintertodtScript.state);
    }

    @Test
    void brazierNameReadsLikeTheGame() {
        assertEquals("south-east", MWintertodtScript.brazierName(Brazier.SOUTH_EAST));
        assertEquals("south-west", MWintertodtScript.brazierName(Brazier.SOUTH_WEST));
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
