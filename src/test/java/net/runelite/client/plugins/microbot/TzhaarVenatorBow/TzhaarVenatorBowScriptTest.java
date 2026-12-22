package net.runelite.client.plugins.microbot.TzhaarVenatorBow;

import net.runelite.api.Client;
import net.runelite.api.ItemComposition;
import net.runelite.api.TileItem;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.grandexchange.Rs2GrandExchange;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2GroundItem;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.models.RS2Item;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.MockedStatic;

import java.util.Optional;
import java.util.concurrent.Callable;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class TzhaarVenatorBowScriptTest {

    private static final int OBSIDIAN_CAPE = 6568;

    @Test
    @Timeout(10)
    void telegrabLootCastsTheSpellOnTheItemInsteadOfTakingIt() {
        try (MockedStatic<Rs2GroundItem> ground = mockStatic(Rs2GroundItem.class)) {
            runLoot(true, true, ground);

            ground.verify(() -> Rs2GroundItem.interact(OBSIDIAN_CAPE, "Cast", 10));
            ground.verify(() -> Rs2GroundItem.interact(any(RS2Item.class)), never());
        }
    }

    @Test
    @Timeout(10)
    void telegrabLootSendsNothingWhenTheSpellIsNotSelected() {
        try (MockedStatic<Rs2GroundItem> ground = mockStatic(Rs2GroundItem.class)) {
            runLoot(true, false, ground);

            ground.verify(() -> Rs2GroundItem.interact(anyInt(), anyString(), anyInt()), never());
            ground.verify(() -> Rs2GroundItem.interact(any(RS2Item.class)), never());
        }
    }

    @Test
    @Timeout(10)
    void telegrabLootSendsNothingWhenTheCastFails() {
        try (MockedStatic<Rs2GroundItem> ground = mockStatic(Rs2GroundItem.class)) {
            runLoot(false, true, ground);

            ground.verify(() -> Rs2GroundItem.interact(anyInt(), anyString(), anyInt()), never());
            ground.verify(() -> Rs2GroundItem.interact(any(RS2Item.class)), never());
        }
    }

    @SuppressWarnings("unchecked")
    private static void runLoot(boolean castSent, boolean spellSelected, MockedStatic<Rs2GroundItem> ground) {
        ItemComposition composition = mock(ItemComposition.class);
        when(composition.getName()).thenReturn("Obsidian cape");
        when(composition.getId()).thenReturn(OBSIDIAN_CAPE);
        TileItem tileItem = mock(TileItem.class);
        when(tileItem.getQuantity()).thenReturn(1);
        RS2Item item = mock(RS2Item.class);
        when(item.getItem()).thenReturn(composition);
        when(item.getTileItem()).thenReturn(tileItem);

        Client client = mock(Client.class);
        when(client.isWidgetSelected()).thenReturn(spellSelected);
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any(Callable.class))).thenAnswer(i -> Optional.ofNullable(((Callable<Object>) i.getArgument(0)).call()));

        TzHaarVenatorBowConfig config = mock(TzHaarVenatorBowConfig.class);
        when(config.teleGrabLoot()).thenReturn(true);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Antiban> antiban = mockStatic(Rs2Antiban.class);
             MockedStatic<Rs2Magic> magic = mockStatic(Rs2Magic.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2GrandExchange> grandExchange = mockStatic(Rs2GrandExchange.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            magic.when(() -> Rs2Magic.cast(MagicAction.TELEKINETIC_GRAB)).thenReturn(castSent);
            inventory.when(() -> Rs2Inventory.waitForInventoryChanges(anyInt())).thenReturn(true);
            grandExchange.when(() -> Rs2GrandExchange.getPrice(anyInt())).thenReturn(100);
            ground.when(() -> Rs2GroundItem.getAll(10)).thenReturn(new RS2Item[]{item});

            new TzhaarVenatorBowScript().Loot(config);
        }
    }
}
