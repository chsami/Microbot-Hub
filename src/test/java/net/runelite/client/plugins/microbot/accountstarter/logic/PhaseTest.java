package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PhaseTest {
    private static Phase of(boolean stopping, boolean finished, boolean settled, Decision.Kind k, boolean food,
                            boolean waiting, boolean recovering) {
        return Phase.of(stopping, finished, settled, k, food, waiting, recovering);
    }

    @Test
    void derivation() {
        assertEquals(Phase.STARTING, of(false, false, false, null, false, false, false));
        assertEquals(Phase.PLANNING, of(false, false, true, null, false, false, false));
        assertEquals(Phase.WAITING, of(false, false, true, null, false, true, false));
        assertEquals(Phase.RECOVERING, of(false, false, true, null, false, false, true));
        assertEquals(Phase.CLAIMING, of(false, false, true, Decision.Kind.CLAIM_AT_JON, false, false, false));
        assertEquals(Phase.CLAIMING, of(false, false, true, Decision.Kind.USE_LAMP, false, false, false));
        assertEquals(Phase.TRAINING, of(false, false, true, Decision.Kind.DO_TASK, false, false, false));
        assertEquals(Phase.RESTOCKING, of(false, false, true, Decision.Kind.DO_TASK, true, false, false));
        assertEquals(Phase.QUEST, of(false, false, true, Decision.Kind.DO_QUEST, false, false, false));
        assertEquals(Phase.STOPPED, of(true, false, true, Decision.Kind.DO_TASK, false, false, false));
        assertEquals(Phase.DONE, of(true, true, true, null, false, false, false));
    }
}
