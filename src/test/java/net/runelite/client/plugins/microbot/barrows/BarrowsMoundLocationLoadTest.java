package net.runelite.client.plugins.microbot.barrows;

import net.runelite.api.Client;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.coords.Rs2WorldArea;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

class BarrowsMoundLocationLoadTest
{
    private static final WorldPoint MOUND_SURFACE = new WorldPoint(3565, 3289, 0);
    private static final WorldPoint CRYPT = new WorldPoint(3557, 9703, 3);
    private static final String DIG_STILL_LOADING = "Area still loading after digging into the mound — will retry next tick.";
    private static final String LEAVE_STILL_LOADING = "Area still loading after leaving the mound — will retry next tick.";

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Rs2Random> random;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<InputArbiter> input;

    @BeforeEach
    void setUp()
    {
        microbot = mockStatic(Microbot.class);
        player = mockStatic(Rs2Player.class);
        random = mockStatic(Rs2Random.class);
        inventory = mockStatic(Rs2Inventory.class);
        input = mockStatic(InputArbiter.class);
        microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
        microbot.when(Microbot::getClientThread).thenReturn(mock(ClientThread.class));
        random.when(() -> Rs2Random.between(anyInt(), anyInt())).thenAnswer(call -> call.getArgument(0));
    }

    @AfterEach
    void tearDown()
    {
        input.close();
        inventory.close();
        random.close();
        player.close();
        microbot.close();
    }

    @Test
    void digKeepsWaitingThroughTheRegionLoadUntilTheCryptAppears()
    {
        AtomicInteger calls = new AtomicInteger();
        player.when(Rs2Player::getWorldLocation).thenAnswer(call -> calls.incrementAndGet() <= 2 ? null : CRYPT);
        Rs2WorldArea mound = mock(Rs2WorldArea.class);
        when(mound.contains(any())).thenReturn(true);

        assertDoesNotThrow(() -> runningScript().digIntoTheMound(mound, false));
        assertTrue(calls.get() >= 3);
    }

    @Test
    void digGivesUpWhenThePlayerLocationNeverComesBack()
    {
        AtomicInteger calls = new AtomicInteger();
        player.when(Rs2Player::getWorldLocation).thenAnswer(call -> {
            if (calls.incrementAndGet() > 200) {
                throw new AssertionError("digIntoTheMound kept looping on a missing player location");
            }
            return null;
        });
        input.when(InputArbiter::isHuman).thenReturn(true);
        Rs2WorldArea mound = mock(Rs2WorldArea.class);
        when(mound.contains(any())).thenReturn(true);

        assertDoesNotThrow(() -> runningScript().digIntoTheMound(mound, false));
        microbot.verify(() -> Microbot.log(DIG_STILL_LOADING), times(1));
    }

    @Test
    void climbingOutWaitsThroughTheRegionLoadAndDropsPrayer()
    {
        AtomicBoolean climbed = new AtomicBoolean();
        AtomicInteger loadingCalls = new AtomicInteger();
        player.when(Rs2Player::getWorldLocation).thenAnswer(call -> {
            if (!climbed.get()) {
                return CRYPT;
            }
            return loadingCalls.incrementAndGet() <= 2 ? null : MOUND_SURFACE;
        });

        BarrowsScript script = scriptWithStairs(climbed);

        try (MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class))
        {
            walker.when(() -> Rs2Walker.canReach(any(WorldPoint.class))).thenReturn(true);

            assertDoesNotThrow(script::leaveTheMound);

            prayer.verify(Rs2Prayer::disableAllPrayers);
        }
        assertTrue(climbed.get());
        microbot.verify(() -> Microbot.log(LEAVE_STILL_LOADING), never());
    }

    @Test
    void climbingOutLogsOnceWhenTheAreaNeverFinishesLoading()
    {
        AtomicBoolean climbed = new AtomicBoolean();
        AtomicInteger loadingCalls = new AtomicInteger();
        player.when(Rs2Player::getWorldLocation).thenAnswer(call -> {
            if (!climbed.get()) {
                return CRYPT;
            }
            if (loadingCalls.incrementAndGet() > 200) {
                throw new AssertionError("leaveTheMound kept looping on a missing player location");
            }
            return null;
        });
        input.when(InputArbiter::isHuman).thenReturn(true);

        BarrowsScript script = scriptWithStairs(climbed);

        try (MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class))
        {
            walker.when(() -> Rs2Walker.canReach(any(WorldPoint.class))).thenReturn(true);

            assertDoesNotThrow(script::leaveTheMound);

            prayer.verify(Rs2Prayer::disableAllPrayers, never());
        }
        microbot.verify(() -> Microbot.log(LEAVE_STILL_LOADING), times(1));
    }

    private static BarrowsScript scriptWithStairs(AtomicBoolean climbed)
    {
        Rs2TileObjectModel stairs = mock(Rs2TileObjectModel.class);
        when(stairs.getWorldLocation()).thenReturn(new WorldPoint(3556, 9700, 3));
        when(stairs.click("Climb-up")).thenAnswer(call -> {
            climbed.set(true);
            return true;
        });
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        when(query.nearest()).thenReturn(stairs);
        Rs2TileObjectCache objects = mock(Rs2TileObjectCache.class);
        when(objects.query()).thenReturn(query);

        BarrowsScript script = runningScript();
        script.rs2TileObjectCache = objects;
        return script;
    }

    private static BarrowsScript runningScript()
    {
        ScheduledFuture<?> running = mock(ScheduledFuture.class);
        return new BarrowsScript()
        {
            {
                mainScheduledFuture = running;
            }
        };
    }
}
