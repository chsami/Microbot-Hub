package net.runelite.client.plugins.microbot.thieving;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.BlockingEventManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.thieving.enums.ThievingNpc;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class ThievingBreakGateTest {

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Player> player;
    private ThievingScript script;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        player = mockStatic(Rs2Player.class);
        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3222, 3218, 0));
        ThievingConfig config = mock(ThievingConfig.class);
        when(config.THIEVING_NPC()).thenReturn(ThievingNpc.ELVES);
        script = new ThievingScript(config, mock(ThievingPlugin.class));
        Microbot.pauseAllScripts.set(false);
        Rs2AntibanSettings.actionCooldownActive = false;
        Rs2AntibanSettings.microBreakActive = false;
    }

    @AfterEach
    void tearDown() {
        Microbot.pauseAllScripts.set(false);
        Rs2AntibanSettings.actionCooldownActive = false;
        Rs2AntibanSettings.microBreakActive = false;
        player.close();
        microbot.close();
    }

    @Test
    void runsWhenLoggedInAndNothingIsPaused() {
        assertTrue(script.shouldRun());
    }

    @Test
    void stopsWhileBreakHandlerPausesAllScripts() {
        Microbot.pauseAllScripts.set(true);

        assertFalse(script.shouldRun());
    }

    @Test
    void stopsDuringAMicroBreak() {
        Rs2AntibanSettings.microBreakActive = true;

        assertFalse(script.shouldRun());
    }

    @Test
    void stopsDuringAnAntibanActionCooldown() {
        Rs2AntibanSettings.actionCooldownActive = true;

        assertFalse(script.shouldRun());
    }

    @Test
    void stopsWhenLoggedOut() {
        microbot.when(Microbot::isLoggedIn).thenReturn(false);

        assertFalse(script.shouldRun());
    }

    @Test
    void waitGateLeavesTheBaseScriptSideEffectsAlone() {
        script.shouldRun();

        microbot.verify(Microbot::getClientThread, never());
        microbot.verify(Microbot::getConfigManager, never());
        microbot.verify(Microbot::getBlockingEventManager, never());
    }

    @Test
    void loopIdlesWhileTheBaseScriptGateIsClosed() throws Exception {
        BlockingEventManager blockingEvents = mock(BlockingEventManager.class);
        when(blockingEvents.shouldBlockAndProcess()).thenReturn(true);
        microbot.when(Microbot::getBlockingEventManager).thenReturn(blockingEvents);
        player.when(Rs2Player::hasCompletedTutorialIsland).thenReturn(true);

        Method loop = ThievingScript.class.getDeclaredMethod("loop");
        loop.setAccessible(true);
        assertDoesNotThrow(() -> loop.invoke(script));

        player.verify(Rs2Player::getWorldLocation, never());
    }
}
