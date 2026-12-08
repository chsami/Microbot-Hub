package net.runelite.client.plugins.microbot.accountstarter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome.Cause;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome.Kind;
import org.junit.jupiter.api.Test;

class OutcomeTest {
    private static void is(Outcome o, Kind kind, Cause cause, boolean replan) {
        assertEquals(kind, o.getKind(), o.toString());
        assertEquals(cause, o.getCause(), o.toString());
        assertEquals(replan, o.isReplan(), o.toString());
    }

    @Test
    void everyFactoryHasItsKindAndCause() {
        is(Outcome.cont(), Kind.CONTINUE, Cause.WAITING, false);
        is(Outcome.natural("a"), Kind.NATURAL_POINT, Cause.PROGRESS, false);
        is(Outcome.recovery("a"), Kind.NATURAL_POINT, Cause.RECOVERY_REQUIRED, true);
        is(Outcome.missing("a"), Kind.NATURAL_POINT, Cause.MISSING_PREREQUISITE, true);
        is(Outcome.outOfFood("a", false), Kind.NATURAL_POINT, Cause.MISSING_PREREQUISITE, false);
        is(Outcome.outOfFood("a", true), Kind.NATURAL_POINT, Cause.MISSING_PREREQUISITE, true);
        is(Outcome.done("a"), Kind.DONE, Cause.COMPLETED, false);
        is(Outcome.parked("a"), Kind.PARKED, Cause.BLOCKED, false);
        is(Outcome.blocked("a", 5), Kind.PARKED, Cause.BLOCKED, false);
        // a below-cap failure keeps the activity running, as cont() did
        is(Outcome.interactionFailed("a"), Kind.CONTINUE, Cause.INTERACTION_FAILED, false);
        is(Outcome.navigationFailed("a"), Kind.CONTINUE, Cause.NAVIGATION_FAILED, false);
        is(Outcome.unavailable("a"), Kind.UNAVAILABLE, Cause.UNAVAILABLE, false);
        is(Outcome.cancelled("a"), Kind.PARKED, Cause.CANCELLED, false);
        is(Outcome.unsafe("a"), Kind.PARKED, Cause.UNSAFE, false);
    }

    @Test
    void reasonRetryAndFoodAreCarried() {
        assertEquals("b", Outcome.done("b").getReason());
        assertEquals(60_000L, Outcome.blocked("c", 60_000L).getRetryAfterMs());
        assertEquals(0L, Outcome.blocked("c", -5).getRetryAfterMs());
        assertEquals(0L, Outcome.parked("c").getRetryAfterMs());
        assertTrue(Outcome.outOfFood("d", true).isFood());
        assertFalse(Outcome.missing("d").isFood());
    }
}
