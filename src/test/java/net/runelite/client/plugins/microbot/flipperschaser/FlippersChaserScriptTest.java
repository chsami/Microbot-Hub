package net.runelite.client.plugins.microbot.flipperschaser;

import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlippersChaserScriptTest {

    @Test
    void explosiveIdsPinTheSlayerMasterFishingExplosive() {
        assertArrayEquals(new int[]{6664, 6660}, FlippersChaserScript.FISHING_EXPLOSIVE_IDS);
    }

    @Test
    void ominousFishingSpotIdsAreTheGameObjectIds() {
        assertArrayEquals(new int[]{10087, 10088, 10089}, FlippersChaserScript.OMINOUS_FISHING_SPOT_IDS);
    }

    @Test
    void throwsHeldExplosiveOnTheOminousFishingSpotObject() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        when(plugin.getMogre()).thenReturn(null, mock(NPC.class));
        Rs2ItemModel explosive = mock(Rs2ItemModel.class);
        Rs2TileObjectModel spot = mock(Rs2TileObjectModel.class);
        when(spot.click()).thenReturn(true);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            Rs2TileObjectQueryable query = stubSpotQuery(microbot, spot);
            stubFood(inventory);
            inventory.when(() -> Rs2Inventory.get(6664, 6660)).thenReturn(explosive);
            inventory.when(() -> Rs2Inventory.use(explosive)).thenReturn(true);
            inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);

            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();

            verify(query).withIds(10087, 10088, 10089);
            verify(spot).click();
            inventory.verify(() -> Rs2Inventory.use(explosive));
            microbot.verify(Microbot::getRs2NpcCache, never());
            verify(plugin, never()).stop();
        }
    }

    @Test
    void stopsWithReasonWhenNoExplosivesAreHeld() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            stubFood(inventory);
            inventory.when(() -> Rs2Inventory.get(6664, 6660)).thenReturn(null);

            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();
            script.tick();

            verify(plugin, times(1)).stop();
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.NO_EXPLOSIVES_REASON, 8000), times(1));
            microbot.verify(Microbot::getRs2TileObjectCache, never());
        }
    }

    @Test
    void stopsWithReasonWhenTheMiniquestIsNotDone() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.onGameMessage("Sinister as that fishing spot is, why would I want to explode it?");
            script.tick();

            verify(plugin, times(1)).stop();
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.MINIQUEST_MISSING_REASON, 8000), times(1));
            inventory.verify(() -> Rs2Inventory.use(any(Rs2ItemModel.class)), never());
        }
    }

    @Test
    void startingWithoutFoodStopsWithoutLoggingOut() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(Collections.emptyList());

            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();

            verify(plugin, times(1)).stop();
            verify(plugin, never()).handleFailure();
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.NO_FOOD_REASON, 8000), times(1));
        }
    }

    @Test
    void combatFlagClearsWhenTheTrackedMogreDespawns() {
        FlippersChaserPlugin plugin = new FlippersChaserPlugin();
        NPC mogre = npc("Mogre");

        plugin.onNpcSpawned(new NpcSpawned(mogre));
        assertSame(mogre, plugin.getMogre());

        plugin.onNpcDespawned(new NpcDespawned(npc("Fishing spot")));
        assertSame(mogre, plugin.getMogre());

        plugin.onNpcDespawned(new NpcDespawned(mogre));
        assertNull(plugin.getMogre());
    }

    @Test
    void npcWithoutNameIsIgnored() {
        FlippersChaserPlugin plugin = new FlippersChaserPlugin();
        plugin.onNpcSpawned(new NpcSpawned(npc(null)));
        assertNull(plugin.getMogre());
    }

    private static void stubFood(MockedStatic<Rs2Inventory> inventory) {
        List<Rs2ItemModel> food = List.of(mock(Rs2ItemModel.class));
        inventory.when(Rs2Inventory::getInventoryFood).thenReturn(food);
    }

    private static Rs2TileObjectQueryable stubSpotQuery(MockedStatic<Microbot> microbot, Rs2TileObjectModel result) {
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        when(query.nearest()).thenReturn(result);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(query);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
        return query;
    }

    private static NPC npc(String name) {
        NPC npc = mock(NPC.class);
        when(npc.getName()).thenReturn(name);
        return npc;
    }
}
