package net.runelite.client.plugins.microbot.blastoisefurnace;

import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static net.runelite.api.gameval.ItemID.COINS;
import static net.runelite.api.gameval.ObjectID.BLAST_FURNACE_AUTOMATA_COFFER;
import static net.runelite.api.gameval.VarbitID.BLAST_FURNACE_COFFER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BlastoiseFurnaceCofferTest {

    private final AtomicBoolean bankOpen = new AtomicBoolean();
    private boolean bankOpens = true;
    private int previousBreakIn;
    private Rs2TileObjectQueryable query;
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Bank> bank;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Dialogue> dialogue;
    private MockedStatic<Rs2Player> player;

    @BeforeEach
    void setUp() {
        previousBreakIn = BreakHandlerScript.breakIn;
        BreakHandlerScript.breakIn = -1;
        Client client = mock(Client.class);
        when(client.getRealSkillLevel(Skill.SMITHING)).thenReturn(60);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        query = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        when(cache.query()).thenReturn(query);

        microbot = mockStatic(Microbot.class);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
        bank = mockStatic(Rs2Bank.class);
        bank.when(Rs2Bank::isOpen).thenAnswer(invocation -> bankOpen.get());
        bank.when(Rs2Bank::openBank).thenAnswer(invocation -> {
            bankOpen.set(bankOpens);
            return bankOpens;
        });
        bank.when(Rs2Bank::closeBank).thenAnswer(invocation -> {
            bankOpen.set(false);
            return true;
        });
        inventory = mockStatic(Rs2Inventory.class);
        dialogue = mockStatic(Rs2Dialogue.class);
        player = mockStatic(Rs2Player.class);
        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(1948, 4957, 0));
    }

    @AfterEach
    void tearDown() {
        player.close();
        dialogue.close();
        inventory.close();
        bank.close();
        microbot.close();
        BreakHandlerScript.breakIn = previousBreakIn;
    }

    @Test
    void stopsWithTheCoinsNeededAndFoundWhenTheCofferIsEmpty() {
        coins(0, 1_000, 500);

        assertFalse(script().checkAndTopOffCoffer());

        assertEquals("Not enough coins for the coffer, stopped", Microbot.status);
        microbot.verify(() -> Microbot.showMessage(BlastoiseFurnaceScript.cofferStopMessage(72_000, 1_500)), times(1));
        verifyStops(1);
        assertTrue(BlastoiseFurnaceScript.cofferStopMessage(72_000, 1_500).contains("needs 72,000 coins, but only 1,500"));
    }

    @Test
    void keepsGoingWhenTheCofferStillHasCoins() {
        coins(30_000, 0, 0);

        assertTrue(script().checkAndTopOffCoffer());

        microbot.verify(() -> Microbot.showMessage(anyString()), never());
        verifyStops(0);
        verify(query, never()).interact(BLAST_FURNACE_AUTOMATA_COFFER, "use");
    }

    @Test
    void retriesInsteadOfStoppingWhenTheBankDoesNotOpen() {
        bankOpens = false;
        coins(0, 0, 0);

        assertFalse(script().checkAndTopOffCoffer());

        microbot.verify(() -> Microbot.showMessage(anyString()), never());
        verifyStops(0);
    }

    @Test
    void withdrawsOnlyTheCoinsMissingFromTheInventory() {
        coins(0, 50_000, 30_000);

        assertTrue(script().checkAndTopOffCoffer());

        bank.verify(() -> Rs2Bank.withdrawX(COINS, 42_000), times(1));
        verify(query, times(1)).interact(BLAST_FURNACE_AUTOMATA_COFFER, "use");
        verifyStops(0);
    }

    @Test
    void usesCarriedCoinsWithoutWithdrawing() {
        coins(0, 0, 72_000);

        assertTrue(script().checkAndTopOffCoffer());

        bank.verify(() -> Rs2Bank.withdrawX(eq(COINS), anyInt()), never());
        verify(query, times(1)).interact(BLAST_FURNACE_AUTOMATA_COFFER, "use");
        verifyStops(0);
    }

    @Test
    void fillsTheCofferWhenTheCoinWaitEndsEarlyButTheCoinsAreThere() {
        coins(0, 500_000, 0);

        try (MockedStatic<Global> global = mockStatic(Global.class)) {
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), eq(5000))).thenReturn(true);
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), eq(1800))).thenReturn(false);

            assertTrue(script().checkAndTopOffCoffer());

            global.verify(() -> Global.sleepUntil(any(BooleanSupplier.class), eq(1800)), times(1));
        }

        bank.verify(() -> Rs2Bank.withdrawX(COINS, 72_000), times(1));
        microbot.verify(() -> Microbot.showMessage(anyString()), never());
        verifyStops(0);
    }

    @Test
    void doesNotStopThePluginWhenTheScriptMayNotRunAfterTheCoinWait() {
        coins(0, 0, 0);
        microbot.when(Microbot::isLoggedIn).thenReturn(false);

        assertFalse(script().checkAndTopOffCoffer());

        microbot.verify(() -> Microbot.showMessage(anyString()), never());
        verifyStops(0);
    }

    private void coins(int inCoffer, int inBank, int carried) {
        microbot.when(() -> Microbot.getVarbitValue(BLAST_FURNACE_COFFER)).thenReturn(inCoffer);
        bank.when(() -> Rs2Bank.count(COINS)).thenReturn(inBank);
        inventory.when(() -> Rs2Inventory.itemQuantity(COINS)).thenReturn(carried);
    }

    private void verifyStops(int count) {
        microbot.verify(() -> Microbot.stopPlugin(nullable(Plugin.class)), times(count));
    }

    private static BlastoiseFurnaceScript script() {
        return new BlastoiseFurnaceScript(null, null);
    }
}
