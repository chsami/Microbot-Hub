package net.runelite.client.plugins.microbot.accountstarter.run;

import net.runelite.client.plugins.microbot.accountstarter.logic.Completion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class EventsTest {
    @Test
    void lineIsPrefixedKeyValue() {
        assertEquals("[AS] event=park objective=ATTACK_5 reason=\"no food, retry\"",
                Events.line("park", Events.fields("objective", "ATTACK_5", "reason", "no food, retry")));
        assertEquals("[AS] event=bank_close", Events.line("bank_close", Events.fields()));
    }

    @Test
    void lineNeverCarriesAccountIdentifyingFields() {
        String line = Events.line("claim", Events.fields("account", "Zezima", "rsn", "Zezima", "token", "abc123", "email", "a@b.co",
                "result", "ok", "reason", "mail bob@example.com asked"));
        assertFalse(line.contains("Zezima"), line);
        assertFalse(line.contains("abc123"), line);
        assertFalse(line.contains("a@b.co"), line);
        assertFalse(line.contains("bob@example.com"), line);
        assertEquals("[AS] event=claim result=ok reason=\"mail <email> asked\"", line);
    }

    @Test
    void completionFollowsTheCause() {
        assertEquals(Completion.STOPPED, Completion.forCause(Outcome.Cause.UNSAFE));
        assertEquals(Completion.BLOCKED, Completion.forCause(Outcome.Cause.BLOCKED));
        assertEquals(Completion.CANCELLED, Completion.forCause(Outcome.Cause.CANCELLED));
        assertEquals(Completion.FAILED, Completion.forCause(Outcome.Cause.INTERACTION_FAILED));
    }
}
