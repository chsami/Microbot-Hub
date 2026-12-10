package net.runelite.client.plugins.microbot.baggedplants;

import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.baggedplants.enums.BaggedPlantsState;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BaggedPlantsBuildMenuTest {

    private static final int UNNOTED_BAGGED_PLANT = 8431;
    private static final int FULL_WATERING_CAN = 5340;

    private final Client client = mock(Client.class);
    private final ClientThread clientThread = mock(ClientThread.class);
    private final Rs2TileObjectModel plantSpace = mock(Rs2TileObjectModel.class);

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Keyboard> keyboard;

    @BeforeEach
    void setUp() throws Exception {
        microbot = mockStatic(Microbot.class);
        inventory = mockStatic(Rs2Inventory.class);
        keyboard = mockStatic(Rs2Keyboard.class);

        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class);
        when(cache.query()).thenReturn(query);
        when(query.withId(anyInt())).thenReturn(query);
        when(query.nearest()).thenReturn(plantSpace);

        when(clientThread.runOnClientThreadOptional(any())).thenAnswer(call ->
                Optional.ofNullable(((Callable<?>) call.getArgument(0)).call()));

        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);

        inventory.when(() -> Rs2Inventory.hasItem(FULL_WATERING_CAN)).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        keyboard.close();
        inventory.close();
        microbot.close();
    }

    @Test
    void doesNotPressTheBuildKeyBeforeTheFurnitureMenuIsLoaded() throws Exception {
        when(plantSpace.click("Build")).thenReturn(true);
        inventory.when(() -> Rs2Inventory.count(UNNOTED_BAGGED_PLANT)).thenReturn(5);

        BaggedPlantsScript script = buildPlant(newScript());

        keyboard.verify(() -> Rs2Keyboard.keyPress(anyChar()), never());
        assertEquals(0, script.getTotalPlantsPlanted());
    }

    @Test
    void doesNotCountAPlantWhenTheKeyPressIsLost() throws Exception {
        buildMenuLoaded();
        inventory.when(() -> Rs2Inventory.count(UNNOTED_BAGGED_PLANT)).thenReturn(5);

        BaggedPlantsScript script = buildPlant(newScript());

        keyboard.verify(() -> Rs2Keyboard.keyPress('1'));
        assertEquals(0, script.getTotalPlantsPlanted());
        assertEquals(BaggedPlantsState.IDLE, script.getState());
    }

    @Test
    void retriesTheKeyInsteadOfReclickingTheHotspotWhileTheMenuIsOpen() throws Exception {
        buildMenuLoaded();
        inventory.when(() -> Rs2Inventory.count(UNNOTED_BAGGED_PLANT)).thenReturn(5, 4);

        BaggedPlantsScript script = buildPlant(newScript());

        verify(plantSpace, never()).click(anyString());
        keyboard.verify(() -> Rs2Keyboard.keyPress('1'));
        assertEquals(1, script.getTotalPlantsPlanted());
        assertEquals(BaggedPlantsState.REMOVE_PLANT, script.getState());
    }

    @Test
    void pressesTheKeyOnceTheMenuOpensAfterClickingTheHotspot() throws Exception {
        Widget option = loadedOption();
        when(client.getWidget(InterfaceID.PohFurnitureCreation._01)).thenReturn(null, option);
        when(plantSpace.click("Build")).thenReturn(true);
        inventory.when(() -> Rs2Inventory.count(UNNOTED_BAGGED_PLANT)).thenReturn(5, 4);

        BaggedPlantsScript script = buildPlant(newScript());

        verify(plantSpace).click("Build");
        keyboard.verify(() -> Rs2Keyboard.keyPress('1'));
        assertEquals(1, script.getTotalPlantsPlanted());
    }

    private void buildMenuLoaded() {
        Widget option = loadedOption();
        when(client.getWidget(InterfaceID.PohFurnitureCreation._01)).thenReturn(option);
    }

    private Widget loadedOption() {
        Widget option = mock(Widget.class);
        when(option.isHidden()).thenReturn(false);
        when(option.getDynamicChildren()).thenReturn(new Widget[]{mock(Widget.class)});
        return option;
    }

    private BaggedPlantsScript newScript() throws Exception {
        BaggedPlantsScript script = new BaggedPlantsScript();
        Field executor = Script.class.getDeclaredField("scheduledExecutorService");
        executor.setAccessible(true);
        ((ScheduledExecutorService) executor.get(script)).shutdownNow();
        return script;
    }

    private BaggedPlantsScript buildPlant(BaggedPlantsScript script) throws Exception {
        Method build = BaggedPlantsScript.class.getDeclaredMethod("buildPlant");
        build.setAccessible(true);
        build.invoke(script);
        return script;
    }
}
