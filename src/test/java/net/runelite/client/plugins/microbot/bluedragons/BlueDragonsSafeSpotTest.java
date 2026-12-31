package net.runelite.client.plugins.microbot.bluedragons;

import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class BlueDragonsSafeSpotTest {

    private MockedStatic<Microbot> microbot;
    private Client client;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        client = mock(Client.class);
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.invoke(any(Supplier.class)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get());
        microbot = mockStatic(Microbot.class);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
    }

    @AfterEach
    void tearDown() {
        microbot.close();
    }

    @Test
    void notAtSafeSpotWhenThereIsNoLocalPlayer() throws Exception {
        when(client.getLocalPlayer()).thenReturn(null);

        assertFalse(isPlayerAtSafeSpot());
    }

    @Test
    void atSafeSpotOnlyOnTheExactTile() throws Exception {
        Player player = mock(Player.class);
        when(client.getLocalPlayer()).thenReturn(player);

        when(player.getWorldLocation()).thenReturn(new WorldPoint(2918, 9781, 0));
        assertTrue(isPlayerAtSafeSpot());

        when(player.getWorldLocation()).thenReturn(new WorldPoint(2919, 9781, 0));
        assertFalse(isPlayerAtSafeSpot());
    }

    private boolean isPlayerAtSafeSpot() throws Exception {
        Method method = BlueDragonsScript.class.getDeclaredMethod("isPlayerAtSafeSpot");
        method.setAccessible(true);
        return (boolean) method.invoke(new BlueDragonsScript());
    }
}
