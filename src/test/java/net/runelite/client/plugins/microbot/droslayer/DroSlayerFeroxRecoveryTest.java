package net.runelite.client.plugins.microbot.droslayer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.stream.Stream;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

public class DroSlayerFeroxRecoveryTest {
    private static final WorldPoint FEROX_POOL = new WorldPoint(3128, 3637, 0);

    @Test public void missingPlayerLocationAfterRestoreCheckSkipsTheTick() throws Exception {
        DroSlayerConfig config = mock(DroSlayerConfig.class);
        DroSlayerScript script = script(config);
        try (var bank = mockStatic(Rs2Bank.class); var inventory = mockStatic(Rs2Inventory.class);
             var equipment = mockStatic(Rs2Equipment.class); var player = mockStatic(Rs2Player.class);
             var runtime = mockStatic(DroSlayerRuntime.class); var dro = mockStatic(Microbot.class)) {
            stubWorld(inventory, dro);
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3150, 3620, 0), (WorldPoint) null);
            assertDoesNotThrow(() -> call(script, "handleFeroxRecovery"));
            runtime.verify(() -> DroSlayerRuntime.walkFull(any(), any(), anyInt()), never());
            dro.verify(Microbot::getRs2TileObjectCache, never());
        }
    }

    @Test public void distantPlayerInsideFeroxStillWalksToThePool() throws Exception {
        DroSlayerConfig config = mock(DroSlayerConfig.class);
        DroSlayerScript script = script(config);
        try (var bank = mockStatic(Rs2Bank.class); var inventory = mockStatic(Rs2Inventory.class);
             var equipment = mockStatic(Rs2Equipment.class); var player = mockStatic(Rs2Player.class);
             var runtime = mockStatic(DroSlayerRuntime.class); var dro = mockStatic(Microbot.class)) {
            stubWorld(inventory, dro);
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3150, 3620, 0));
            call(script, "handleFeroxRecovery");
            runtime.verify(() -> DroSlayerRuntime.walkFull(config, FEROX_POOL, 1));
            dro.verify(Microbot::getRs2TileObjectCache, never());
        }
    }

    private static DroSlayerScript script(DroSlayerConfig config) throws Exception {
        when(config.selectedProtectionPrayer()).thenReturn(DroSlayerPrayer.NONE);
        DroSlayerScript script = new DroSlayerScript();
        Field field = DroSlayerScript.class.getDeclaredField("config");
        field.setAccessible(true);
        field.set(script, config);
        return script;
    }

    private static void stubWorld(org.mockito.MockedStatic<Rs2Inventory> inventory, org.mockito.MockedStatic<Microbot> dro) {
        inventory.when(Rs2Inventory::items).thenAnswer(call -> Stream.empty());
        ClientThread thread = mock(ClientThread.class);
        when(thread.runOnClientThreadOptional(any())).thenReturn(Optional.of(false));
        dro.when(Microbot::getClientThread).thenReturn(thread);
    }

    private static Object call(Object target, String name) throws Exception {
        Method method = DroSlayerScript.class.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }
}
