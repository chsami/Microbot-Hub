package net.runelite.client.plugins.microbot.droslayer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class DroSlayerPostTaskEscapeTest {
    private static final WorldPoint FEROX = new WorldPoint(3149, 3634, 0);
    private static final WorldPoint EDGEVILLE_DUNGEON_ENTRY = new WorldPoint(3096, 9867, 0);
    private static final WorldPoint EDGEVILLE_DUNGEON_NORTH = new WorldPoint(3120, 9987, 0);
    private static final WorldPoint TAVERLEY_DUNGEON = new WorldPoint(2873, 9847, 0);

    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Equipment> equipment;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<DroSlayerRuntime> runtime;
    private MockedStatic<Microbot> microbot;

    @BeforeEach public void carryRingOfDueling() {
        inventory = mockStatic(Rs2Inventory.class);
        equipment = mockStatic(Rs2Equipment.class);
        player = mockStatic(Rs2Player.class);
        runtime = mockStatic(DroSlayerRuntime.class);
        microbot = mockStatic(Microbot.class, RETURNS_DEEP_STUBS);
        inventory.when(() -> Rs2Inventory.hasItem("Ring of dueling")).thenReturn(true);
        microbot.when(() -> Microbot.getClientThread().runOnClientThreadOptional(any()))
                .thenReturn(java.util.Optional.empty());
    }

    @AfterEach public void closeMocks() {
        microbot.close();
        runtime.close();
        player.close();
        equipment.close();
        inventory.close();
        DroSlayerPlugin.setState(DroSlayerState.IDLE);
    }

    @Test public void vannakaRouteThroughEdgevilleDungeonIsNotAborted() throws Exception {
        DroSlayerScript script = script(DroSlayerMaster.VANNAKA);
        assertFalse(escape(script, FEROX));
        assertFalse(escape(script, EDGEVILLE_DUNGEON_ENTRY));
        assertFalse(escape(script, DroSlayerMaster.VANNAKA.getLocation()));
    }

    @Test public void startingInsideTheMastersDungeonWalksToHimDirectly() throws Exception {
        assertFalse(escape(script(DroSlayerMaster.VANNAKA), EDGEVILLE_DUNGEON_ENTRY));
        assertFalse(escape(script(DroSlayerMaster.VANNAKA), EDGEVILLE_DUNGEON_NORTH));
    }

    @Test public void taskEndingInAnotherDungeonStillEscapes() throws Exception {
        assertTrue(escape(script(DroSlayerMaster.VANNAKA), TAVERLEY_DUNGEON));
        assertTrue(escape(script(DroSlayerMaster.NIEVE), EDGEVILLE_DUNGEON_ENTRY));
    }

    @Test public void routeThroughADungeonAfterReachingTheSurfaceIsNotAborted() throws Exception {
        DroSlayerScript script = script(DroSlayerMaster.NIEVE);
        assertFalse(escape(script, FEROX));
        assertFalse(escape(script, TAVERLEY_DUNGEON));
    }

    @Test public void nextCompletedTaskAllowsTheEscapeAgain() throws Exception {
        DroSlayerScript script = script(DroSlayerMaster.NIEVE);
        assertFalse(escape(script, FEROX));
        Method reset = DroSlayerScript.class.getDeclaredMethod("resetTravelData");
        reset.setAccessible(true);
        reset.invoke(script);
        assertTrue(escape(script, TAVERLEY_DUNGEON));
    }

    private static DroSlayerScript script(DroSlayerMaster master) throws Exception {
        DroSlayerConfig config = mock(DroSlayerConfig.class);
        when(config.slayerMaster()).thenReturn(master);
        when(config.selectedProtectionPrayer()).thenReturn(DroSlayerPrayer.NONE);
        DroSlayerScript script = new DroSlayerScript();
        Field field = DroSlayerScript.class.getDeclaredField("config");
        field.setAccessible(true);
        field.set(script, config);
        return script;
    }

    private static boolean escape(DroSlayerScript script, WorldPoint location) throws Exception {
        Method method = DroSlayerScript.class.getDeclaredMethod("handlePostTaskEscapeToSurface", WorldPoint.class);
        method.setAccessible(true);
        return (boolean) method.invoke(script, location);
    }
}
