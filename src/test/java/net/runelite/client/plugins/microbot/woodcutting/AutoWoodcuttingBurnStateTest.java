package net.runelite.client.plugins.microbot.woodcutting;

import net.runelite.client.plugins.microbot.woodcutting.enums.WoodcuttingScriptState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AutoWoodcuttingBurnStateTest {

    private static AutoWoodcuttingScript script() {
        AutoWoodcuttingScript script = mock(AutoWoodcuttingScript.class, CALLS_REAL_METHODS);
        script.woodcuttingScriptState = WoodcuttingScriptState.RESETTING;
        return script;
    }

    private static AutoWoodcuttingConfig config(boolean firemakeOnly) {
        AutoWoodcuttingConfig config = mock(AutoWoodcuttingConfig.class);
        when(config.firemakeOnly()).thenReturn(firemakeOnly);
        return config;
    }

    @Test
    void keepsBurningWhileLogsRemainWithoutFiremakeOnly() {
        assertEquals(WoodcuttingScriptState.RESETTING, script().stateAfterBurning(config(false), true));
    }

    @Test
    void keepsBurningWhileLogsRemainWithFiremakeOnly() {
        assertEquals(WoodcuttingScriptState.RESETTING, script().stateAfterBurning(config(true), true));
    }

    @Test
    void returnsToCuttingOnceLogsAreBurnedWithoutFiremakeOnly() {
        assertEquals(WoodcuttingScriptState.WOODCUTTING, script().stateAfterBurning(config(false), false));
    }

    @Test
    void fetchesMoreLogsOnceLogsAreBurnedWithFiremakeOnly() {
        assertEquals(WoodcuttingScriptState.FIREMAKING, script().stateAfterBurning(config(true), false));
    }
}
