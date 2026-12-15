package net.runelite.client.plugins.microbot.droelf;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class DroElfSessionStartGuardTest
{
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Rs2Bank> bank;

    @BeforeEach
    void setUp()
    {
        microbot = mockStatic(Microbot.class);
        player = mockStatic(Rs2Player.class);
        bank = mockStatic(Rs2Bank.class);

        Rs2NpcModel elf = mock(Rs2NpcModel.class);
        when(elf.getWorldLocation()).thenReturn(new WorldPoint(3240, 6100, 0));
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
        when(cache.query()).thenReturn(query);
        when(query.where(any())).thenReturn(query);
        when(query.toListOnClientThread()).thenReturn(List.of(elf));

        microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any())).thenAnswer(invocation -> Optional.of("Goreu"));
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
    }

    @AfterEach
    void tearDown()
    {
        bank.close();
        player.close();
        microbot.close();
    }

    @Test void startingWithoutAPlayerLocationLeavesTheSessionUnlocked() throws Exception
    {
        player.when(Rs2Player::getWorldLocation).thenReturn(null);
        DroElfScript script = newScript();

        invoke(script, "initializeSession");

        assertEquals("Not locked", script.getLockedElfDisplay());
        assertEquals("Not locked", script.getLockedBankDisplay());
        assertEquals("Waiting for player location", script.getStatus());
    }

    @Test void bankingAfterStopEndsTheTickWithoutTouchingTheBank() throws Exception
    {
        DroElfScript script = newScript();

        invoke(script, "bankAndRestock");

        bank.verifyNoInteractions();
    }

    private static DroElfScript newScript() throws Exception
    {
        DroElfScript script = new DroElfScript(mock(DroElfConfig.class));
        Field executor = Script.class.getDeclaredField("scheduledExecutorService");
        executor.setAccessible(true);
        ((ScheduledExecutorService) executor.get(script)).shutdownNow();
        return script;
    }

    private static void invoke(DroElfScript script, String name) throws Exception
    {
        Method method = DroElfScript.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(script);
    }
}
