package net.runelite.client.plugins.microbot.moonsofperil.handlers;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilConfig;
import net.runelite.client.plugins.microbot.moonsofperil.enums.Widgets;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

class ResupplyHandlerTest {
    @Test
    void fishesTheRiverFishingSpotNotTheRetiredMoonsId() {
        assertEquals(ObjectID.RIVER_FISHING_SPOT, ResupplyHandler.BREAM_FISHING_SPOT_ID);
        assertNotEquals(ObjectID.SAILING_GANGPLANK_PROXY_WIDE_VIKING, ResupplyHandler.BREAM_FISHING_SPOT_ID);
    }

    @Test
    void fishingStallsOnlyAfterTimeoutWithoutProgress() {
        long start = 1_000_000L;
        assertFalse(ResupplyHandler.isFishingStalled(start, start));
        assertFalse(ResupplyHandler.isFishingStalled(start, start + ResupplyHandler.FISHING_STALL_TIMEOUT_MS - 1));
        assertTrue(ResupplyHandler.isFishingStalled(start, start + ResupplyHandler.FISHING_STALL_TIMEOUT_MS));
    }

    @Test
    void dropsTheNetAndKnifeLeftOverFromFishing() {
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            inventory.when(() -> Rs2Inventory.contains(ItemID.BIG_NET)).thenReturn(true);
            inventory.when(() -> Rs2Inventory.contains(ItemID.KNIFE)).thenReturn(true);
            inventory.when(() -> Rs2Inventory.drop(anyInt())).thenReturn(true);

            ResupplyHandler.dropFishingTools();

            inventory.verify(() -> Rs2Inventory.drop(ItemID.BIG_NET));
            inventory.verify(() -> Rs2Inventory.drop(ItemID.KNIFE));
        }
    }

    @Test
    void dropsNothingWhenNoFishingToolIsCarried() {
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            ResupplyHandler.dropFishingTools();

            inventory.verify(() -> Rs2Inventory.drop(anyInt()), never());
        }
    }

    @Test
    void skipsGatheringAndReleasesTheBreakLockWhenTheSupplyAreaIsNotReached() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Widget> widget = mockStatic(Rs2Widget.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<BreakHandlerScript> breakHandler = mockStatic(BreakHandlerScript.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(1440, 9632, 0));
            List<Boolean> arrivals = new ArrayList<>();
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), any(Runnable.class), anyLong(), anyInt()))
                    .thenAnswer(invocation -> {
                        BooleanSupplier arrived = invocation.getArgument(0);
                        Runnable walk = invocation.getArgument(1);
                        for (int i = 0; i < 3; i++) {
                            arrivals.add(arrived.getAsBoolean());
                            walk.run();
                        }
                        return false;
                    });

            new ResupplyHandler(mock(MoonsOfPerilConfig.class)).execute();

            assertEquals(List.of(false, false, false), arrivals);
            walker.verify(() -> Rs2Walker.walkWithState(new WorldPoint(1513, 9692, 0), ResupplyHandler.SUPPLY_REACHED_DISTANCE), times(3));
            inventory.verifyNoInteractions();
            breakHandler.verify(() -> BreakHandlerScript.setLockState(false));
        }
    }

    @Test
    void stopsWalkingToSuppliesWhenAFightIsActive() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Widget> widget = mockStatic(Rs2Widget.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<BreakHandlerScript> breakHandler = mockStatic(BreakHandlerScript.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(1440, 9632, 0));
            widget.when(() -> Rs2Widget.isWidgetVisible(Widgets.BOSS_HEALTH_BAR.getID())).thenReturn(true);
            List<Boolean> walkEnded = new ArrayList<>();
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), any(Runnable.class), anyLong(), anyInt()))
                    .thenAnswer(invocation -> {
                        BooleanSupplier ended = invocation.getArgument(0);
                        walkEnded.add(ended.getAsBoolean());
                        return true;
                    });

            new ResupplyHandler(mock(MoonsOfPerilConfig.class)).execute();

            assertEquals(List.of(true), walkEnded);
            inventory.verifyNoInteractions();
            breakHandler.verify(() -> BreakHandlerScript.setLockState(false));
        }
    }
}
