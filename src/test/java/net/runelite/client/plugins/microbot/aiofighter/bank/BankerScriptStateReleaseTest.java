package net.runelite.client.plugins.microbot.aiofighter.bank;

import net.runelite.client.plugins.microbot.aiofighter.enums.State;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class BankerScriptStateReleaseTest {

    @Test
    void staleWalkingStateIsReleasedToIdle() {
        assertTrue(BankerScript.canReleaseToIdle(State.WALKING));
    }

    @Test
    void bankingStateIsReleasedToIdle() {
        assertTrue(BankerScript.canReleaseToIdle(State.BANKING));
    }

    @Test
    void otherStatesAreLeftAlone() {
        for (State state : State.values()) {
            if (state != State.BANKING && state != State.WALKING) {
                assertFalse(BankerScript.canReleaseToIdle(state));
            }
        }
        assertFalse(BankerScript.canReleaseToIdle(null));
    }
}
