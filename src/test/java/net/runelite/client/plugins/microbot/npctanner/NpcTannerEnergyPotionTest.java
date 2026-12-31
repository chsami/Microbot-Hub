package net.runelite.client.plugins.microbot.npctanner;

import net.runelite.api.Client;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class NpcTannerEnergyPotionTest {

    private static final String ENERGY = "Energy potion";
    private static final String STAMINA = "Stamina potion";
    private static final int POTION_ID = 3008;

    private int energy;
    private boolean potionHeld;

    @BeforeEach
    void setUp() {
        energy = 4600;
        potionHeld = false;
    }

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    void noPotionsInTheBankGivesUpWithoutWithdrawing() throws Exception {
        runWith(false, true, true, () -> {
        }, (bank, inventory) -> {
            bank.verify(() -> Rs2Bank.hasBankItem(ENERGY), times(1));
            bank.verify(() -> Rs2Bank.hasBankItem(STAMINA), times(1));
            bank.verify(() -> Rs2Bank.withdrawOne(anyString()), never());
            inventory.verify(() -> Rs2Inventory.interact(any(Rs2ItemModel.class), anyString()), never());
        });
    }

    @Test
    void closedBankSkipsPotions() throws Exception {
        runWith(true, false, true, () -> {
        }, (bank, inventory) -> bank.verify(() -> Rs2Bank.withdrawOne(anyString()), never()));
    }

    @Test
    void stoppedScriptSkipsPotions() throws Exception {
        runWith(true, true, true, () -> Thread.currentThread().interrupt(),
                (bank, inventory) -> bank.verify(() -> Rs2Bank.withdrawOne(anyString()), never()));
    }

    @Test
    void failedDrinkGivesUpAndDepositsThePotion() throws Exception {
        runWith(true, true, false, () -> {
        }, (bank, inventory) -> {
            bank.verify(() -> Rs2Bank.withdrawOne(ENERGY), times(1));
            bank.verify(() -> Rs2Bank.depositOne(ENERGY), times(1));
        });
    }

    @Test
    void drinksEnergyPotionsUntilTheThreshold() throws Exception {
        runWith(true, true, true, () -> {
        }, (bank, inventory) -> bank.verify(() -> Rs2Bank.withdrawOne(ENERGY), times(3)));
    }

    @Test
    void energyThatNeverRisesStopsAtTheDoseLimit() throws Exception {
        energy = Integer.MIN_VALUE;
        runWith(true, true, true, () -> {
        }, (bank, inventory) -> bank.verify(() -> Rs2Bank.withdrawOne(ENERGY), times(7)));
    }

    private void runWith(boolean inBank, boolean bankOpen, boolean drinkWorks, Runnable before, Check check) throws Exception {
        npcTannerScript script = new npcTannerScript();
        Client client = mock(Client.class);
        when(client.getEnergy()).thenAnswer(invocation -> energy);
        Rs2ItemModel potion = mock(Rs2ItemModel.class);
        when(potion.getId()).thenReturn(POTION_ID);
        Method method = npcTannerScript.class.getDeclaredMethod("useStaminaPotions");
        method.setAccessible(true);
        try (MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                    .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(0)).getAsBoolean());
            bank.when(Rs2Bank::isOpen).thenReturn(bankOpen);
            bank.when(() -> Rs2Bank.hasBankItem(anyString())).thenReturn(inBank);
            bank.when(() -> Rs2Bank.withdrawOne(anyString())).thenAnswer(invocation -> potionHeld = true);
            inventory.when(() -> Rs2Inventory.hasItem(anyString())).thenAnswer(invocation -> potionHeld);
            inventory.when(() -> Rs2Inventory.get(anyString())).thenAnswer(invocation -> potionHeld ? potion : null);
            inventory.when(() -> Rs2Inventory.count(POTION_ID)).thenAnswer(invocation -> potionHeld ? 1 : 0);
            inventory.when(() -> Rs2Inventory.interact(any(Rs2ItemModel.class), anyString())).thenAnswer(invocation -> {
                if (drinkWorks) {
                    potionHeld = false;
                    energy += 1000;
                }
                return true;
            });

            before.run();
            method.invoke(script);

            check.verify(bank, inventory);
        }
    }

    private interface Check {
        void verify(MockedStatic<Rs2Bank> bank, MockedStatic<Rs2Inventory> inventory);
    }
}
