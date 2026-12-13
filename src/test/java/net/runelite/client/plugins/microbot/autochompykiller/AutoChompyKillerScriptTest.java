package net.runelite.client.plugins.microbot.autochompykiller;

import net.runelite.api.Client;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.player.models.Rs2PlayerModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AutoChompyKillerScriptTest {

    @Test
    void tickWithoutLocalPlayerLocationSkipsWithoutError() {
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        AutoChompyKillerScript script = new AutoChompyKillerScript() {{
            scheduledExecutorService = executor;
        }};

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> rs2Player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::isLoggedIn).thenReturn(true);
            rs2Player.when(Rs2Player::getWorldLocation).thenReturn(null);

            script.run(mock(AutoChompyKillerConfig.class));
            ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
            verify(executor).scheduleWithFixedDelay(tick.capture(), anyLong(), anyLong(), any(TimeUnit.class));
            tick.getValue().run();

            rs2Player.verify(Rs2Player::getWorldLocation);
            microbot.verify(Microbot::getClient, never());
            microbot.verify(Microbot::getRs2NpcCache, never());
            microbot.verify(Microbot::getRs2TileObjectCache, never());
        }
    }

    @Test
    void cantReachAfterSuckSkipsOnlyThatBubble() {
        AutoChompyKillerScript script = new AutoChompyKillerScript();
        WorldPoint unreachable = new WorldPoint(2335, 3062, 0);
        WorldPoint other = new WorldPoint(2340, 3060, 0);

        script.lastClickedBubble = unreachable;
        script.handleCantReachBubbles();

        assertTrue(script.isBubbleSkipped(new WorldPoint(2335, 3062, 0)));
        assertFalse(script.isBubbleSkipped(other));
        assertNull(script.lastClickedBubble);
    }

    @Test
    void cantReachOutsideFillingBellowsSkipsNothing() {
        AutoChompyKillerScript script = new AutoChompyKillerScript();
        WorldPoint bubble = new WorldPoint(2335, 3062, 0);
        script.state = AutoChompyKillerState.ATTACKING;

        script.lastClickedBubble = bubble;
        script.handleCantReachBubbles();

        assertFalse(script.isBubbleSkipped(bubble));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void findSwampBubblesLeavesOutSkippedBubble(boolean reachable) {
        AutoChompyKillerScript script = new AutoChompyKillerScript();
        WorldPoint player = new WorldPoint(2336, 3061, 0);
        WorldPoint unreachable = new WorldPoint(2335, 3062, 0);
        WorldPoint other = new WorldPoint(2340, 3060, 0);
        Rs2TileObjectModel skippedBubble = bubbleAt(unreachable, reachable);
        Rs2TileObjectModel otherBubble = bubbleAt(other, reachable);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.getStream()).thenAnswer(invocation -> Stream.of(skippedBubble, otherBubble));

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedConstruction<Rs2PlayerModel> playerModel = mockConstruction(Rs2PlayerModel.class, (model, context) -> {
                 when(model.getWorldLocation()).thenReturn(player);
                 when(model.getWorldView()).thenReturn(mock(WorldView.class));
             })) {
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            when(cache.query()).thenAnswer(invocation -> new Rs2TileObjectQueryable());

            assertSame(skippedBubble, script.findSwampBubbles());

            script.lastClickedBubble = unreachable;
            script.handleCantReachBubbles();

            assertSame(otherBubble, script.findSwampBubbles());
        }
    }

    @Test
    void retryDelayCoversEarliestSkippedBubble() {
        AutoChompyKillerScript script = new AutoChompyKillerScript();
        assertEquals(0, script.millisUntilSkippedBubbleRetry());

        script.lastClickedBubble = new WorldPoint(2335, 3062, 0);
        script.handleCantReachBubbles();

        long retryInMs = script.millisUntilSkippedBubbleRetry();
        assertTrue(retryInMs > 0 && retryInMs <= 60_000);
    }

    private static Rs2TileObjectModel bubbleAt(WorldPoint location, boolean reachable) {
        Rs2TileObjectModel bubble = mock(Rs2TileObjectModel.class);
        when(bubble.getId()).thenReturn(ObjectID.SWAMPBUBBLES);
        when(bubble.getName()).thenReturn("Swamp bubbles");
        when(bubble.getWorldLocation()).thenReturn(location);
        when(bubble.isReachable()).thenReturn(reachable);
        return bubble;
    }

    @Test
    void waitingOnUnreachableBubblesDoesNotTripFillingBellowsStall() {
        AutoChompyKillerScript script = new AutoChompyKillerScript();
        long now = System.currentTimeMillis();

        script.waitingOnUnreachableBubbles = true;
        assertFalse(script.handleStateTimeout(now + 20_000));
        assertFalse(script.handleStateTimeout(now + 40_000));

        script.waitingOnUnreachableBubbles = false;
        assertFalse(script.handleStateTimeout(now + 50_000));
        assertTrue(script.handleStateTimeout(now + 60_000));
    }

    @Test
    void fillingBellowsStallStillFiresWhenNotWaiting() {
        AutoChompyKillerScript script = new AutoChompyKillerScript();
        long now = System.currentTimeMillis();

        assertFalse(script.handleStateTimeout(now + 10_000));
        assertTrue(script.handleStateTimeout(now + 20_000));
        assertFalse(script.handleStateTimeout(now + 30_000));
    }

    @Test
    void startupClearsSkippedBubbles() {
        AutoChompyKillerScript script = new AutoChompyKillerScript();
        WorldPoint bubble = new WorldPoint(2335, 3062, 0);
        script.lastClickedBubble = bubble;
        script.handleCantReachBubbles();

        script.startup();

        assertFalse(script.isBubbleSkipped(bubble));
    }
}
