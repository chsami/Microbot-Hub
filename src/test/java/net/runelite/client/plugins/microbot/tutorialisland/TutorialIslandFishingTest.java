package net.runelite.client.plugins.microbot.tutorialisland;

import net.runelite.api.Client;
import net.runelite.api.NpcID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class TutorialIslandFishingTest {
    private String previousStatus;

    @BeforeEach
    void setUp() {
        previousStatus = Microbot.status;
    }

    @AfterEach
    void tearDown() {
        Microbot.status = previousStatus;
    }

    @Test
    void clicksTheNearestSpotAndWaitsForShrimps() {
        Rs2NpcModel spot = mock(Rs2NpcModel.class);
        when(spot.click("Net")).thenReturn(true);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            stubNearestSpot(microbot, spot);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            inventory.when(() -> Rs2Inventory.contains(false, "shrimps")).thenReturn(true);

            new TutorialIslandScript(null).fishShrimp();

            verify(spot).click("Net");
            inventory.verify(() -> Rs2Inventory.contains(false, "shrimps"), atLeastOnce());
        }
    }

    @Test
    void failedClickDoesNotWaitForShrimps() {
        Rs2NpcModel spot = mock(Rs2NpcModel.class);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            stubNearestSpot(microbot, spot);

            new TutorialIslandScript(null).fishShrimp();

            verify(spot).click("Net");
            assertEquals("Retrying the fishing spot", Microbot.status);
            inventory.verifyNoInteractions();
        }
    }

    @Test
    void missingSpotDoesNotWaitForShrimps() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            stubNearestSpot(microbot, null);

            new TutorialIslandScript(null).fishShrimp();

            assertEquals("Looking for a fishing spot", Microbot.status);
            inventory.verifyNoInteractions();
        }
    }

    private static void stubNearestSpot(MockedStatic<Microbot> microbot, Rs2NpcModel spot) {
        Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
        when(query.withId(NpcID.FISHING_SPOT_3317)).thenReturn(query);
        when(query.nearestOnClientThread()).thenReturn(spot);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(query);
        microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
    }
}
