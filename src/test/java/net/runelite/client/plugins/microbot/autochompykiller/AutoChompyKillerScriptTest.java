package net.runelite.client.plugins.microbot.autochompykiller;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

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
