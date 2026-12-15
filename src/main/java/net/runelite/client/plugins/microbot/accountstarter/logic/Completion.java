package net.runelite.client.plugins.microbot.accountstarter.logic;

import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;

/** How a run ended: what the final stop line and the panel say. UNSAFE ends as STOPPED, with the reason telling why. */
public enum Completion {
    /** Every selected objective is done and claimed. */
    FINISHED,
    /** Ended on purpose without finishing: unsafe state, not participating, a setup problem. */
    STOPPED,
    /** Finished what could be done; something is parked or given up. */
    BLOCKED,
    /** A step failed too often or the loop errored. */
    FAILED,
    /** Stopped by the player. */
    CANCELLED;

    /** What a stop that Recovery settled on an outcome with this cause counts as. */
    public static Completion forCause(Outcome.Cause cause) {
        switch (cause) {
            case UNSAFE:
                return STOPPED;
            case BLOCKED:
            case UNAVAILABLE:
                return BLOCKED;
            case CANCELLED:
                return CANCELLED;
            default:
                return FAILED;
        }
    }

    public String label() {
        String n = name();
        return n.charAt(0) + n.substring(1).toLowerCase(java.util.Locale.ENGLISH);
    }
}
