package net.runelite.client.plugins.microbot.frostyrc;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.frostyrc.enums.RuneType;
import net.runelite.client.plugins.microbot.frostyrc.enums.State;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RcScriptPohFairyRingTest {

    private static final WorldPoint HOUSE = new WorldPoint(11291, 13141, 0);
    private static final WorldPoint CAVE = new WorldPoint(3447, 9824, 0);
    private static final WorldPoint MONASTERY_RING = new WorldPoint(2656, 3230, 0);

    private final RcPlugin plugin = mock(RcPlugin.class);
    private final RcConfig config = mock(RcConfig.class);
    private final Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
    private final Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class);
    private final Rs2TileObjectModel ring = mock(Rs2TileObjectModel.class);
    private final Map<Integer, Integer> dials = new HashMap<>();
    private boolean interfaceOpen;
    private boolean tripWorks = true;
    private WorldPoint location = HOUSE;
    private State previousState;
    private int lumbridgeElite = 1;
    private RcScript script;

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Global> global;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Rs2Widget> widgets;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Equipment> equipment;

    @BeforeEach
    void setUp() {
        previousState = RcScript.state;
        microbot = mockStatic(Microbot.class);
        global = mockStatic(Global.class);
        player = mockStatic(Rs2Player.class);
        widgets = mockStatic(Rs2Widget.class);
        inventory = mockStatic(Rs2Inventory.class);
        equipment = mockStatic(Rs2Equipment.class);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
        when(cache.query()).thenReturn(query);
        when(query.withIds(any(int[].class))).thenReturn(query);
        when(query.where(any())).thenReturn(query);
        when(query.within(anyInt())).thenReturn(query);
        when(query.nearest()).thenReturn(null);
        when(plugin.getMyWorldPoint()).thenAnswer(invocation -> location);
        when(config.runeType()).thenReturn(RuneType.BLOOD);
        player.when(Rs2Player::getWorldLocation).thenAnswer(invocation -> location);
        player.when(Rs2Player::getRunEnergy).thenReturn(100);
        player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(0)).getAsBoolean());
        setUpFairyRingInterface();
        RcScript.state = State.GOING_HOME;
        script = new RcScript(plugin);
    }

    @AfterEach
    void tearDown() {
        script.shutdown();
        equipment.close();
        inventory.close();
        widgets.close();
        player.close();
        global.close();
        microbot.close();
        RcScript.state = previousState;
    }

    @Test
    void nullPlayerLocationWhileRegionLoadsSkipsTick() {
        location = null;

        assertDoesNotThrow(() -> call("handlePohFairyRing"));

        assertEquals(State.BANKING, RcScript.state);
    }

    @Test
    void arrivingAtCaveFairyRingStartsWalking() throws Exception {
        location = CAVE;

        call("handlePohFairyRing");

        assertEquals(State.WALKING_TO, RcScript.state);
    }

    @Test
    void ringWithoutDlsActionIsDialled() throws Exception {
        ringWithActions("Zanaris", "Configure", "Last-destination", "Favourites");

        call("handlePohFairyRing");

        assertEquals(State.WALKING_TO, RcScript.state);
        verify(ring).click("Configure");
        verify(ring, never()).click("Last-destination");
        widgets.verify(() -> Rs2Widget.clickWidget(InterfaceID.Fairyrings._1_CLOCKWISE), times(1));
        widgets.verify(() -> Rs2Widget.clickWidget(InterfaceID.Fairyrings._2_CLOCKWISE), times(2));
        widgets.verify(() -> Rs2Widget.clickWidget(InterfaceID.Fairyrings._3_ANTICLOCKWISE), times(1));
    }

    @Test
    void spiritTreeRingIsDialledThroughRingConfigure() throws Exception {
        ringWithActions("Travel", "Ring-zanaris", "Ring-configure", "Ring-last-destination");

        call("handlePohFairyRing");

        assertEquals(State.WALKING_TO, RcScript.state);
        verify(ring).click("Ring-configure");
    }

    @Test
    void exactDlsActionIsUsedWithoutDialling() throws Exception {
        ringWithActions("Configure", "Last-destination (DLS)");

        call("handlePohFairyRing");

        assertEquals(State.WALKING_TO, RcScript.state);
        verify(ring, never()).click("Configure");
    }

    @Test
    void failedTripKeepsRetryingWithoutAnotherHouseTeleport() throws Exception {
        ringWithActions("Configure", "Last-destination");
        inventory.when(() -> Rs2Inventory.contains(anyInt())).thenReturn(true);
        tripWorks = false;

        call("handleGoingHome");
        assertEquals(State.GOING_HOME, RcScript.state);

        tripWorks = true;
        call("handleGoingHome");
        assertEquals(State.WALKING_TO, RcScript.state);
        inventory.verify(() -> Rs2Inventory.interact(anyInt(), anyString()), never());
    }

    @Test
    void failedMonasteryTripRetriesWithoutAnotherCloakTeleport() throws Exception {
        ringWithActions("Configure", "Last-destination");
        equipment.when(() -> Rs2Equipment.isWearing(anyInt())).thenReturn(true);
        location = MONASTERY_RING;
        tripWorks = false;

        call("handleArdyCloak");
        assertEquals(State.GOING_HOME, RcScript.state);

        tripWorks = true;
        call("handleArdyCloak");
        assertEquals(State.WALKING_TO, RcScript.state);
        equipment.verify(() -> Rs2Equipment.interact(anyInt(), anyString()), never());
    }

    @Test
    void monasteryRingLookupChecksDistanceBeforeNamesOnClientThread() throws Exception {
        ringWithActions("Configure");
        location = MONASTERY_RING;

        call("handleArdyCloak");

        InOrder order = inOrder(query);
        order.verify(query).within(10);
        order.verify(query).where(any());
        order.verify(query).nearestOnClientThread();
    }

    @Test
    void missingStaffStopsBeforeTeleportingHome() throws Exception {
        lumbridgeElite = 0;
        inventory.when(() -> Rs2Inventory.contains(anyInt())).thenReturn(true);

        call("handleGoingHome");

        verifyStoppedForMissingStaff();
        inventory.verify(() -> Rs2Inventory.interact(anyInt(), anyString()), never());
    }

    @Test
    void missingStaffStopsBeforeUsingMonasteryRing() throws Exception {
        lumbridgeElite = 0;
        ringWithActions("Configure");
        location = MONASTERY_RING;

        call("handleArdyCloak");

        verifyStoppedForMissingStaff();
        verify(ring, never()).click(anyString());
    }

    @Test
    void dramenStaffIsEnoughWithoutTheDiary() throws Exception {
        lumbridgeElite = 0;
        equipment.when(() -> Rs2Equipment.isWearing(RcScript.dramenStaff)).thenReturn(true);
        ringWithActions("Configure");

        call("handleGoingHome");

        assertEquals(State.WALKING_TO, RcScript.state);
        microbot.verify(() -> Microbot.stopPlugin(plugin), never());
    }

    @Test
    void failureIsLoggedOncePerSeries() throws Exception {
        ringWithActions("Configure");
        tripWorks = false;
        call("handlePohFairyRing");
        call("handlePohFairyRing");
        microbot.verify(() -> Microbot.log(contains("Could not travel to fairy ring code DLS")), times(1));

        tripWorks = true;
        call("handlePohFairyRing");
        location = HOUSE;
        tripWorks = false;
        call("handlePohFairyRing");
        microbot.verify(() -> Microbot.log(contains("Could not travel to fairy ring code DLS")), times(2));
    }

    @Test
    void lowHealthTripDoesNotUseAnotherHouseTeleport() throws Exception {
        ringWithActions("Configure");
        when(query.nearest()).thenAnswer(invocation -> location == HOUSE ? ring : null);
        player.when(Rs2Player::getHealthPercentage).thenReturn(40.0);
        inventory.when(() -> Rs2Inventory.contains(anyInt())).thenReturn(true);

        call("handleGoingHome");

        assertEquals(State.WALKING_TO, RcScript.state);
        inventory.verify(() -> Rs2Inventory.interact(anyInt(), anyString()), never());
    }

    private void verifyStoppedForMissingStaff() {
        assertEquals(State.GOING_HOME, RcScript.state);
        microbot.verify(() -> Microbot.stopPlugin(plugin), times(1));
        microbot.verify(() -> Microbot.showMessage(contains("Dramen or Lunar staff")), times(1));
    }

    private void ringWithActions(String... actions) {
        when(query.nearest()).thenReturn(ring);
        when(query.nearestOnClientThread()).thenReturn(ring);
        for (String action : actions) {
            when(ring.hasAction(action)).thenReturn(true);
            when(ring.click(action)).thenAnswer(invocation -> {
                if (action.toLowerCase().contains("configure")) {
                    interfaceOpen = true;
                } else if (action.contains("(DLS)")) {
                    travel(true);
                }
                return true;
            });
        }
    }

    private void setUpFairyRingInterface() {
        dials.put(InterfaceID.Fairyrings.ROOT_MODEL3, 0);
        dials.put(InterfaceID.Fairyrings.ROOT_MODEL4, 512);
        dials.put(InterfaceID.Fairyrings.ROOT_MODEL5, 1024);
        widgets.when(() -> Rs2Widget.isWidgetVisible(InterfaceID.Fairyrings.CONFIRM)).thenAnswer(invocation -> interfaceOpen);
        widgets.when(() -> Rs2Widget.getWidget(anyInt())).thenAnswer(invocation -> {
            Integer rotation = dials.get(invocation.<Integer>getArgument(0));
            if (!interfaceOpen || rotation == null) {
                return null;
            }
            Widget widget = mock(Widget.class);
            when(widget.getRotationY()).thenReturn(rotation);
            return widget;
        });
        button(InterfaceID.Fairyrings._1_CLOCKWISE, InterfaceID.Fairyrings.ROOT_MODEL3, -512);
        button(InterfaceID.Fairyrings._1_ANTICLOCKWISE, InterfaceID.Fairyrings.ROOT_MODEL3, 512);
        button(InterfaceID.Fairyrings._2_CLOCKWISE, InterfaceID.Fairyrings.ROOT_MODEL4, -512);
        button(InterfaceID.Fairyrings._2_ANTICLOCKWISE, InterfaceID.Fairyrings.ROOT_MODEL4, 512);
        button(InterfaceID.Fairyrings._3_CLOCKWISE, InterfaceID.Fairyrings.ROOT_MODEL5, -512);
        button(InterfaceID.Fairyrings._3_ANTICLOCKWISE, InterfaceID.Fairyrings.ROOT_MODEL5, 512);
        widgets.when(() -> Rs2Widget.clickWidget(InterfaceID.Fairyrings.CONFIRM)).thenAnswer(invocation -> {
            interfaceOpen = false;
            travel(dials.values().stream().allMatch(rotation -> rotation == 1536));
            return true;
        });
    }

    private void button(int button, int dial, int step) {
        widgets.when(() -> Rs2Widget.clickWidget(button)).thenAnswer(invocation -> {
            dials.merge(dial, step, (rotation, change) -> Math.floorMod(rotation + change, 2048));
            return true;
        });
    }

    private void travel(boolean codeIsDls) {
        if (tripWorks && codeIsDls) {
            location = CAVE;
        }
    }

    private void call(String name) throws Exception {
        write("config", config);
        write("lumbyElite", lumbridgeElite);
        Method method = RcScript.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(script);
    }

    private void write(String name, Object value) throws Exception {
        Field field = RcScript.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(script, value);
    }
}
