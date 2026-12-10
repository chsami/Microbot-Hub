package net.runelite.client.plugins.microbot.mixology;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class MixologyLabWalkTest {

    private MockedStatic<Microbot> microbot;
    private MixologyScript script;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        script = spy(new MixologyScript());
        doNothing().when(script).shutdown();
    }

    @AfterEach
    void tearDown() {
        microbot.close();
    }

    @Test
    void stopsAfterRepeatedUnreachableWalks() {
        for (int i = 1; i < MixologyScript.MAX_UNREACHABLE_WALKS; i++) {
            script.handleLabWalk(WalkerState.UNREACHABLE);
        }
        verify(script, never()).shutdown();

        script.handleLabWalk(WalkerState.UNREACHABLE);

        verify(script, times(1)).shutdown();
        microbot.verify(() -> Microbot.log(anyString()), times(1));
    }

    @Test
    void reachableWalkResetsTheUnreachableCount() {
        for (int i = 1; i < MixologyScript.MAX_UNREACHABLE_WALKS; i++) {
            script.handleLabWalk(WalkerState.UNREACHABLE);
        }
        script.handleLabWalk(WalkerState.MOVING);
        assertEquals(0, script.unreachableWalks);

        script.handleLabWalk(WalkerState.UNREACHABLE);

        verify(script, never()).shutdown();
    }

    @Test
    void arrivedWalkNeverStopsTheScript() {
        for (int i = 0; i < MixologyScript.MAX_UNREACHABLE_WALKS * 2; i++) {
            script.handleLabWalk(WalkerState.ARRIVED);
        }
        verify(script, never()).shutdown();
    }
}
