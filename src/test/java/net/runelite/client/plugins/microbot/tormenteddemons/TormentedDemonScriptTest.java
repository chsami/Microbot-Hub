package net.runelite.client.plugins.microbot.tormenteddemons;

import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TormentedDemonScriptTest {

    private static TormentedDemonScript stoppableScript() {
        TormentedDemonScript script = spy(new TormentedDemonScript());
        doNothing().when(script).shutdown();
        return script;
    }

    @Test
    void missingSetupStopsBeforeBankingWithReason() {
        TormentedDemonScript script = stoppableScript();
        try (var setups = mockStatic(Rs2InventorySetup.class); var microbot = mockStatic(Microbot.class);
             var bank = mockStatic(Rs2Bank.class)) {
            setups.when(() -> Rs2InventorySetup.isInventorySetup(TormentedDemonScript.SETUP_NAME)).thenReturn(false);

            script.handleBanking(mock(TormentedDemonConfig.class));

            microbot.verify(() -> Microbot.showMessage(TormentedDemonScript.MISSING_SETUP_STOP_REASON));
            microbot.verify(Microbot::getClient, never());
            bank.verify(Rs2Bank::openBank, never());
            bank.verify(Rs2Bank::depositAll, never());
            verify(script).shutdown();
        }
    }

    @Test
    void existingSetupKeepsBanking() {
        TormentedDemonScript script = stoppableScript();
        Client client = mock(Client.class);
        try (var setups = mockStatic(Rs2InventorySetup.class); var microbot = mockStatic(Microbot.class)) {
            setups.when(() -> Rs2InventorySetup.isInventorySetup(TormentedDemonScript.SETUP_NAME)).thenReturn(true);
            microbot.when(Microbot::getClient).thenReturn(client);

            script.handleBanking(mock(TormentedDemonConfig.class));

            microbot.verify(() -> Microbot.showMessage(anyString()), never());
            verify(script, never()).shutdown();
        }
    }

    @Test
    void missingTempleTeleportAfterLoadStopsWithReason() {
        TormentedDemonScript script = stoppableScript();
        try (var microbot = mockStatic(Microbot.class); var bank = mockStatic(Rs2Bank.class);
             var inventory = mockStatic(Rs2Inventory.class)) {
            inventory.when(() -> Rs2Inventory.hasItem(TormentedDemonScript.TEMPLE_TELEPORT)).thenReturn(false);

            script.onSetupLoaded();

            microbot.verify(() -> Microbot.showMessage(TormentedDemonScript.MISSING_TELEPORT_STOP_REASON));
            verify(script).shutdown();
        }
    }

    @Test
    void templeTeleportAfterLoadStartsTravel() {
        TormentedDemonScript script = stoppableScript();
        try (var microbot = mockStatic(Microbot.class); var bank = mockStatic(Rs2Bank.class);
             var inventory = mockStatic(Rs2Inventory.class)) {
            inventory.when(() -> Rs2Inventory.hasItem(TormentedDemonScript.TEMPLE_TELEPORT)).thenReturn(true);

            script.onSetupLoaded();

            microbot.verify(() -> Microbot.showMessage(anyString()), never());
            verify(script, never()).shutdown();
            assertEquals("TRAVEL_TO_TORMENTED", String.valueOf(TormentedDemonScript.BOT_STATUS));
        }
    }

    @Test
    void clearedInteractionIsNotTheTarget() {
        Rs2NpcModel target = mock(Rs2NpcModel.class);
        when(target.getIndex()).thenReturn(7);

        assertFalse(TormentedDemonScript.isInteractingWith(null, target));
    }

    @Test
    void nulledTargetDoesNotThrow() {
        NPC interacting = mock(NPC.class);
        when(interacting.getIndex()).thenReturn(7);

        assertFalse(TormentedDemonScript.isInteractingWith(interacting, null));
    }

    @Test
    void nonNpcInteractionIsNotTheTarget() {
        Rs2NpcModel target = mock(Rs2NpcModel.class);
        when(target.getIndex()).thenReturn(7);

        assertFalse(TormentedDemonScript.isInteractingWith(mock(Player.class), target));
    }

    @Test
    void matchingIndexIsTheTarget() {
        NPC interacting = mock(NPC.class);
        when(interacting.getIndex()).thenReturn(7);
        Rs2NpcModel target = mock(Rs2NpcModel.class);
        when(target.getIndex()).thenReturn(7);

        assertTrue(TormentedDemonScript.isInteractingWith(interacting, target));
    }

    @Test
    void differentIndexIsNotTheTarget() {
        NPC interacting = mock(NPC.class);
        when(interacting.getIndex()).thenReturn(8);
        Rs2NpcModel target = mock(Rs2NpcModel.class);
        when(target.getIndex()).thenReturn(7);

        assertFalse(TormentedDemonScript.isInteractingWith(interacting, target));
    }
}
