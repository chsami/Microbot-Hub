package net.runelite.client.plugins.microbot.woodcutting.Forestry;

import net.runelite.api.Client;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.BlockingEvent;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.AbstractEntityQueryable;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingPlugin;
import net.runelite.client.plugins.microbot.woodcutting.enums.ForestryEvents;
import net.runelite.client.plugins.microbot.woodcutting.enums.WoodcuttingTree;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ForestryEventDistanceTest {

    private static final WorldPoint PLAYER = new WorldPoint(2729, 3493, 0);
    private static final WorldPoint OTHER_TREE_SPOT = new WorldPoint(2707, 3462, 0);

    private final AutoWoodcuttingPlugin plugin = mock(AutoWoodcuttingPlugin.class);
    private final List<Rs2NpcModel> npcs = new ArrayList<>();
    private final List<Rs2TileObjectModel> objects = new ArrayList<>();

    private long nanos;

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Rs2Walker> walker;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Equipment> equipment;
    private MockedStatic<Global> global;

    @BeforeEach
    void setUp() {
        Rs2NpcCache npcCache = mock(Rs2NpcCache.class);
        when(npcCache.query()).thenAnswer(i -> query(Rs2NpcQueryable.class, npcs));
        Rs2TileObjectCache objectCache = mock(Rs2TileObjectCache.class);
        when(objectCache.query()).thenAnswer(i -> query(Rs2TileObjectQueryable.class, objects));
        plugin.rs2TileObjectCache = objectCache;
        when(plugin.getSelectedTree()).thenReturn(WoodcuttingTree.MAPLE);

        microbot = mockStatic(Microbot.class);
        player = mockStatic(Rs2Player.class);
        walker = mockStatic(Rs2Walker.class);
        inventory = mockStatic(Rs2Inventory.class);
        equipment = mockStatic(Rs2Equipment.class);
        global = mockStatic(Global.class);
        microbot.when(() -> Microbot.isPluginEnabled(plugin)).thenReturn(true);
        microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        microbot.when(Microbot::getRs2NpcCache).thenReturn(npcCache);
        inventory.when(() -> Rs2Inventory.count(anyInt())).thenReturn(10);
        player.when(Rs2Player::getWorldLocation).thenReturn(PLAYER);
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                .thenAnswer(i -> timeOut(i.getArgument(1)));
    }

    @AfterEach
    void tearDown() {
        global.close();
        equipment.close();
        inventory.close();
        walker.close();
        player.close();
        microbot.close();
    }

    static Stream<Arguments> npcEvents() {
        return Stream.of(
                npcEvent(EggEvent::new, NpcID.GATHERING_EVENT_PHEASANT_FORESTER),
                npcEvent(EntlingsEvent::new, NpcID.GATHERING_EVENT_ENTLINGS_NPC_01),
                npcEvent(FlowersEvent::new, NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL01),
                npcEvent(FoxEvent::new, NpcID.GATHERING_EVENT_POACHERS_FOX_OUTDOORS),
                npcEvent(FoxEvent::new, NpcID.GATHERING_EVENT_POACHERS_FOX_INDOORS),
                npcEvent(HivesEvent::new, NpcID.GATHERING_EVENT_BEES_BEEBOX_1),
                npcEvent(LeprechaunEvent::new, NpcID.GATHERING_EVENT_WOODCUTTING_LEPRECHAUN),
                npcEvent(RitualEvent::new, NpcID.GATHERING_EVENT_ENCHANTED_RITUAL_DRYAD));
    }

    private static Arguments npcEvent(Function<AutoWoodcuttingPlugin, BlockingEvent> factory, int npcId) {
        return Arguments.of(factory, npcId);
    }

    @ParameterizedTest
    @MethodSource("npcEvents")
    void npcEventOnlyStartsNearThePlayer(Function<AutoWoodcuttingPlugin, BlockingEvent> factory, int npcId) {
        BlockingEvent event = factory.apply(plugin);

        npcs.add(npc(npcId, OTHER_TREE_SPOT));
        assertFalse(event.validate());
        assertTrue(event.execute());
        verify(plugin, never()).incrementForestryEventCompleted();
        walker.verifyNoInteractions();

        npcs.add(npc(npcId, PLAYER.dx(15)));
        assertTrue(event.validate());

        player.when(Rs2Player::getWorldLocation).thenReturn(null);
        assertFalse(event.validate());
    }

    @Test
    void rootsAtAnotherTreeSpotAreIgnored() {
        Rs2TileObjectModel farRoot = root(ObjectID.GATHERING_EVENT_RISING_ROOTS_SPECIAL, OTHER_TREE_SPOT);
        objects.add(farRoot);
        RootEvent event = new RootEvent(plugin);

        assertFalse(event.validate());
        assertTrue(event.execute());

        verify(farRoot, never()).click("Chop down");
        walker.verifyNoInteractions();
    }

    @Test
    void startedRootEventFollowsMovedRootsAndEndsWithoutTheFarOnes() {
        Rs2TileObjectModel first = root(ObjectID.GATHERING_EVENT_RISING_ROOTS, PLAYER.dx(14));
        Rs2TileObjectModel moved = root(ObjectID.GATHERING_EVENT_RISING_ROOTS, PLAYER.dx(18));
        Rs2TileObjectModel far = root(ObjectID.GATHERING_EVENT_RISING_ROOTS_SPECIAL, OTHER_TREE_SPOT);
        objects.add(first);
        objects.add(far);
        when(first.click("Chop down")).thenAnswer(i -> {
            objects.remove(first);
            objects.add(moved);
            return true;
        });
        when(moved.click("Chop down")).thenAnswer(i -> {
            objects.remove(moved);
            return true;
        });

        assertTrue(new RootEvent(plugin).execute());

        verify(first, times(1)).click("Chop down");
        verify(moved, times(1)).click("Chop down");
        verify(far, never()).click("Chop down");
        verify(plugin).incrementForestryEventCompleted();
    }

    @Test
    void rootEventStopsClickingWhenNothingHappensUntilTheRootsAreGone() {
        Rs2TileObjectModel root = root(ObjectID.GATHERING_EVENT_RISING_ROOTS, PLAYER.dx(5));
        objects.add(root);
        RootEvent event = rootEvent();

        assertTrue(event.validate());
        assertTrue(event.execute());

        verify(root, times(3)).click("Chop down");
        verify(plugin, never()).incrementForestryEventCompleted();
        assertFalse(event.validate());
        assertEquals(ForestryEvents.NONE, plugin.currentForestryEvent);

        objects.clear();
        assertFalse(event.validate());
        objects.add(root);
        assertTrue(event.validate());
    }

    @Test
    void rootEventKeepsGoingWhileClicksStillLeadToChopping() {
        Rs2TileObjectModel root = root(ObjectID.GATHERING_EVENT_RISING_ROOTS, PLAYER.dx(1));
        objects.add(root);
        int[] clicks = {0};
        when(root.click("Chop down")).thenAnswer(i -> {
            if (++clicks[0] == 6) objects.clear();
            return true;
        });
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                .thenAnswer(i -> clicks[0] % 3 == 0 || timeOut(i.getArgument(1)));

        assertTrue(rootEvent().execute());

        verify(root, times(6)).click("Chop down");
        verify(plugin).incrementForestryEventCompleted();
    }

    @Test
    void rootEventDoesNotGiveUpWhenHumanInputCutsTheWaitShort() {
        Rs2TileObjectModel root = root(ObjectID.GATHERING_EVENT_RISING_ROOTS, PLAYER.dx(1));
        objects.add(root);
        int[] clicks = {0};
        when(root.click("Chop down")).thenAnswer(i -> {
            if (++clicks[0] == 6) objects.clear();
            return true;
        });
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenReturn(false);

        assertTrue(rootEvent().execute());

        verify(root, times(6)).click("Chop down");
        verify(plugin).incrementForestryEventCompleted();
    }

    private RootEvent rootEvent() {
        RootEvent event = new RootEvent(plugin);
        event.nanoClock = () -> nanos;
        return event;
    }

    private boolean timeOut(int millis) {
        nanos += TimeUnit.MILLISECONDS.toNanos(millis);
        return false;
    }

    private static Rs2NpcModel npc(int id, WorldPoint location) {
        Rs2NpcModel npc = mock(Rs2NpcModel.class);
        when(npc.getId()).thenReturn(id);
        when(npc.getName()).thenReturn("Event npc");
        when(npc.getWorldLocation()).thenReturn(location);
        return npc;
    }

    private static Rs2TileObjectModel root(int id, WorldPoint location) {
        Rs2TileObjectModel root = mock(Rs2TileObjectModel.class);
        when(root.getId()).thenReturn(id);
        when(root.hasAction("Chop down")).thenReturn(true);
        when(root.getWorldLocation()).thenReturn(location);
        return root;
    }

    private static <Q extends AbstractEntityQueryable<?, ?>> Q query(Class<Q> type, List<?> entities) throws Exception {
        Q query = mock(type, CALLS_REAL_METHODS);
        Field source = AbstractEntityQueryable.class.getDeclaredField("source");
        source.setAccessible(true);
        source.set(query, new ArrayList<>(entities).stream());
        doAnswer(i -> query.first()).when(query).nearest();
        return query;
    }
}
