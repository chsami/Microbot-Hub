package net.runelite.client.plugins.microbot.flipperschaser;

import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.NpcSpawned;
import net.runelite.api.events.PlayerDespawned;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileitem.Rs2TileItemCache;
import net.runelite.client.plugins.microbot.api.tileitem.Rs2TileItemQueryable;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.inOrder;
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
    void stopsWithReasonWhenThePlayerDialogueRefusesTheThrow() throws Exception {
        FlippersChaserPlugin plugin = new FlippersChaserPlugin();
        FlippersChaserScript script = new FlippersChaserScript();
        injectScript(plugin, script);
        script.bind(plugin);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            plugin.onChatMessage(new ChatMessage(null, ChatMessageType.DIALOG, "",
                    "[player]|Sinister as that fishing spot is, why would I want to explode it?", "", 0));
            script.tick();

            microbot.verify(() -> Microbot.stopPlugin(plugin), times(1));
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.MINIQUEST_MISSING_REASON, 8000), times(1));
            inventory.verify(() -> Rs2Inventory.use(any(Rs2ItemModel.class)), never());
        }
    }

    @Test
    void publicChatQuotingTheRefusalIsIgnored() throws Exception {
        FlippersChaserPlugin plugin = new FlippersChaserPlugin();
        FlippersChaserScript script = new FlippersChaserScript();
        injectScript(plugin, script);
        script.bind(plugin);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            stubFood(inventory);
            player.when(Rs2Player::isInteracting).thenReturn(true);
            plugin.onNpcSpawned(new NpcSpawned(npc("Mogre")));
            plugin.onChatMessage(new ChatMessage(null, ChatMessageType.PUBLICCHAT, "someone",
                    "why would I want to explode it?", "", 0));
            script.tick();

            microbot.verify(() -> Microbot.stopPlugin(plugin), never());
        }
    }

    @Test
    void runningOutOfFoodKeepsLoggingOutUntilLoggedOut() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        when(plugin.getMogre()).thenReturn(mock(NPC.class));
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            List<Rs2ItemModel> food = List.of(mock(Rs2ItemModel.class));
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(food, Collections.emptyList());
            player.when(Rs2Player::isInteracting).thenReturn(true);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));

            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();
            script.tick();
            script.tick();

            verify(plugin, times(1)).handleFailure();
            verify(plugin, times(1)).logOut();
            player.verify(() -> Rs2Player.drinkPrayerPotionAt(5), times(2));
            verify(plugin, never()).stop();

            microbot.when(Microbot::isLoggedIn).thenReturn(true);
            assertFalse(script.finishedLoggingOut());
            microbot.when(Microbot::isLoggedIn).thenReturn(false);
            assertTrue(script.finishedLoggingOut());

            verify(plugin, times(1)).stop();
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.OUT_OF_FOOD_LOGGED_OUT_REASON, 8000), times(1));
        }
    }

    @Test
    void runningOutOfFoodStopsWithWarningWhenLogoutNeverSucceeds() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        long[] clock = {1000};
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            List<Rs2ItemModel> food = List.of(mock(Rs2ItemModel.class));
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(food, Collections.emptyList());
            inventory.when(() -> Rs2Inventory.get(6664, 6660)).thenReturn(mock(Rs2ItemModel.class));
            stubSpotQuery(microbot, null);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));

            FlippersChaserScript script = new FlippersChaserScript() {
                @Override
                long now() {
                    return clock[0];
                }
            };
            script.bind(plugin);
            script.tick();
            script.tick();
            clock[0] += FlippersChaserScript.LOGOUT_TIMEOUT_MS + 1;
            script.tick();

            verify(plugin, times(1)).stop();
            verify(plugin, times(1)).notifyFailure(FlippersChaserScript.OUT_OF_FOOD_LOGOUT_FAILED_DISCORD);
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.OUT_OF_FOOD_LOGOUT_FAILED_REASON), times(1));
            microbot.verify(() -> Microbot.showMessage(any(String.class), anyInt()), never());
        }
    }

    @Test
    void flippersOnTheGroundArePickedUpBeforeTeleporting() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        when(plugin.isFlippersObtained()).thenReturn(true);
        when(plugin.teleportHome()).thenReturn(true);
        Rs2TileItemModel flippers = mock(Rs2TileItemModel.class);
        when(flippers.pickup()).thenReturn(true);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            Rs2TileItemQueryable query = stubGroundItemQuery(microbot, flippers);
            inventory.when(() -> Rs2Inventory.hasItem(6666)).thenReturn(false, true);
            inventory.when(() -> Rs2Inventory.hasItem(ItemID.POH_TABLET_TELEPORTTOHOUSE)).thenReturn(true);

            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();

            verify(query).withId(6666);
            InOrder order = inOrder(flippers, plugin);
            order.verify(flippers).pickup();
            order.verify(plugin).handleSuccess();
            order.verify(plugin).teleportHome();
            verify(plugin, never()).logOut();
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.FLIPPERS_TELEPORTED_REASON, 8000), times(1));
        }
    }

    @Test
    void fullInventoryEatsToMakeRoomForTheFlippers() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        when(plugin.isFlippersObtained()).thenReturn(true);
        when(plugin.teleportHome()).thenReturn(true);
        Rs2TileItemModel flippers = mock(Rs2TileItemModel.class);
        when(flippers.pickup()).thenReturn(true);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            stubGroundItemQuery(microbot, flippers);
            inventory.when(() -> Rs2Inventory.hasItem(6666)).thenReturn(false, true);
            inventory.when(() -> Rs2Inventory.hasItem(ItemID.POH_TABLET_TELEPORTTOHOUSE)).thenReturn(true);
            inventory.when(Rs2Inventory::isFull).thenReturn(true, false);
            player.when(Rs2Player::useFood).thenReturn(true);

            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();

            player.verify(Rs2Player::useFood, times(1));
            verify(flippers).pickup();
            verify(plugin).handleSuccess();
            verify(plugin, never()).notifyFailure(any());
        }
    }

    @Test
    void flippersThatCannotBePickedUpStopWithoutLeaving() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        when(plugin.isFlippersObtained()).thenReturn(true);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            inventory.when(() -> Rs2Inventory.hasItem(6666)).thenReturn(false);
            inventory.when(Rs2Inventory::isFull).thenReturn(true);

            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();
            script.tick();

            verify(plugin, never()).handleSuccess();
            verify(plugin, never()).teleportHome();
            verify(plugin, never()).logOut();
            verify(plugin, times(1)).stop();
            verify(plugin, times(1)).notifyFailure(FlippersChaserScript.FLIPPERS_PICKUP_FAILED_DISCORD);
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.FLIPPERS_PICKUP_FAILED_REASON), times(1));
        }
    }

    @Test
    void flippersPickupGivesUpAfterTimeout() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        when(plugin.isFlippersObtained()).thenReturn(true);
        long[] clock = {1000};
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            stubGroundItemQuery(microbot, null);
            inventory.when(() -> Rs2Inventory.hasItem(6666)).thenReturn(false);

            FlippersChaserScript script = new FlippersChaserScript() {
                @Override
                long now() {
                    return clock[0];
                }
            };
            script.bind(plugin);
            script.tick();
            verify(plugin, never()).stop();

            clock[0] += FlippersChaserScript.FLIPPERS_PICKUP_TIMEOUT_MS + 1;
            script.tick();

            verify(plugin, never()).handleSuccess();
            verify(plugin, times(1)).stop();
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.FLIPPERS_PICKUP_FAILED_REASON), times(1));
        }
    }

    @Test
    void flippersWithoutHouseTabletSaysLoggedOutOnceLoggedOut() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        when(plugin.isFlippersObtained()).thenReturn(true);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            inventory.when(() -> Rs2Inventory.hasItem(6666)).thenReturn(true);
            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();

            verify(plugin, times(1)).handleSuccess();
            verify(plugin, never()).teleportHome();
            verify(plugin, times(1)).logOut();
            verify(plugin, never()).stop();

            assertTrue(script.finishedLoggingOut());
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.FLIPPERS_LOGGED_OUT_REASON, 8000), times(1));
        }
    }

    @Test
    void flippersWithTabletThatFailsToBreakSaysWhyItLoggedOut() {
        FlippersChaserPlugin plugin = mock(FlippersChaserPlugin.class);
        when(plugin.isFlippersObtained()).thenReturn(true);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            inventory.when(() -> Rs2Inventory.hasItem(6666)).thenReturn(true);
            inventory.when(() -> Rs2Inventory.hasItem(ItemID.POH_TABLET_TELEPORTTOHOUSE)).thenReturn(true);
            FlippersChaserScript script = new FlippersChaserScript();
            script.bind(plugin);
            script.tick();

            verify(plugin, times(1)).teleportHome();
            verify(plugin, times(1)).logOut();
            assertTrue(script.finishedLoggingOut());
            microbot.verify(() -> Microbot.showMessage(FlippersChaserScript.FLIPPERS_TABLET_FAILED_LOGGED_OUT_REASON, 8000), times(1));
        }
    }

    @Test
    void localPlayerDespawnWhileLoggingOutSendsNoSecondFailure() throws Exception {
        FlippersChaserPlugin plugin = new FlippersChaserPlugin();
        FlippersChaserScript script = mock(FlippersChaserScript.class);
        when(script.isLoggingOut()).thenReturn(true);
        injectScript(plugin, script);
        try (MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            plugin.onPlayerDespawned(new PlayerDespawned(mock(Player.class)));

            player.verify(Rs2Player::logout, never());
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

    private static Rs2TileItemQueryable stubGroundItemQuery(MockedStatic<Microbot> microbot, Rs2TileItemModel result) {
        Rs2TileItemQueryable query = mock(Rs2TileItemQueryable.class, RETURNS_SELF);
        when(query.nearest()).thenReturn(result);
        Rs2TileItemCache cache = mock(Rs2TileItemCache.class);
        when(cache.query()).thenReturn(query);
        microbot.when(Microbot::getRs2TileItemCache).thenReturn(cache);
        return query;
    }

    private static void injectScript(FlippersChaserPlugin plugin, FlippersChaserScript script) throws Exception {
        Field field = FlippersChaserPlugin.class.getDeclaredField("script");
        field.setAccessible(true);
        field.set(plugin, script);
    }

    private static NPC npc(String name) {
        NPC npc = mock(NPC.class);
        when(npc.getName()).thenReturn(name);
        return npc;
    }

    @Test
    void overlayNeverShowsTheWebhookUrl() {
        assertEquals("On", FlippersChaserOverlay.webhookStatus(true, "https://example.com/hook/token"));
        assertEquals("On, no URL set", FlippersChaserOverlay.webhookStatus(true, ""));
        assertEquals("Off", FlippersChaserOverlay.webhookStatus(false, "https://example.com/hook/token"));
    }
}
