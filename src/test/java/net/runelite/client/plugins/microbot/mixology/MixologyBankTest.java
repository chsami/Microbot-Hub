package net.runelite.client.plugins.microbot.mixology;

import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.function.BooleanSupplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class MixologyBankTest {

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Bank> bank;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Global> global;
    private MixologyScript script;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        bank = mockStatic(Rs2Bank.class);
        inventory = mockStatic(Rs2Inventory.class);
        global = mockStatic(Global.class);
        bank.when(Rs2Bank::openBank).thenReturn(true);
        script = spy(new MixologyScript());
        doNothing().when(script).shutdown();
    }

    @AfterEach
    void tearDown() {
        global.close();
        inventory.close();
        bank.close();
        microbot.close();
    }

    @Test
    void stopsAfterRepeatedFailedPasteDeposits() {
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenReturn(false);

        for (int i = 1; i < MixologyScript.MAX_FAILED_ATTEMPTS; i++) {
            script.bankPaste();
        }
        verify(script, never()).stopWith(any());

        script.bankPaste();

        verify(script).stopWith(MixologyScript.DEPOSIT_FAILED + " " + MixologyScript.RESTART_ADVICE);
        bank.verify(() -> Rs2Bank.depositAll(ItemID.MM_MOX_PASTE), times(MixologyScript.MAX_FAILED_ATTEMPTS));
    }

    @Test
    void keepsGoingWhenTheDepositWorks() {
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenReturn(true);

        for (int i = 0; i < MixologyScript.MAX_FAILED_ATTEMPTS + 1; i++) {
            script.bankPaste();
        }

        verify(script, never()).stopWith(any());
    }
}
