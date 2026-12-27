package net.runelite.client.plugins.microbot.aiofighter.combat;

import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterPlugin;
import net.runelite.client.plugins.microbot.aiofighter.enums.State;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class SlayerScriptBankingStateTest {

    private final AtomicReference<State> state = new AtomicReference<>();
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Slayer> slayer;
    private SlayerScript script;

    @BeforeEach
    void setUp() {
        ConfigManager configManager = mock(ConfigManager.class);
        when(configManager.getConfiguration(AIOFighterConfig.GROUP, "state", State.class))
                .thenAnswer(invocation -> state.get());
        doAnswer(invocation -> {
            state.set(invocation.getArgument(2));
            return null;
        }).when(configManager).setConfiguration(eq(AIOFighterConfig.GROUP), eq("state"), any(State.class));
        microbot = mockStatic(Microbot.class);
        microbot.when(Microbot::getConfigManager).thenReturn(configManager);
        slayer = mockStatic(Rs2Slayer.class);
        slayer.when(Rs2Slayer::hasSlayerTask).thenReturn(false);
        script = new SlayerScript();
        script.config = mock(AIOFighterConfig.class);
    }

    @AfterEach
    void tearDown() {
        slayer.close();
        microbot.close();
    }

    @Test
    void finishedTaskDoesNotInterruptBankTrip() {
        state.set(State.BANKING);
        script.handleSlayerTask();
        assertEquals(State.BANKING, state.get());
        slayer.verify(() -> Rs2Slayer.walkToSlayerMaster(any()), never());
    }

    @Test
    void getsNewTaskOnceBankTripIsOver() {
        state.set(State.BANKING);
        script.handleSlayerTask();
        AIOFighterPlugin.setState(State.IDLE);
        script.handleSlayerTask();
        assertEquals(State.GETTING_TASK, state.get());
        slayer.verify(() -> Rs2Slayer.walkToSlayerMaster(any()));
    }
}
