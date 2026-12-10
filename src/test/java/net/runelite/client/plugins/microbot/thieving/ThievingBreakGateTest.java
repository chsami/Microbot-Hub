package net.runelite.client.plugins.microbot.thieving;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.microbot.BlockingEventManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.thieving.enums.ThievingNpc;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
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
        BlockingEventManager blockingEvents = mock(BlockingEventManager.class);
        when(blockingEvents.shouldBlockAndProcess()).thenReturn(false);
        microbot.when(Microbot::getBlockingEventManager).thenReturn(blockingEvents);
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any())).thenReturn(Optional.empty());
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        microbot.when(Microbot::getConfigManager).thenReturn(mock(ConfigManager.class));
        player.when(Rs2Player::hasCompletedTutorialIsland).thenReturn(true);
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
}
