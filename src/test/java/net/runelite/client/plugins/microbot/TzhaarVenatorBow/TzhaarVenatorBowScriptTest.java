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
import net.runelite.client.plugins.microbot.util.magic.Rs2Spells;
import net.runelite.client.plugins.microbot.util.models.RS2Item;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.MockedStatic;

import java.util.Optional;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

class TzhaarVenatorBowScriptTest {

    private static final int OBSIDIAN_CAPE = 6568;

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Antiban> antiban;
    private MockedStatic<Rs2Magic> magic;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2GrandExchange> grandExchange;
    private MockedStatic<Rs2GroundItem> ground;
    private Client client;
    private TzHaarVenatorBowConfig config;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ItemComposition composition = mock(ItemComposition.class);
        when(composition.getName()).thenReturn("Obsidian cape");
        when(composition.getId()).thenReturn(OBSIDIAN_CAPE);
        TileItem tileItem = mock(TileItem.class);
        when(tileItem.getQuantity()).thenReturn(1);
        RS2Item item = mock(RS2Item.class);
        when(item.getItem()).thenReturn(composition);
        when(item.getTileItem()).thenReturn(tileItem);

        client = mock(Client.class);
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any(Callable.class))).thenAnswer(i -> Optional.ofNullable(((Callable<Object>) i.getArgument(0)).call()));

        config = mock(TzHaarVenatorBowConfig.class);
        when(config.teleGrabLoot()).thenReturn(true);

        microbot = mockStatic(Microbot.class);
        antiban = mockStatic(Rs2Antiban.class);
        magic = mockStatic(Rs2Magic.class);
        inventory = mockStatic(Rs2Inventory.class);
        grandExchange = mockStatic(Rs2GrandExchange.class);
        ground = mockStatic(Rs2GroundItem.class);

        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        inventory.when(() -> Rs2Inventory.waitForInventoryChanges(anyInt())).thenReturn(true);
        grandExchange.when(() -> Rs2GrandExchange.getPrice(anyInt())).thenReturn(100);
        ground.when(() -> Rs2GroundItem.getAll(10)).thenReturn(new RS2Item[]{item});

        TzhaarVenatorBowScript.TotalLootValue = 0;
    }

    @AfterEach
    void tearDown() {
        ground.close();
        grandExchange.close();
        inventory.close();
        magic.close();
        antiban.close();
        microbot.close();
        TzhaarVenatorBowScript.TotalLootValue = 0;
    }

    private void given(boolean castSent, boolean spellSelected, boolean grabSent) {
        given(true, castSent, spellSelected, grabSent);
    }

    private void given(boolean castable, boolean castSent, boolean spellSelected, boolean grabSent) {
        magic.when(() -> Rs2Magic.canCast(Rs2Spells.TELEKINETIC_GRAB)).thenReturn(castable);
        magic.when(() -> Rs2Magic.cast(MagicAction.TELEKINETIC_GRAB)).thenReturn(castSent);
        when(client.isWidgetSelected()).thenReturn(spellSelected);
        ground.when(() -> Rs2GroundItem.interact(anyInt(), anyString(), anyInt())).thenReturn(grabSent);
    }

    @Test
    @Timeout(10)
    void telegrabLootCastsTheSpellOnTheItemInsteadOfTakingIt() {
        given(true, true, true);

        new TzhaarVenatorBowScript().Loot(config);

        ground.verify(() -> Rs2GroundItem.interact(OBSIDIAN_CAPE, "Cast", 10));
        ground.verify(() -> Rs2GroundItem.interact(any(RS2Item.class)), never());
        assertEquals(100, TzhaarVenatorBowScript.TotalLootValue);
    }

    @Test
    @Timeout(10)
    void telegrabLootSendsNothingWhenTheSpellIsNotSelected() {
        given(true, false, true);

        new TzhaarVenatorBowScript().Loot(config);

        ground.verify(() -> Rs2GroundItem.interact(anyInt(), anyString(), anyInt()), never());
        ground.verify(() -> Rs2GroundItem.interact(any(RS2Item.class)), never());
        microbot.verify(() -> Microbot.log(anyString()), never());
    }

    @Test
    @Timeout(10)
    void telegrabLootDoesNotCountLootWhenTheGrabIsNotSent() {
        given(true, true, false);

        new TzhaarVenatorBowScript().Loot(config);

        assertEquals(0, TzhaarVenatorBowScript.TotalLootValue);
    }

    @Test
    @Timeout(10)
    void uncastableSpellIsReportedOnceAndNotRetriedUntilTheNextBankTrip() {
        given(false, true, true, true);
        TzhaarVenatorBowScript script = new TzhaarVenatorBowScript();

        script.Loot(config);
        script.Loot(config);
        script.Loot(config);

        magic.verify(() -> Rs2Magic.canCast(Rs2Spells.TELEKINETIC_GRAB), times(1));
        magic.verify(() -> Rs2Magic.cast(any(MagicAction.class)), never());
        microbot.verify(() -> Microbot.log(anyString()), times(1));
        ground.verify(() -> Rs2GroundItem.interact(anyInt(), anyString(), anyInt()), never());
        ground.verify(() -> Rs2GroundItem.interact(any(RS2Item.class)), never());
    }

    @Test
    @Timeout(10)
    void failedCastWithRunesIsRetriedOnTheNextPass() {
        given(true, false, true, true);
        TzhaarVenatorBowScript script = new TzhaarVenatorBowScript();

        script.Loot(config);
        script.Loot(config);

        magic.verify(() -> Rs2Magic.cast(MagicAction.TELEKINETIC_GRAB), times(2));
        microbot.verify(() -> Microbot.log(anyString()), never());
        ground.verify(() -> Rs2GroundItem.interact(anyInt(), anyString(), anyInt()), never());
    }
}
