package net.runelite.client.plugins.microbot.giantsfoundry;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.giantsfoundry.enums.Stage;
import net.runelite.client.plugins.microbot.giantsfoundry.enums.State;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GiantsFoundryScriptTest {

    private static final WorldPoint TRIP_HAMMER_TILE = Stage.TRIP_HAMMER.getLocation();

    private MockedStatic<GiantsFoundryState> foundry;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Widget> widgets;
    private Rs2TileObjectQueryable objects;
    private GiantsFoundryScript script;

    @BeforeEach
    void setUp() {
        foundry = mockStatic(GiantsFoundryState.class);
        player = mockStatic(Rs2Player.class);
        microbot = mockStatic(Microbot.class);
        widgets = mockStatic(Rs2Widget.class);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        objects = mock(Rs2TileObjectQueryable.class);
        when(cache.query()).thenReturn(objects);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
        player.when(Rs2Player::getWorldLocation).thenReturn(TRIP_HAMMER_TILE);
        player.when(() -> Rs2Player.isAnimating(anyInt())).thenReturn(true);
        foundry.when(GiantsFoundryState::getProgressAmount).thenReturn(180);
        foundry.when(GiantsFoundryState::getHeatAmount).thenReturn(694);
        script = new GiantsFoundryScript();
        script.setState(State.CRAFTING_WEAPON, false);
        script.lastQuality = 106;
    }

    @AfterEach
    void tearDown() {
        GiantsFoundryState.heatingCoolingState.stop();
        widgets.close();
        microbot.close();
        player.close();
        foundry.close();
    }

    private void armHeatAction() {
        HeatActionStateMachine machine = GiantsFoundryState.heatingCoolingState;
        machine.setup(false, false, "cools");
        machine.setCoolingTicks(0);
        machine.setHeatingTicks(-1);
        machine.setEstimatedDuration(12);
    }

    private void tick(Stage stage, int quality, int change) {
        foundry.when(GiantsFoundryState::getCurrentStage).thenReturn(stage);
        foundry.when(GiantsFoundryState::getQualityAmount).thenReturn(quality);
        foundry.when(() -> GiantsFoundryState.getHeatChangeNeeded()).thenReturn(change);
        script.handleGameLoop();
    }

    @Test
    void qualityDroppingAfterTheStageEndsBreaksTheHeatActionWaitAndCools() {
        armHeatAction();

        tick(Stage.GRINDSTONE, 101, -40);

        verify(objects).interact(GiantsFoundryScript.WATERFALL, "Cool-preform");
        assertEquals(State.COOLING_DOWN, GiantsFoundryScript.state);
    }

    @Test
    void aMissedHeatActionDoesNotArmTheWaitThatHidesTheNextAttempt() {
        tick(Stage.GRINDSTONE, 101, -40);

        assertEquals(0, GiantsFoundryState.heatingCoolingState.getRemainingDuration());
        assertTrue(script.doAction);

        tick(Stage.GRINDSTONE, 96, -40);

        verify(objects, times(2)).interact(GiantsFoundryScript.WATERFALL, "Cool-preform");
    }

    @Test
    void steadyQualityKeepsWaitingOnTheHeatAction() {
        armHeatAction();

        tick(Stage.GRINDSTONE, 106, -40);

        verify(objects, never()).interact(anyInt(), anyString());
        assertTrue(GiantsFoundryState.heatingCoolingState.getRemainingDuration() > 0);
    }

    @Test
    void qualityDropAtTheCurrentToolDoesNotClickTheSameToolAgain() {
        tick(Stage.TRIP_HAMMER, 101, 0);

        foundry.verify(() -> GiantsFoundryState.getStageObject(Stage.TRIP_HAMMER), never());
        assertFalse(script.doAction);
    }

    @Test
    void aBonusRepairOrAFreshPreformIsNotAQualityDrop() {
        assertFalse(script.onQualityChanged(110, false));
        script.lastQuality = 0;
        assertFalse(script.onQualityChanged(106, false));
        script.lastQuality = -1;
        assertFalse(script.onQualityChanged(0, false));
    }

    @Test
    void ruinedHandInGivesUpOnlyAfterTheTimeout() {
        assertFalse(GiantsFoundryScript.ruinedHandInTimedOut(0, 1_000_000));
        assertFalse(GiantsFoundryScript.ruinedHandInTimedOut(1_000, 1_000 + GiantsFoundryScript.RUINED_HAND_IN_TIMEOUT_MS));
        assertTrue(GiantsFoundryScript.ruinedHandInTimedOut(1_000, 1_001 + GiantsFoundryScript.RUINED_HAND_IN_TIMEOUT_MS));
    }

    @Test
    void anItemInTheShieldSlotWithAnEmptyWeaponSlotIsBlocked() {
        assertTrue(GiantsFoundryScript.hasBlockingEquipment(null, mock(Rs2ItemModel.class)));
    }

    @Test
    void onlyAPreformOrEmptyHandsPassTheEquipmentCheck() {
        Rs2ItemModel preform = mock(Rs2ItemModel.class);
        when(preform.getName()).thenReturn("Preform");
        Rs2ItemModel sword = mock(Rs2ItemModel.class);
        when(sword.getName()).thenReturn("Rune sword");

        assertFalse(GiantsFoundryScript.hasBlockingEquipment(null, null));
        assertFalse(GiantsFoundryScript.hasBlockingEquipment(preform, null));
        assertTrue(GiantsFoundryScript.hasBlockingEquipment(sword, null));
    }

    @Test
    void itemModeDoesNotClickTheCrucibleUntilTheItemIsSelected() {
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Dialogue> dialogue = mockStatic(Rs2Dialogue.class);
             MockedStatic<Rs2TileObjectModel> model = mockStatic(Rs2TileObjectModel.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            inventory.when(() -> Rs2Inventory.hasItem("Adamant platebody")).thenReturn(true);
            inventory.when(() -> Rs2Inventory.use("Adamant platebody")).thenReturn(true);
            global.when(() -> Global.sleepUntil(any(), anyInt())).thenReturn(false);

            assertFalse(script.addBarsWithInventoryUse("Adamant platebody"));

            verify(objects, never()).withId(anyInt());
        }
    }
}
