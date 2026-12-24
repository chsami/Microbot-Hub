package net.runelite.client.plugins.microbot.moonsofperil;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.moonsofperil.enums.State;
import net.runelite.client.plugins.microbot.moonsofperil.handlers.BaseHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class MoonsOfPerilScriptTest {
    private final BaseHandler resupply = mock(BaseHandler.class);
    private final BaseHandler blueMoon = mock(BaseHandler.class);
    private MoonsOfPerilScript script;

    @BeforeEach
    void setUp() {
        script = new MoonsOfPerilScript(mock(MoonsOfPerilConfig.class));
        script.handlers.put(State.RESUPPLY, resupply);
        script.handlers.put(State.BLUE_MOON, blueMoon);
    }

    private State nextState() {
        script.state = script.determineState();
        return script.state;
    }

    private void assertResuppliesUntilTheLimit() {
        for (int i = 0; i < MoonsOfPerilScript.MAX_RESUPPLY_ATTEMPTS; i++) {
            assertEquals(State.RESUPPLY, nextState());
        }
    }

    @Test
    void retriesAFailedResupplyThenGoesToTheBoss() {
        when(resupply.validate()).thenReturn(true);
        when(blueMoon.validate()).thenReturn(true);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            assertResuppliesUntilTheLimit();
            assertEquals(State.BLUE_MOON, nextState());
            microbot.verify(() -> Microbot.log(contains("below the configured minimums")));
            assertResuppliesUntilTheLimit();
        }
    }

    @Test
    void sufficientSuppliesResetTheResupplyLimit() {
        when(resupply.validate()).thenReturn(true);
        assertEquals(State.RESUPPLY, nextState());
        assertEquals(State.RESUPPLY, nextState());

        when(resupply.validate()).thenReturn(false);
        assertEquals(State.IDLE, nextState());

        when(resupply.validate()).thenReturn(true);
        assertResuppliesUntilTheLimit();
    }

    @Test
    void staysIdleAfterTheLimitWhenNoBossIsAvailable() {
        when(resupply.validate()).thenReturn(true);
        assertResuppliesUntilTheLimit();

        assertEquals(State.IDLE, nextState());
        assertEquals(State.IDLE, nextState());
    }
}
