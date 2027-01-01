package net.runelite.client.plugins.microbot.fletching;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.fletching.enums.FletchingItem;
import net.runelite.client.plugins.microbot.fletching.enums.FletchingMaterial;
import net.runelite.client.plugins.microbot.fletching.enums.FletchingMode;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class FletchingModeChangeTest {

    private static final String STRINGING_MESSAGE =
            "Mode changed to Stringing. Your inventory will be deposited on the next bank trip.";

    private FletchingMode selectedMode;
    private FletchingScript script;
    private String previousStatus;
    private boolean previousCooldown;
    private boolean previousNaturalMouse;

    private final FletchingConfig config = new FletchingConfig() {
        @Override
        public FletchingMode fletchingMode() {
            return selectedMode;
        }

        @Override
        public boolean useBowStringSpool() {
            return false;
        }
    };

    private static class ManualLoopScript extends FletchingScript {
        private ManualLoopScript(ScheduledExecutorService executor) {
            scheduledExecutorService.shutdownNow();
            scheduledExecutorService = executor;
        }
    }

    @BeforeEach
    void setUp() {
        script = new FletchingScript();
        previousStatus = Microbot.status;
        previousCooldown = Rs2AntibanSettings.actionCooldownActive;
        previousNaturalMouse = Rs2AntibanSettings.naturalMouse;
    }

    @AfterEach
    void tearDown() {
        Microbot.status = previousStatus;
        Rs2AntibanSettings.actionCooldownActive = previousCooldown;
        Rs2AntibanSettings.naturalMouse = previousNaturalMouse;
    }

    private void start(FletchingMode mode) {
        selectedMode = mode;
        script.fletchingMode = mode;
        script.configuredMode = mode;
    }

    @Test
    void runningLoopPicksUpTheModeChangeAndReportsItOnce() {
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        script = new ManualLoopScript(executor);
        selectedMode = FletchingMode.UNSTRUNG;

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Antiban> antiban = mockStatic(Rs2Antiban.class)) {
            microbot.when(Microbot::isLoggedIn).thenReturn(true);
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3165, 3487, 0));

            script.run(config);
            ArgumentCaptor<Runnable> loop = ArgumentCaptor.forClass(Runnable.class);
            verify(executor).scheduleWithFixedDelay(loop.capture(), anyLong(), anyLong(), eq(TimeUnit.MILLISECONDS));
            Rs2AntibanSettings.actionCooldownActive = true;

            loop.getValue().run();
            assertEquals(FletchingMode.UNSTRUNG, script.fletchingMode);

            selectedMode = FletchingMode.STRUNG;
            loop.getValue().run();
            loop.getValue().run();

            assertEquals(FletchingMode.STRUNG, script.fletchingMode);
            assertEquals(STRINGING_MESSAGE, Microbot.status);
            microbot.verify(() -> Microbot.log(STRINGING_MESSAGE), times(1));
        }
    }

    @Test
    void changingCuttingToStringingAppliesWhileRunning() {
        start(FletchingMode.UNSTRUNG);

        selectedMode = FletchingMode.STRUNG;
        script.applyModeChange(config);

        assertEquals(FletchingMode.STRUNG, script.fletchingMode);
        assertTrue(script.depositBeforeNextTrip);
    }

    @Test
    void unchangedConfigKeepsTheAutomaticSwitchToStringing() {
        start(FletchingMode.UNSTRUNG_STRUNG);
        script.fletchingMode = FletchingMode.STRUNG;

        script.applyModeChange(config);

        assertEquals(FletchingMode.STRUNG, script.fletchingMode);
        assertFalse(script.depositBeforeNextTrip);
    }

    @Test
    void modeChangeClearsTheProgressiveChoice() {
        start(FletchingMode.PROGRESSIVE);
        script.model.setFletchingItem(FletchingItem.SHORT);
        script.model.setFletchingMaterial(FletchingMaterial.LOG);

        selectedMode = FletchingMode.PROGRESSIVE_STRUNG;
        script.applyModeChange(config);

        assertNull(script.model.getFletchingItem());
        assertNull(script.model.getFletchingMaterial());
    }

    @Test
    void failedDepositIsRetriedOnTheNextBankVisit() {
        start(FletchingMode.UNSTRUNG);
        selectedMode = FletchingMode.PROGRESSIVE;
        script.applyModeChange(config);

        try (MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class)) {
            bank.when(Rs2Bank::isOpen).thenReturn(true);
            bank.when(Rs2Bank::depositAll).thenReturn(false);

            script.bankItems(config);
            script.bankItems(config);

            bank.verify(Rs2Bank::depositAll, times(2));
            bank.verify(Rs2Bank::isOpen, times(2));
            bank.verifyNoMoreInteractions();
            assertTrue(script.depositBeforeNextTrip);
        }
    }

    @Test
    void successfulDepositClearsTheFlagAndContinuesTheTrip() {
        String logs = FletchingMaterial.LOG.getLogItemName();
        start(FletchingMode.STRUNG);
        selectedMode = FletchingMode.UNSTRUNG;
        script.applyModeChange(config);
        script.secondaryItemToFletch = logs;
        Rs2AntibanSettings.naturalMouse = false;

        try (MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class)) {
            bank.when(Rs2Bank::isOpen).thenReturn(true);
            bank.when(Rs2Bank::depositAll).thenReturn(true);
            bank.when(() -> Rs2Bank.hasItem(logs)).thenReturn(true);
            inventory.when(() -> Rs2Inventory.hasItem("knife")).thenReturn(true);

            script.bankItems(config);

            assertFalse(script.depositBeforeNextTrip);
            bank.verify(Rs2Bank::depositAll, times(1));
            bank.verify(() -> Rs2Bank.withdrawAll(logs));
            bank.verify(Rs2Bank::closeBank);
        }
    }
}
