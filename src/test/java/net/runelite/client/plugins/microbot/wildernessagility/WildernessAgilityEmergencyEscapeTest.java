package net.runelite.client.plugins.microbot.wildernessagility;

import net.runelite.api.Client;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

class WildernessAgilityEmergencyEscapeTest {

    private static final WorldPoint GATE_TILE = new WorldPoint(2998, 3931, 0);
    private static final WorldPoint MAGE_BANK_TILE = new WorldPoint(2534, 4712, 0);
    private static final int PHOENIX_NECKLACE = 11090;
    private static final int LOOTING_BAG_CLOSED = 11941;
    private static final int LOOTING_BAG_OPEN = 22586;
    private static final int ANTIDOTE_PLUS_PLUS_4 = 5952;
    private static final int SARADOMIN_BREW_4 = 6685;
    private static final int SUPER_RESTORE_4 = 3024;
    private static final int RUNE_KITESHIELD = 1201;
    private static final int RUNE_KITESHIELD_NOTED = 1202;
    private static final int BLIGHTED_ANGLERFISH = 24592;
    private static final int BLIGHTED_SUPER_RESTORE_4 = 24598;

    @Test
    void nullPlayerLocationSkipsRockStep() throws Exception {
        WildernessAgilityScript script = escapingScript();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(null);

            assertDoesNotThrow(script::handleEmergencyEscape);

            walker.verifyNoInteractions();
        }

        assertFalse((boolean) get(script, "hasClimbedRocks"));
        assertEquals(0L, (long) get(script, "escapeStep2StartTime"));
    }

    @Test
    void playerAtGateCompletesRockStep() throws Exception {
        WildernessAgilityScript script = escapingScript();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(GATE_TILE);

            assertDoesNotThrow(script::handleEmergencyEscape);

            walker.verifyNoInteractions();
        }

        assertTrue((boolean) get(script, "hasClimbedRocks"));
    }

    @Test
    void escapeFromMageBankSkipsCourseAndStopsAfterLogout() throws Exception {
        WildernessAgilityScript script = escapingScript();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(MAGE_BANK_TILE);
            microbot.when(Microbot::isLoggedIn).thenReturn(false);

            assertDoesNotThrow(script::handleEmergencyEscape);

            walker.verify(() -> Rs2Walker.walkTo(GATE_TILE, 4), never());
            walker.verify(() -> Rs2Walker.walkTo(MAGE_BANK_TILE, 20));
            microbot.verify(() -> Microbot.stopPlugin(nullable(Plugin.class)));
        }

        assertFalse((boolean) get(script, "emergencyEscapeTriggered"));
    }

    @Test
    void escapeTimeoutLogsOutAndStops() throws Exception {
        WildernessAgilityScript script = escapingScript();
        set(script, "emergencyEscapeStartTime", System.currentTimeMillis() - 181000L);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            microbot.when(Microbot::isLoggedIn).thenReturn(false);

            assertDoesNotThrow(script::handleEmergencyEscape);

            player.verify(Rs2Player::logout);
            walker.verifyNoInteractions();
            microbot.verify(() -> Microbot.stopPlugin(nullable(Plugin.class)));
        }

        assertFalse((boolean) get(script, "emergencyEscapeTriggered"));
    }

    @Test
    void escapeTimeoutKeepsRetryingWhileStillLoggedIn() throws Exception {
        WildernessAgilityScript script = escapingScript();
        set(script, "emergencyEscapeStartTime", System.currentTimeMillis() - 181000L);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            microbot.when(Microbot::isLoggedIn).thenReturn(true);

            assertDoesNotThrow(script::handleEmergencyEscape);

            player.verify(Rs2Player::logout);
            microbot.verify(() -> Microbot.stopPlugin(nullable(Plugin.class)), never());
        }

        assertTrue((boolean) get(script, "emergencyEscapeTriggered"));
    }

    @Test
    void escapeTimeoutRetryShowsStatusWithoutLogging() throws Exception {
        WildernessAgilityScript script = escapingScript();
        set(script, "emergencyEscapeStartTime", System.currentTimeMillis() - 181000L);
        set(script, "escapeTimedOut", true);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            microbot.when(Microbot::isLoggedIn).thenReturn(true);

            assertDoesNotThrow(script::handleEmergencyEscape);

            player.verify(Rs2Player::logout);
            microbot.verify(() -> Microbot.log(anyString()), never());
            assertEquals("Escape timed out: logging out as soon as you are out of combat", Microbot.status);
        }

        assertTrue((boolean) get(script, "escapeTimedOut"));
    }

    @Test
    void fallbackDropOnlyDropsDispenserLoot() {
        assertTrue(WildernessAgilityScript.isDroppableLoot(RUNE_KITESHIELD_NOTED, RUNE_KITESHIELD));
        assertTrue(WildernessAgilityScript.isDroppableLoot(RUNE_KITESHIELD, RUNE_KITESHIELD));
        assertFalse(WildernessAgilityScript.isDroppableLoot(PHOENIX_NECKLACE, PHOENIX_NECKLACE));
        assertFalse(WildernessAgilityScript.isDroppableLoot(LOOTING_BAG_CLOSED, LOOTING_BAG_CLOSED));
        assertFalse(WildernessAgilityScript.isDroppableLoot(LOOTING_BAG_OPEN, LOOTING_BAG_OPEN));
        assertFalse(WildernessAgilityScript.isDroppableLoot(ANTIDOTE_PLUS_PLUS_4, ANTIDOTE_PLUS_PLUS_4));
        assertFalse(WildernessAgilityScript.isDroppableLoot(SARADOMIN_BREW_4, SARADOMIN_BREW_4));
        assertFalse(WildernessAgilityScript.isDroppableLoot(SUPER_RESTORE_4, SUPER_RESTORE_4));
        assertFalse(WildernessAgilityScript.isDroppableLoot(BLIGHTED_ANGLERFISH, BLIGHTED_ANGLERFISH));
        assertFalse(WildernessAgilityScript.isDroppableLoot(BLIGHTED_SUPER_RESTORE_4, BLIGHTED_SUPER_RESTORE_4));
    }

    private static WildernessAgilityScript escapingScript() throws Exception {
        WildernessAgilityScript script = new WildernessAgilityScript();
        set(script, "emergencyEscapeTriggered", true);
        set(script, "emergencyEscapeStartTime", System.currentTimeMillis());
        set(script, "hasEquippedPhoenixNecklace", true);
        return script;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = WildernessAgilityScript.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = WildernessAgilityScript.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
