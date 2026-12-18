package net.runelite.client.plugins.microbot.autofarmer;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class AutoFarmerSeedRestockBankTest {
    @Test
    public void closedBankThatCannotReopenSkipsRestockInsteadOfThrowing() throws Exception {
        AutoFarmerConfig config = mock(AutoFarmerConfig.class);
        when(config.buySeedsWhenEmpty()).thenReturn(true);
        AutoFarmerScript script = new AutoFarmerScript(mock(AutoFarmerPlugin.class), config);
        SeedRestocker restocker = mock(SeedRestocker.class);
        set(script, "seedRestocker", restocker);

        try (MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
             MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Camera> camera = mockStatic(Rs2Camera.class)) {
            bank.when(Rs2Bank::isOpen).thenReturn(false);
            microbot.when(Microbot::isLoggedIn).thenReturn(false);

            assertFalse(invoke(script));
        }
        verify(restocker, never()).restockWhenEmpty(any(), anyInt());
        assertEquals("Could not reach or open the bank to prepare supplies", get(script, "failureDetail"));
    }

    @Test
    public void yieldedEventDefersRestockToNextTick() throws Exception {
        AutoFarmerConfig config = mock(AutoFarmerConfig.class);
        when(config.buySeedsWhenEmpty()).thenReturn(true);
        AutoFarmerScript script = new AutoFarmerScript(mock(AutoFarmerPlugin.class), config);
        SeedRestocker restocker = mock(SeedRestocker.class);
        set(script, "seedRestocker", restocker);
        set(script, "eventYielded", true);

        try (MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class)) {
            bank.when(Rs2Bank::isOpen).thenReturn(true);
            assertFalse(invoke(script));
        }
        verify(restocker, never()).restockWhenEmpty(any(), anyInt());
    }

    @Test
    public void openBankRunsRestock() throws Exception {
        AutoFarmerConfig config = mock(AutoFarmerConfig.class);
        when(config.buySeedsWhenEmpty()).thenReturn(true);
        when(config.herbSeedType()).thenReturn(HerbSeedType.BEST);
        AutoFarmerScript script = new AutoFarmerScript(mock(AutoFarmerPlugin.class), config);
        SeedRestocker restocker = mock(SeedRestocker.class);
        set(script, "seedRestocker", restocker);
        Client client = mock(Client.class);
        when(client.getRealSkillLevel(Skill.FARMING)).thenReturn(62);

        try (MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
             MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            bank.when(Rs2Bank::isOpen).thenReturn(true);
            microbot.when(Microbot::getClient).thenReturn(client);

            assertTrue(invoke(script));
        }
        verify(restocker).restockWhenEmpty(HerbSeedType.BEST, 62);
    }

    @Test
    public void restockDisabledLeavesBankUntouched() throws Exception {
        AutoFarmerConfig config = mock(AutoFarmerConfig.class);
        when(config.buySeedsWhenEmpty()).thenReturn(false);
        AutoFarmerScript script = new AutoFarmerScript(mock(AutoFarmerPlugin.class), config);
        SeedRestocker restocker = mock(SeedRestocker.class);
        set(script, "seedRestocker", restocker);

        try (MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class)) {
            assertTrue(invoke(script));
            bank.verifyNoInteractions();
        }
        verify(restocker, never()).restockWhenEmpty(any(), anyInt());
    }

    private static boolean invoke(AutoFarmerScript script) throws Exception {
        Method method = AutoFarmerScript.class.getDeclaredMethod("restockSeedsIfEmpty");
        method.setAccessible(true);
        try {
            return (boolean) method.invoke(script);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            throw e;
        }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = AutoFarmerScript.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = AutoFarmerScript.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
