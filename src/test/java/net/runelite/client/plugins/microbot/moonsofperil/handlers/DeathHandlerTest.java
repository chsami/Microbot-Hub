package net.runelite.client.plugins.microbot.moonsofperil.handlers;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilConfig;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilPlugin;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeathHandlerTest {
    private static MoonsOfPerilConfig config() {
        MoonsOfPerilConfig config = mock(MoonsOfPerilConfig.class);
        when(config.shutdownOnDeath()).thenReturn(false);
        when(config.debugLogging()).thenReturn(false);
        return config;
    }

    @Test
    void graveWalkWaitTreatsMissingPlayerLocationAsNotArrived() {
        Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        when(queryable.withId(anyInt())).thenReturn(queryable);
        when(queryable.interact("Loot")).thenReturn(true);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(queryable);
        AtomicReference<WorldPoint> location = new AtomicReference<>();
        List<Boolean> results = new ArrayList<>();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<BreakHandlerScript> breakHandler = mockStatic(BreakHandlerScript.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            bank.when(Rs2Bank::getNearestBank).thenReturn(BankLocation.LUMBRIDGE_TOP);
            bank.when(Rs2Bank::openBank).thenReturn(true);
            inventory.when(Rs2Inventory::all).thenReturn(Collections.emptyList());
            player.when(Rs2Player::getWorldLocation).thenAnswer(invocation -> location.get());
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenAnswer(invocation -> {
                BooleanSupplier condition = invocation.getArgument(0);
                location.set(null);
                results.add(condition.getAsBoolean());
                location.set(new WorldPoint(1450, 9626, 1));
                results.add(condition.getAsBoolean());
                location.set(new WorldPoint(1442, 9626, 1));
                results.add(condition.getAsBoolean());
                return true;
            });

            new DeathHandler(config()).execute();

            assertEquals(List.of(false, false, true), results);
            verify(queryable).withId(NpcID.GRAVESTONE_DEFAULT);
            verify(queryable).interact("Loot");
        }
    }

    @Test
    void stopsThePluginOnceInsteadOfRecoveringItemsWhenShutdownOnDeathIsOn() {
        MoonsOfPerilConfig config = config();
        when(config.shutdownOnDeath()).thenReturn(true);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class)) {
            player.when(() -> Rs2Player.isInArea(any(WorldPoint.class), anyInt())).thenReturn(true);
            DeathHandler handler = new DeathHandler(config);
            assertTrue(handler.validate());

            handler.execute();

            microbot.verify(() -> Microbot.stopPlugin(MoonsOfPerilPlugin.class));
            microbot.verify(() -> Microbot.showMessage(anyString()), never());
            bank.verifyNoInteractions();

            player.when(() -> Rs2Player.isInArea(any(WorldPoint.class), anyInt())).thenReturn(false);
            assertFalse(handler.validate());
        }
    }

    @Test
    void retriesTheGraveThreeTimesAwayFromLumbridgeWithoutBankingAgain() {
        try (Recovery recovery = new Recovery()) {
            recovery.nearLumbridge(true);
            recovery.bankOpens(true);
            recovery.graveLootable(false);
            assertTrue(recovery.handler.validate());
            recovery.handler.execute();
            recovery.nearLumbridge(false);

            for (int i = 0; i < DeathHandler.MAX_GRAVE_ATTEMPTS; i++) {
                assertTrue(recovery.handler.validate());
                recovery.handler.execute();
            }

            assertFalse(recovery.handler.validate());
            verify(recovery.queryable, times(1 + DeathHandler.MAX_GRAVE_ATTEMPTS)).interact("Loot");
            recovery.bank.verify(Rs2Bank::openBank, times(1));
        }
    }

    @Test
    void stopsRetryingOnceTheGraveIsLooted() {
        try (Recovery recovery = new Recovery()) {
            recovery.nearLumbridge(true);
            recovery.bankOpens(true);
            recovery.graveLootable(false);
            assertTrue(recovery.handler.validate());
            recovery.handler.execute();
            recovery.nearLumbridge(false);
            recovery.graveLootable(true);

            assertTrue(recovery.handler.validate());
            recovery.handler.execute();

            assertFalse(recovery.handler.validate());
            recovery.inventory.verify(Rs2Inventory::all);
        }
    }

    @Test
    void retriesTheBankWhenItFailedOutsideTheLumbridgeArea() {
        try (Recovery recovery = new Recovery()) {
            recovery.nearLumbridge(true);
            recovery.bankOpens(false);
            recovery.graveLootable(true);
            assertTrue(recovery.handler.validate());
            recovery.handler.execute();
            recovery.nearLumbridge(false);

            assertTrue(recovery.handler.validate());
            recovery.handler.execute();
            verify(recovery.queryable, never()).interact("Loot");

            recovery.bankOpens(true);
            assertTrue(recovery.handler.validate());
            recovery.handler.execute();
            verify(recovery.queryable).interact("Loot");
            assertFalse(recovery.handler.validate());
        }
    }

    @Test
    void countsRetriesThatThrow() {
        try (Recovery recovery = new Recovery()) {
            recovery.nearLumbridge(true);
            assertTrue(recovery.handler.validate());
            recovery.nearLumbridge(false);
            recovery.bank.when(Rs2Bank::getNearestBank).thenReturn(null);

            for (int i = 0; i < DeathHandler.MAX_GRAVE_ATTEMPTS; i++) {
                assertTrue(recovery.handler.validate());
                assertThrows(NullPointerException.class, recovery.handler::execute);
            }

            assertFalse(recovery.handler.validate());
        }
    }

    private static class Recovery implements AutoCloseable {
        private final MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
        private final MockedStatic<Global> global = mockStatic(Global.class);
        private final MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
        private final MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
        private final MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
        private final MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
        private final MockedStatic<BreakHandlerScript> breakHandler = mockStatic(BreakHandlerScript.class);
        private final Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        private final DeathHandler handler = new DeathHandler(config());

        private Recovery() {
            Rs2NpcCache cache = mock(Rs2NpcCache.class);
            when(cache.query()).thenReturn(queryable);
            when(queryable.withId(anyInt())).thenReturn(queryable);
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            bank.when(Rs2Bank::getNearestBank).thenReturn(BankLocation.LUMBRIDGE_TOP);
            inventory.when(Rs2Inventory::all).thenReturn(Collections.emptyList());
        }

        private void nearLumbridge(boolean near) {
            player.when(() -> Rs2Player.isInArea(any(WorldPoint.class), anyInt())).thenReturn(near);
        }

        private void bankOpens(boolean opens) {
            bank.when(Rs2Bank::openBank).thenReturn(opens);
        }

        private void graveLootable(boolean lootable) {
            when(queryable.interact("Loot")).thenReturn(lootable);
        }

        @Override
        public void close() {
            breakHandler.close();
            inventory.close();
            bank.close();
            walker.close();
            player.close();
            global.close();
            microbot.close();
        }
    }
}
