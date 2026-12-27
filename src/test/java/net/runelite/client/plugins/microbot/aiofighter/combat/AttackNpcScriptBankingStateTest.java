package net.runelite.client.plugins.microbot.aiofighter.combat;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterPlugin;
import net.runelite.client.plugins.microbot.aiofighter.enums.State;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public final class AttackNpcScriptBankingStateTest {

    private static final WorldPoint CENTER = new WorldPoint(2909, 9806, 0);

    private final AtomicReference<State> state = new AtomicReference<>();
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Walker> walker;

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
        walker = mockStatic(Rs2Walker.class);
    }

    @AfterEach
    void tearDown() {
        walker.close();
        microbot.close();
    }

    @Test
    void conditionalTransitionNeverReplacesBanking() {
        for (State next : State.values()) {
            state.set(State.BANKING);
            assertFalse(AIOFighterPlugin.setStateUnlessBanking(next));
            assertEquals(State.BANKING, state.get());
        }
    }

    @Test
    void conditionalTransitionAppliesFromEveryOtherState() {
        for (State current : State.values()) {
            if (current == State.BANKING) continue;
            state.set(current);
            assertTrue(AIOFighterPlugin.setStateUnlessBanking(State.COMBAT));
            assertEquals(State.COMBAT, state.get());
        }
        state.set(null);
        assertTrue(AIOFighterPlugin.setStateUnlessBanking(State.IDLE));
        assertEquals(State.IDLE, state.get());
    }

    @Test
    void bankerCanStillLeaveBanking() {
        state.set(State.BANKING);
        AIOFighterPlugin.setState(State.IDLE);
        assertEquals(State.IDLE, state.get());
    }

    @Test
    void centerWalkDoesNotStartWhileBanking() {
        state.set(State.BANKING);
        AttackNpcScript.walkToCenter(CENTER);
        walker.verifyNoInteractions();
        assertEquals(State.BANKING, state.get());
    }

    @Test
    void bankingStartedDuringCenterWalkSurvivesArrival() {
        state.set(State.IDLE);
        walker.when(() -> Rs2Walker.walkTo(CENTER, 0)).thenAnswer(invocation -> {
            assertEquals(State.WALKING, state.get());
            AIOFighterPlugin.setState(State.BANKING);
            return true;
        });
        AttackNpcScript.walkToCenter(CENTER);
        walker.verify(() -> Rs2Walker.walkTo(CENTER, 0));
        assertEquals(State.BANKING, state.get());
    }

    @Test
    void walkingIsReleasedWhenCenterWalkFails() {
        state.set(State.IDLE);
        walker.when(() -> Rs2Walker.walkTo(CENTER, 0)).thenReturn(false);
        AttackNpcScript.walkToCenter(CENTER);
        assertEquals(State.IDLE, state.get());
    }

    @Test
    void walkingIsReleasedWhenCenterWalkThrows() {
        state.set(State.IDLE);
        walker.when(() -> Rs2Walker.walkTo(CENTER, 0)).thenThrow(new IllegalStateException());
        assertThrows(IllegalStateException.class, () -> AttackNpcScript.walkToCenter(CENTER));
        assertEquals(State.IDLE, state.get());
    }
}
