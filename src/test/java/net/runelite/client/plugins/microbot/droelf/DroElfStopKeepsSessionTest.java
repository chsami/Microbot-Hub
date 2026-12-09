package net.runelite.client.plugins.microbot.droelf;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;

class DroElfStopKeepsSessionTest
{
    @Test void stopLeavesLockedBankElfAndAnchorForAnInFlightTick() throws Exception
    {
        DroElfScript script = new DroElfScript(mock(DroElfConfig.class));
        WorldPoint anchor = new WorldPoint(3240, 6100, 0);
        set(script, "lockedElfName", "Goreu");
        set(script, "elfAnchor", anchor);
        set(script, "lockedBank", BankLocation.PRIFDDINAS_NORTH);

        script.shutdown();

        assertEquals("Goreu", script.getLockedElfDisplay());
        assertEquals(BankLocation.PRIFDDINAS_NORTH.name(), script.getLockedBankDisplay());
        assertEquals(anchor, get(script, "elfAnchor"));
    }

    @Test void stopKeepsTheStoppedStatus() throws Exception
    {
        DroElfScript script = new DroElfScript(mock(DroElfConfig.class));
        set(script, "status", "Stopped: Out of supplies in the bank: Cosmic rune.");

        script.shutdown();

        assertNotNull(script.getStatus());
        assertEquals("Stopped: Out of supplies in the bank: Cosmic rune.", script.getStatus());
    }

    private static void set(DroElfScript script, String name, Object value) throws Exception
    {
        Field field = DroElfScript.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(script, value);
    }

    private static Object get(DroElfScript script, String name) throws Exception
    {
        Field field = DroElfScript.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(script);
    }
}
