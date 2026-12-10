package net.runelite.client.plugins.microbot.mixology;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.event.Level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class MixologyLabWalkTest {

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Walker> walker;
    private MixologyScript script;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        walker = mockStatic(Rs2Walker.class);
        script = spy(new MixologyScript());
        doNothing().when(script).shutdown();
    }

    @AfterEach
    void tearDown() {
        walker.close();
        microbot.close();
    }

    private void walkToLab(WalkerState state) {
        script.handleLabWalk(state, MixologyScript.LAB_UNREACHABLE, MixologyScript.LAB_UNREACHABLE_ADVICE);
    }

    @Test
    void stopsThePluginAfterRepeatedUnreachableWalks() {
        for (int i = 1; i < MixologyScript.MAX_UNREACHABLE_WALKS; i++) {
            walkToLab(WalkerState.UNREACHABLE);
        }
        verify(script, never()).shutdown();
        microbot.verify(() -> Microbot.stopPlugin(MixologyPlugin.class), never());

        walkToLab(WalkerState.UNREACHABLE);

        verify(script, times(1)).shutdown();
        microbot.verify(() -> Microbot.stopPlugin(MixologyPlugin.class), times(1));
        microbot.verify(() -> Microbot.log(anyString(), any(Level.class)), times(1));
    }

    @Test
    void stopMessageIncludesTheWalkerReasonAsAWarning() {
        String reason = "Can't reach 1395, 9322: the route needs a teleport that is turned off.";
        walker.when(Rs2Walker::getLastUnreachableReason).thenReturn(reason);

        for (int i = 0; i < MixologyScript.MAX_UNREACHABLE_WALKS; i++) {
            walkToLab(WalkerState.UNREACHABLE);
        }

        String expected = MixologyScript.LAB_UNREACHABLE + " " + reason + " " + MixologyScript.LAB_UNREACHABLE_ADVICE;
        microbot.verify(() -> Microbot.log(expected, Level.WARN), times(1));
    }

    @Test
    void stopMessageWithoutAWalkerReasonKeepsTheAdvice() {
        for (int i = 0; i < MixologyScript.MAX_UNREACHABLE_WALKS; i++) {
            script.handleLabWalk(WalkerState.UNREACHABLE, MixologyScript.BANK_UNREACHABLE, MixologyScript.BANK_UNREACHABLE_ADVICE);
        }

        String expected = MixologyScript.BANK_UNREACHABLE + " " + MixologyScript.BANK_UNREACHABLE_ADVICE;
        microbot.verify(() -> Microbot.log(expected, Level.WARN), times(1));
    }

    @Test
    void reachableWalkResetsTheUnreachableCount() {
        for (int i = 1; i < MixologyScript.MAX_UNREACHABLE_WALKS; i++) {
            walkToLab(WalkerState.UNREACHABLE);
        }
        walkToLab(WalkerState.MOVING);
        assertEquals(0, script.unreachableWalks);

        walkToLab(WalkerState.UNREACHABLE);

        verify(script, never()).shutdown();
        microbot.verify(() -> Microbot.stopPlugin(MixologyPlugin.class), never());
    }

    @Test
    void arrivedWalkNeverStopsTheScript() {
        for (int i = 0; i < MixologyScript.MAX_UNREACHABLE_WALKS * 2; i++) {
            walkToLab(WalkerState.ARRIVED);
        }
        verify(script, never()).shutdown();
        microbot.verify(() -> Microbot.stopPlugin(MixologyPlugin.class), never());
    }
}
