package net.runelite.client.plugins.microbot.birdhouseruns;

import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathPlugin;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.PathfinderConfig;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FornBirdhouseRunsNearestBankTest {

    private final AtomicReference<Runnable> loop = new AtomicReference<>();
    private boolean enableAutoRunOn;
    private FornBirdhouseRunsInfo.states botStatus;

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Bank> bank;
    private MockedStatic<Rs2Walker> walker;
    private MockedStatic<Rs2InventorySetup> inventorySetups;
    private MockedStatic<ShortestPathPlugin> shortestPath;
    private PathfinderConfig pathfinderConfig;

    @BeforeEach
    void setUp() {
        enableAutoRunOn = Microbot.enableAutoRunOn;
        botStatus = FornBirdhouseRunsInfo.botStatus;
        microbot = mockStatic(Microbot.class);
        player = mockStatic(Rs2Player.class);
        inventory = mockStatic(Rs2Inventory.class);
        bank = mockStatic(Rs2Bank.class);
        walker = mockStatic(Rs2Walker.class);
        inventorySetups = mockStatic(Rs2InventorySetup.class);
        shortestPath = mockStatic(ShortestPathPlugin.class);
        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        player.when(() -> Rs2Player.getQuestState(Quest.BONE_VOYAGE)).thenReturn(QuestState.FINISHED);
        player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3253, 3420, 0));
        inventory.when(Rs2Inventory::items).thenAnswer(invocation -> Stream.empty());
        inventory.when(() -> Rs2Inventory.count(anyInt())).thenReturn(0);
        bank.when(Rs2Bank::getNearestBank).thenReturn(null);
        pathfinderConfig = mock(PathfinderConfig.class);
        shortestPath.when(ShortestPathPlugin::getPathfinderConfig).thenReturn(pathfinderConfig);
    }

    @AfterEach
    void tearDown() {
        shortestPath.close();
        inventorySetups.close();
        walker.close();
        bank.close();
        inventory.close();
        player.close();
        microbot.close();
        Microbot.enableAutoRunOn = enableAutoRunOn;
        FornBirdhouseRunsInfo.botStatus = botStatus;
    }

    @Test
    void inventorySetupGearingRetriesBrieflyThenStopsWithoutANearestBank() throws Exception {
        FornBirdhouseRunsConfig config = mock(FornBirdhouseRunsConfig.class);
        InventorySetup setup = mock(InventorySetup.class);
        when(setup.getName()).thenReturn("birdhouse");
        when(config.useInventorySetup()).thenReturn(true);
        when(config.inventorySetup()).thenReturn(setup);
        inventorySetups.when(() -> Rs2InventorySetup.isInventorySetup("birdhouse")).thenReturn(true);

        try (MockedConstruction<Rs2InventorySetup> loaders = mockConstruction(Rs2InventorySetup.class,
                (loader, context) -> when(loader.doesInventoryMatch()).thenReturn(false))) {
            FornBirdhouseRunsScript script = new FornBirdhouseRunsScript(mock(FornBirdhouseRunsPlugin.class), config);
            Runnable tick = startLoop(script);

            assertRetriesThenStops(script, tick);
            for (Rs2InventorySetup loader : loaders.constructed()) {
                verify(loader, never()).loadEquipment();
                verify(loader, never()).loadInventory();
            }
        }
    }

    @Test
    void manualInventorySetupRetriesBrieflyThenStopsWithoutANearestBank() throws Exception {
        FornBirdhouseRunsConfig config = mock(FornBirdhouseRunsConfig.class);
        when(config.useInventorySetup()).thenReturn(false);
        FornBirdhouseRunsScript script = new FornBirdhouseRunsScript(mock(FornBirdhouseRunsPlugin.class), config);
        Runnable tick = startLoop(script);

        assertRetriesThenStops(script, tick);
        bank.verify(Rs2Bank::openBank, never());
    }

    private void assertRetriesThenStops(FornBirdhouseRunsScript script, Runnable tick) throws Exception {
        for (int i = 1; i < FornBirdhouseRunsScript.MAX_NEAREST_BANK_ATTEMPTS; i++) {
            tick.run();
        }

        bank.verify(Rs2Bank::getNearestBank, times(FornBirdhouseRunsScript.MAX_NEAREST_BANK_ATTEMPTS - 1));
        verify(pathfinderConfig, never()).setRestrictedTiles();
        assertFalse(readField(script, "initialized", Boolean.class));
        assertEquals("", readField(script, "setupErrorMessage", String.class));
        assertEquals(FornBirdhouseRunsInfo.states.GEARING, FornBirdhouseRunsInfo.botStatus);

        tick.run();

        bank.verify(Rs2Bank::getNearestBank, times(FornBirdhouseRunsScript.MAX_NEAREST_BANK_ATTEMPTS));
        verify(pathfinderConfig).setRestrictedTiles();
        walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt()), never());
        assertEquals(FornBirdhouseRunsScript.NO_BANK_PATH_MESSAGE, readField(script, "setupErrorMessage", String.class));
        assertEquals(FornBirdhouseRunsInfo.states.TELEPORTING, FornBirdhouseRunsInfo.botStatus);
        assertEquals(0, readField(script, "nearestBankMisses", Integer.class));
    }

    private Runnable startLoop(FornBirdhouseRunsScript script) throws Exception {
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        ScheduledFuture<?> future = mock(ScheduledFuture.class);
        when(future.isDone()).thenReturn(true);
        doAnswer(invocation -> {
            loop.set(invocation.getArgument(0));
            return future;
        }).when(executor).scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
        Field field = Script.class.getDeclaredField("scheduledExecutorService");
        field.setAccessible(true);
        ((ScheduledExecutorService) field.get(script)).shutdownNow();
        field.set(script, executor);
        script.run();
        return loop.get();
    }

    private static <T> T readField(FornBirdhouseRunsScript script, String name, Class<T> type) throws Exception {
        Field field = FornBirdhouseRunsScript.class.getDeclaredField(name);
        field.setAccessible(true);
        return type.cast(field.get(script));
    }
}
