package net.runelite.client.plugins.microbot.droelf;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.droelf.enums.ThievingFood;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class DroElfOutOfSuppliesGuardTest
{
    private static final String WITHDRAW_FAILED = "Stopped: Could not withdraw Monkfish after 5 tries,"
            + " although your bank should have it. Set the bank to withdraw as Item (not Note),"
            + " deposit any noted supplies, free up inventory space, and make sure \"Food amount\" is above 0."
            + " Then start the plugin again.";

    private final List<MockedStatic<?>> mocks = new ArrayList<>();
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Bank> bank;
    private MockedStatic<Rs2Inventory> inventory;
    private DroElfConfig config;
    private DroElfScript script;

    @BeforeEach void openLoadedBankWithNoSuppliesCarried() throws Exception
    {
        open(Global.class);
        open(Rs2Player.class);
        open(Rs2Equipment.class);
        microbot = open(Microbot.class);
        bank = open(Rs2Bank.class);
        inventory = open(Rs2Inventory.class);

        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        bank.when(Rs2Bank::isOpen).thenReturn(true);
        bankLoaded(true);
        inventory.when(Rs2Inventory::getInventoryFood).thenReturn(new ArrayList<>());
        inventory.when(Rs2Inventory::emptySlotCount).thenReturn(20);

        config = mock(DroElfConfig.class);
        when(config.useFood()).thenReturn(true);
        when(config.food()).thenReturn(ThievingFood.MONKFISH);
        when(config.foodAmount()).thenReturn(14);

        script = new DroElfScript(config)
        {
            @Override public boolean isRunning()
            {
                return true;
            }
        };
        final Field lockedBank = DroElfScript.class.getDeclaredField("lockedBank");
        lockedBank.setAccessible(true);
        lockedBank.set(script, BankLocation.PRIFDDINAS_NORTH);
    }

    @AfterEach void closeMocks()
    {
        mocks.forEach(MockedStatic::close);
    }

    @Test void stopsWhenTheLoadedBankHasNoFood() throws Exception
    {
        bankTrips(1);

        assertEquals("Stopped: Out of supplies in the bank: Monkfish.", script.getStatus());
    }

    @Test void retriesWhenTheBankStillHasTheFood() throws Exception
    {
        banked("Monkfish", 500);

        bankTrips(1);

        assertRunning();
    }

    @Test void neverStopsOrCountsTripsWhileLoggedOut() throws Exception
    {
        microbot.when(Microbot::isLoggedIn).thenReturn(false);

        bankTrips(10);
        assertRunning();

        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        banked("Monkfish", 500);
        bankTrips(4);
        assertRunning();
    }

    @Test void doesNotCallAnUnloadedBankEmpty() throws Exception
    {
        bankLoaded(false);

        bankTrips(1);

        assertRunning();
    }

    @Test void stopsWithItsOwnMessageAfterRepeatedFailedWithdraws() throws Exception
    {
        banked("Monkfish", 500);

        bankTrips(4);
        assertRunning();
        bankTrips(1);

        assertEquals(WITHDRAW_FAILED, script.getStatus());
    }

    @Test void leavesFoodAdviceOutWhenOnlyTheNecklaceIsMissing() throws Exception
    {
        when(config.useFood()).thenReturn(false);
        when(config.dodgyAmount()).thenReturn(5);
        banked("Dodgy necklace", 50);

        bankTrips(5);

        assertEquals("Stopped: Could not withdraw Dodgy necklace after 5 tries, although your bank should have it."
                + " Set the bank to withdraw as Item (not Note), deposit any noted supplies,"
                + " and free up inventory space. Then start the plugin again.", script.getStatus());
    }

    @Test void showsTheRetryCountWhileTheNextTryOpensTheBank() throws Exception
    {
        banked("Monkfish", 500);

        bankTrips(1);
        assertEquals("Bank withdraw failed, retrying (2/5)", script.getStatus());

        bank.when(Rs2Bank::isOpen).thenReturn(false);
        bankTrips(1);
        assertTrue(script.getStatus().startsWith("Bank withdraw failed, retrying (2/5)"), script.getStatus());
    }

    @Test void doesNotStopWhenTheLastStackArrivesDuringTheBankCheck() throws Exception
    {
        final AtomicInteger bankCounts = new AtomicInteger();
        bank.when(() -> Rs2Bank.count("Monkfish", true)).thenAnswer(call ->
        {
            if (bankCounts.incrementAndGet() == 1) return 6;
            inventory.when(() -> Rs2Inventory.hasUnNotedItem("Monkfish", true)).thenReturn(true);
            return 0;
        });

        bankTrips(1);

        assertEquals(2, bankCounts.get());
        assertRunning();
    }

    @Test void aSuccessfulTripResetsTheFailedTripCount() throws Exception
    {
        banked("Monkfish", 500);

        bankTrips(4);
        inventory.when(() -> Rs2Inventory.hasUnNotedItem("Monkfish", true)).thenReturn(true);
        bankTrips(1);
        inventory.when(() -> Rs2Inventory.hasUnNotedItem("Monkfish", true)).thenReturn(false);
        bankTrips(4);

        assertRunning();
    }

    @Test void withdrawsAPartialStack() throws Exception
    {
        banked("Monkfish", 6);

        bankTrips(1);

        bank.verify(() -> Rs2Bank.withdrawX("Monkfish", 6, true));
    }

    @Test void withdrawsOnlyTheDeficitFromALargeStack() throws Exception
    {
        banked("Monkfish", 500);
        inventory.when(() -> Rs2Inventory.itemQuantity("Monkfish", true)).thenReturn(4);

        bankTrips(1);

        bank.verify(() -> Rs2Bank.withdrawX("Monkfish", 10, true));
    }

    @Test void doesNotTryToWithdrawWhatTheBankLacks() throws Exception
    {
        bankTrips(1);

        bank.verify(() -> Rs2Bank.withdrawX(anyString(), anyInt(), eq(true)), never());
    }

    @Test void stopsWhenOnlyOneOfEarthAndFireRunesIsBanked() throws Exception
    {
        shadowVeilOnly();
        banked("Cosmic rune", 100);
        banked("Earth rune", 100);

        bankTrips(1);

        assertEquals("Stopped: Out of supplies in the bank: Lava battlestaff or Earth + Fire runes.",
                script.getStatus());
    }

    @Test void retriesWhenTheBankHasTheStaffOrBothRunes() throws Exception
    {
        shadowVeilOnly();
        banked("Cosmic rune", 100);
        bank.when(() -> Rs2Bank.hasItem("Lava battlestaff")).thenReturn(true);
        bankTrips(1);
        assertRunning();

        bank.when(() -> Rs2Bank.hasItem("Lava battlestaff")).thenReturn(false);
        banked("Earth rune", 100);
        banked("Fire rune", 100);
        bankTrips(1);
        assertRunning();
    }

    @Test void stopsWhenTooFewCosmicRunesAreLeftForOneCast() throws Exception
    {
        shadowVeilOnly();
        bank.when(() -> Rs2Bank.hasItem("Lava battlestaff")).thenReturn(true);
        inventory.when(() -> Rs2Inventory.hasItem("Lava battlestaff")).thenReturn(true);
        banked("Cosmic rune", 3);

        bankTrips(1);

        assertEquals("Stopped: Out of supplies in the bank: Cosmic rune.", script.getStatus());
    }

    private void shadowVeilOnly()
    {
        when(config.useFood()).thenReturn(false);
        when(config.shadowVeil()).thenReturn(true);
    }

    private void banked(String name, int quantity)
    {
        bank.when(() -> Rs2Bank.count(name, true)).thenReturn(quantity);
    }

    private void bankLoaded(boolean loaded)
    {
        bank.when(() -> Rs2Bank.verifyBankMirrorAfterOpen(true, 0)).thenReturn(loaded);
    }

    private void assertRunning()
    {
        assertFalse(script.getStatus().startsWith("Stopped"), script.getStatus());
    }

    private void bankTrips(int trips) throws Exception
    {
        final Method bankAndRestock = DroElfScript.class.getDeclaredMethod("bankAndRestock");
        bankAndRestock.setAccessible(true);
        for (int i = 0; i < trips; i++) bankAndRestock.invoke(script);
    }

    private <T> MockedStatic<T> open(Class<T> type)
    {
        final MockedStatic<T> mocked = mockStatic(type);
        mocks.add(mocked);
        return mocked;
    }
}
