package net.runelite.client.plugins.microbot.gildedaltar;

import net.runelite.api.Client;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.function.BooleanSupplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GildedAltarUnnoteTest {

    private static final int UNNOTE_DIALOG = 14352385;
    private static final WorldPoint PHIALS_LOCATION = new WorldPoint(2949, 3213, 0);

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Walker> walker;
    private MockedStatic<Rs2Widget> widget;
    private ClientThread clientThread;
    private Rs2NpcQueryable query;
    private Rs2NpcModel phials;

    @BeforeEach
    void setUp() {
        Client client = mock(Client.class);
        clientThread = mock(ClientThread.class);
        query = mock(Rs2NpcQueryable.class);
        Rs2NpcCache npcCache = mock(Rs2NpcCache.class);
        phials = mock(Rs2NpcModel.class);
        when(npcCache.query()).thenReturn(query);
        when(query.withName("Phials")).thenReturn(query);
        when(query.nearestOnClientThread()).thenReturn(phials);
        when(phials.getWorldLocation()).thenReturn(PHIALS_LOCATION);

        microbot = mockStatic(Microbot.class);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        microbot.when(Microbot::getRs2NpcCache).thenReturn(npcCache);

        inventory = mockStatic(Rs2Inventory.class);
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);
        walker = mockStatic(Rs2Walker.class);
        widget = mockStatic(Rs2Widget.class);
        widget.when(() -> Rs2Widget.isWidgetVisible(UNNOTE_DIALOG)).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        widget.close();
        walker.close();
        inventory.close();
        microbot.close();
    }

    @Test
    void failedClickOnPhialsWalksToHimInsteadOfRequeuingOnClientThread() {
        when(phials.click("Use")).thenReturn(false);

        new GildedAltarScript().unnoteBones();

        verify(phials).click("Use");
        walker.verify(() -> Rs2Walker.walkTo(PHIALS_LOCATION, 1));
        verify(clientThread, never()).invoke(any(BooleanSupplier.class));
    }

    @Test
    void successfulClickOnPhialsDoesNotWalk() {
        when(phials.click("Use")).thenReturn(true);

        new GildedAltarScript().unnoteBones();

        verify(phials).click("Use");
        walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt()), never());
        widget.verify(() -> Rs2Widget.isWidgetVisible(UNNOTE_DIALOG));
        verify(clientThread, never()).invoke(any(BooleanSupplier.class));
    }

    @Test
    void missingPhialsNeitherClicksNorWalks() {
        when(query.nearestOnClientThread()).thenReturn(null);

        new GildedAltarScript().unnoteBones();

        walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt()), never());
        verify(clientThread, never()).invoke(any(BooleanSupplier.class));
    }
}
