package net.runelite.client.plugins.microbot.valetotems;

import net.runelite.client.plugins.microbot.valetotems.ValeTotemConfig.BowType;
import net.runelite.client.plugins.microbot.valetotems.ValeTotemConfig.LogType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class ValeTotemFletchingLevelTest {

    private static ValeTotemScript stoppableScript() {
        ValeTotemScript script = spy(new ValeTotemScript());
        doNothing().when(script).stopWithReason(anyString());
        return script;
    }

    @Test
    void requiredLevelsMatchEachLogAndBow() {
        int[][] expected = {{20, 25}, {35, 40}, {50, 55}, {65, 70}, {80, 85}};
        LogType[] logs = LogType.values();
        for (int i = 0; i < logs.length; i++) {
            assertEquals(expected[i][0], logs[i].getRequiredLevel(BowType.SHORTBOW), logs[i].name());
            assertEquals(expected[i][1], logs[i].getRequiredLevel(BowType.LONGBOW), logs[i].name());
        }
    }

    @Test
    void logTypeLabelShowsBothBowLevelsShort() {
        assertEquals("Willow Logs (35/40)", LogType.WILLOW.toString());
        assertEquals("Magic Logs (80/85)", LogType.MAGIC.toString());
    }

    @Test
    void willowLongbowBelowFortyStopsWithReasonNamingShortbowAndLog() {
        ValeTotemScript script = stoppableScript();

        assertFalse(script.checkFletchingLevel(37, LogType.WILLOW, BowType.LONGBOW));

        verify(script).stopWithReason("Vale Totems stopped: Willow longbows need Fletching 40, you have 37. "
                + "Set Bow Type to Shortbow or pick Oak Logs as Log Type, then start again.");
    }

    @Test
    void enoughLevelPassesWithoutStopping() {
        ValeTotemScript script = stoppableScript();

        assertTrue(script.checkFletchingLevel(40, LogType.WILLOW, BowType.LONGBOW));
        assertTrue(script.checkFletchingLevel(37, LogType.WILLOW, BowType.SHORTBOW));

        verify(script, never()).stopWithReason(anyString());
    }

    @Test
    void unknownLevelWaitsWithoutStopping() {
        ValeTotemScript script = stoppableScript();

        assertFalse(script.checkFletchingLevel(0, LogType.WILLOW, BowType.LONGBOW));

        verify(script, never()).stopWithReason(anyString());
    }

    @Test
    void changingBowTypeWhileRunningChecksAgain() {
        ValeTotemScript script = stoppableScript();
        doReturn(37).when(script).fletchingLevel();

        assertTrue(script.fletchingLevelFits(LogType.WILLOW, BowType.SHORTBOW));
        assertTrue(script.fletchingLevelFits(LogType.WILLOW, BowType.SHORTBOW));
        verify(script, never()).stopWithReason(anyString());

        assertFalse(script.fletchingLevelFits(LogType.WILLOW, BowType.LONGBOW));
        verify(script).stopWithReason(anyString());
    }

    @Test
    void reasonNamesHighestLogThatFits() {
        assertNull(ValeTotemScript.fletchingLevelStopReason(85, LogType.MAGIC, BowType.LONGBOW));
        assertTrue(ValeTotemScript.fletchingLevelStopReason(72, LogType.MAGIC, BowType.SHORTBOW)
                .contains("Pick Yew Logs or lower as Log Type, then"));
        assertTrue(ValeTotemScript.fletchingLevelStopReason(45, LogType.MAPLE, BowType.SHORTBOW)
                .contains("Pick Willow Logs or lower as Log Type, then"));
        assertTrue(ValeTotemScript.fletchingLevelStopReason(22, LogType.OAK, BowType.LONGBOW)
                .contains("Set Bow Type to Shortbow, then"));
        assertTrue(ValeTotemScript.fletchingLevelStopReason(22, LogType.WILLOW, BowType.LONGBOW)
                .contains("Set Bow Type to Shortbow and pick Oak Logs as Log Type, then"));
        assertTrue(ValeTotemScript.fletchingLevelStopReason(10, LogType.YEW, BowType.LONGBOW)
                .contains("Train Fletching to 70, then"));
    }
}
