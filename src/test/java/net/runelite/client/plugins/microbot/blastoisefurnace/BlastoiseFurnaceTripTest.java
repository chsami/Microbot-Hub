package net.runelite.client.plugins.microbot.blastoisefurnace;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.blastoisefurnace.enums.Bars;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.atomic.AtomicInteger;

import static net.runelite.api.gameval.ObjectID.BLAST_FURNACE_CONVEYER_BELT_CLICKABLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BlastoiseFurnaceTripTest {

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Bank> bank;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Rs2Dialogue> dialogue;
    private MockedStatic<Rs2Widget> widget;
    private MockedStatic<Rs2Walker> walker;
    private MockedStatic<Global> global;
    private Rs2TileObjectQueryable query;
    private final AtomicInteger ore = new AtomicInteger();
    private final AtomicInteger coal = new AtomicInteger();
    private boolean beltAccepts = true;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        inventory = mockStatic(Rs2Inventory.class);
        bank = mockStatic(Rs2Bank.class);
        player = mockStatic(Rs2Player.class);
        dialogue = mockStatic(Rs2Dialogue.class);
        widget = mockStatic(Rs2Widget.class);
        walker = mockStatic(Rs2Walker.class);
        global = mockStatic(Global.class);

        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        query = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        when(cache.query()).thenReturn(query);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);

        when(query.interact(BLAST_FURNACE_CONVEYER_BELT_CLICKABLE, "Put-ore-on")).thenAnswer(invocation -> {
            if (beltAccepts) {
                ore.set(0);
                coal.set(0);
            }
            return true;
        });
        inventory.when(() -> Rs2Inventory.count("ore")).thenAnswer(invocation -> ore.get());
        inventory.when(() -> Rs2Inventory.count("coal")).thenAnswer(invocation -> coal.get());
    }

    @AfterEach
    void tearDown() {
        global.close();
        walker.close();
        widget.close();
        dialogue.close();
        player.close();
        bank.close();
        inventory.close();
        microbot.close();
    }

    @Test
    void primaryOnlyTripPutsTheOreOnTheBeltBeforeWalkingToTheDispenser() {
        ore.set(27);
        inventory.when(() -> Rs2Inventory.hasItem(ItemID.RUNITE_ORE)).thenReturn(true);

        script(Bars.RUNITE_BAR).retrievePrimary();

        bank.verify(Rs2Bank::closeBank, times(1));
        verify(query, times(1)).interact(BLAST_FURNACE_CONVEYER_BELT_CLICKABLE, "Put-ore-on");
        assertEquals(0, ore.get());
        walker.verify(() -> Rs2Walker.walkFastCanvas(any(WorldPoint.class)), times(1));
    }

    @Test
    void primaryOnlyTripStaysForTheNextTryWhenTheBeltRejectsTheOre() {
        ore.set(27);
        beltAccepts = false;
        inventory.when(() -> Rs2Inventory.hasItem(ItemID.RUNITE_ORE)).thenReturn(true);

        script(Bars.RUNITE_BAR).retrievePrimary();

        verify(query, times(1)).interact(BLAST_FURNACE_CONVEYER_BELT_CLICKABLE, "Put-ore-on");
        assertEquals(27, ore.get());
        walker.verify(() -> Rs2Walker.walkFastCanvas(any(WorldPoint.class)), never());
    }

    @Test
    void primaryOnlyTripWithdrawsTheOreFirst() {
        script(Bars.RUNITE_BAR).retrievePrimary();

        bank.verify(() -> Rs2Bank.withdrawAll(ItemID.RUNITE_ORE), times(1));
        verify(query, never()).interact(BLAST_FURNACE_CONVEYER_BELT_CLICKABLE, "Put-ore-on");
    }

    @Test
    void hybridWithdrawsCoalInsteadOfGoldOnceTheGoldOreRunsOut() {
        script(Bars.HYBRID_MITHRIL_BAR).retrieveCoalAndGold();

        bank.verify(() -> Rs2Bank.withdrawAll(ItemID.COAL), times(1));
        bank.verify(() -> Rs2Bank.withdrawAll(ItemID.GOLD_ORE), never());
    }

    @Test
    void hybridPutsCoalOnTheBeltOnceTheGoldOreRunsOut() {
        coal.set(27);
        inventory.when(() -> Rs2Inventory.hasItem(ItemID.COAL)).thenReturn(true);
        inventory.when(() -> Rs2Inventory.interact(BlastoiseFurnaceScript.COAL_BAGS, "Fill")).thenReturn(true);

        script(Bars.HYBRID_RUNITE_BAR).retrieveCoalAndGold();

        inventory.verify(() -> Rs2Inventory.interact(BlastoiseFurnaceScript.COAL_BAGS, "Fill"), times(1));
        verify(query, times(1)).interact(BLAST_FURNACE_CONVEYER_BELT_CLICKABLE, "Put-ore-on");
        assertEquals(0, coal.get());
        bank.verify(() -> Rs2Bank.withdrawAll(anyInt()), never());
    }

    @Test
    void hybridStillWithdrawsGoldWhileItIsInTheBank() {
        bank.when(() -> Rs2Bank.hasItem(ItemID.GOLD_ORE)).thenReturn(true);

        script(Bars.HYBRID_ADAMANTITE_BAR).retrieveCoalAndGold();

        bank.verify(() -> Rs2Bank.withdrawAll(ItemID.GOLD_ORE), times(1));
        bank.verify(() -> Rs2Bank.withdrawAll(ItemID.COAL), never());
    }

    private static BlastoiseFurnaceScript script(Bars bar) {
        BlastoiseFurnaceConfig config = mock(BlastoiseFurnaceConfig.class);
        when(config.getBars()).thenReturn(bar);
        return new BlastoiseFurnaceScript(null, config);
    }
}
