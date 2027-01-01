package net.runelite.client.plugins.microbot.fletching;

import net.runelite.client.plugins.microbot.fletching.enums.FletchingItem;
import net.runelite.client.plugins.microbot.fletching.enums.FletchingMaterial;
import net.runelite.client.plugins.microbot.fletching.enums.FletchingMode;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;

class FletchingModeChangeTest {

    private FletchingMode selectedMode;
    private FletchingScript script;

    private final FletchingConfig config = new FletchingConfig() {
        @Override
        public FletchingMode fletchingMode() {
            return selectedMode;
        }
    };

    @BeforeEach
    void setUp() {
        script = new FletchingScript();
    }

    private void start(FletchingMode mode) {
        selectedMode = mode;
        script.fletchingMode = mode;
        script.configuredMode = mode;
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
}
