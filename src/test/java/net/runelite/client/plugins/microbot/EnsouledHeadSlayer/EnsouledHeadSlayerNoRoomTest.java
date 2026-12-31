package net.runelite.client.plugins.microbot.EnsouledHeadSlayer;

import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.Varbits;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.item.Rs2EnsouledHead;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Spell;
import net.runelite.client.plugins.microbot.util.misc.Rs2Food;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.event.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

class EnsouledHeadSlayerNoRoomTest {

    private static final WorldPoint START = new WorldPoint(1713, 3884, 0);

    private final List<MockedStatic<?>> statics = new ArrayList<>();
    private final List<WorldPoint> castTiles = new ArrayList<>();
    private final List<WorldPoint> exactWalks = new ArrayList<>();
    private final HashMap<WorldPoint, Integer> reachable = new HashMap<>();
    private final Set<WorldPoint> blocked = new HashSet<>();
    private final Set<WorldPoint> interrupted = new HashSet<>();
    private final EnsouledHeadSlayerConfig config = mock(EnsouledHeadSlayerConfig.class);
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Walker> walker;
    private WorldPoint location = START;
    private EnsouledHeadSlayerScript script;

    @BeforeEach
    void setUp() {
        Client client = mock(Client.class);
        when(client.getBoostedSkillLevel(Skill.HITPOINTS)).thenReturn(99);
        when(client.getRealSkillLevel(Skill.HITPOINTS)).thenReturn(99);
        when(config.food()).thenReturn(Rs2Food.SHARK);

        open(Rs2Antiban.class);
        open(Rs2Combat.class);
        MockedStatic<Rs2Player> player = open(Rs2Player.class);
        player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);
        player.when(Rs2Player::getWorldLocation).thenAnswer(i -> location);

        Rs2NpcCache npcCache = mock(Rs2NpcCache.class);
        when(npcCache.getStream()).thenAnswer(i -> Stream.empty());
        when(npcCache.query()).thenAnswer(i -> new Rs2NpcQueryable());
        Rs2TileObjectCache objectCache = mock(Rs2TileObjectCache.class);
        Rs2TileObjectQueryable objects = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        when(objects.nearest()).thenReturn(null);
        when(objectCache.query()).thenReturn(objects);

        microbot = open(Microbot.class);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getRs2NpcCache).thenReturn(npcCache);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(objectCache);
        microbot.when(() -> Microbot.getVarbitValue(Varbits.SPELLBOOK)).thenReturn(3);

        MockedStatic<Rs2Magic> magic = open(Rs2Magic.class);
        magic.when(() -> Rs2Magic.canCast(any(Spell.class))).thenReturn(true);
        open(Rs2Tab.class).when(Rs2Tab::getCurrentTab).thenReturn(InterfaceTab.INVENTORY);

        Rs2ItemModel head = mock(Rs2ItemModel.class);
        when(head.getName()).thenReturn(Rs2EnsouledHead.DRAGON.getName());
        MockedStatic<Rs2Inventory> inventory = open(Rs2Inventory.class);
        inventory.when(() -> Rs2Inventory.count("ensouled")).thenReturn(5);
        inventory.when(() -> Rs2Inventory.get("ensouled")).thenReturn(head);
        inventory.when(() -> Rs2Inventory.interact(head)).thenAnswer(i -> {
            castTiles.add(location);
            script.noRoomToReanimate = true;
            return true;
        });

        open(Rs2Tile.class).when(() -> Rs2Tile.getReachableTilesFromTile(any(), anyInt())).thenAnswer(i -> reachable);
        walker = open(Rs2Walker.class);
        walker.when(() -> Rs2Walker.walkWithState(any(WorldPoint.class), eq(0))).thenAnswer(i -> {
            WorldPoint target = i.getArgument(0);
            exactWalks.add(target);
            if (interrupted.remove(target)) {
                return WalkerState.MOVING;
            }
            if (blocked.contains(target)) {
                return WalkerState.UNREACHABLE;
            }
            location = target;
            return WalkerState.ARRIVED;
        });

        script = new EnsouledHeadSlayerScript() {
            {
                scheduledExecutorService = mock(ScheduledExecutorService.class);
            }
        };
        script.BOT_STATE = EnsouledHeadSlayerStatus.REANIMATING;
        reachable.put(START, 0);
    }

    @AfterEach
    void tearDown() {
        statics.forEach(MockedStatic::close);
    }

    @Test
    void castsFromAnotherTileAfterEveryRefusal() {
        WorldPoint first = new WorldPoint(1711, 3883, 0);
        WorldPoint second = new WorldPoint(1709, 3883, 0);
        reachable.put(first, 2);
        reachable.put(second, 4);

        script.handleReanimatingAndKilling(config);
        assertEquals(0, script.lastReanimationAt);
        assertFalse(script.noRoomToReanimate);
        script.handleReanimatingAndKilling(config);

        assertEquals(List.of(START, first), castTiles);
        assertEquals(List.of(first, second), exactWalks);
    }

    @Test
    void skipsTilesFarFromTheAltarAndTilesItCannotReach() {
        WorldPoint unreachable = new WorldPoint(1711, 3882, 0);
        WorldPoint fallback = new WorldPoint(1709, 3881, 0);
        reachable.put(unreachable, 2);
        reachable.put(fallback, 4);
        reachable.put(new WorldPoint(1719, 3882, 0), 1);
        blocked.add(unreachable);

        script.handleReanimatingAndKilling(config);
        script.handleReanimatingAndKilling(config);

        assertEquals(List.of(START), castTiles);
        assertEquals(List.of(unreachable, fallback), exactWalks);
        microbot.verify(() -> Microbot.log("No room to reanimate here, trying another tile near the altar."), times(1));
        microbot.verify(() -> Microbot.log("Could not reach that tile, trying the next one."), times(1));
    }

    @Test
    void retriesTheSameTileWhenTheWalkWasInterrupted() {
        WorldPoint first = new WorldPoint(1711, 3883, 0);
        reachable.put(first, 2);
        reachable.put(new WorldPoint(1709, 3883, 0), 4);
        interrupted.add(first);

        script.handleReanimatingAndKilling(config);
        script.handleReanimatingAndKilling(config);

        assertEquals(List.of(first, first), exactWalks);
    }

    @Test
    void walksBackToTheAltarWhenNoTileIsLeft() {
        script.handleReanimatingAndKilling(config);

        walker.verify(() -> Rs2Walker.walkTo(script.ALTAR_LOCATION, 0));
        microbot.verify(() -> Microbot.log(startsWith("No room to reanimate Ensouled dragon head on any tile near the Dark Altar."), eq(Level.WARN)), times(1));
        assertEquals(List.of(), exactWalks);
    }

    @Test
    void forgetsRefusedTilesOnStart() {
        WorldPoint first = new WorldPoint(1711, 3883, 0);
        reachable.put(first, 2);
        when(config.startingState()).thenReturn(EnsouledHeadSlayerStatus.REANIMATING);

        script.handleReanimatingAndKilling(config);
        location = START;
        script.noRoomToReanimate = true;
        script.run(config);
        script.handleReanimatingAndKilling(config);

        assertEquals(List.of(START, START), castTiles);
    }

    private <T> MockedStatic<T> open(Class<T> type) {
        MockedStatic<T> mocked = mockStatic(type);
        statics.add(mocked);
        return mocked;
    }
}
