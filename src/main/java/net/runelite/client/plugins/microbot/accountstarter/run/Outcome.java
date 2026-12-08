package net.runelite.client.plugins.microbot.accountstarter.run;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Value;

/**
 * What one activity tick came to. {@link Kind} is the activity-facing shape (keep going, ask the planner, done, ended);
 * {@link Cause} says why, and is what {@code logic.Recovery} settles on. Control flow never reads {@link #reason}.
 */
@Value
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class Outcome {
    // shortcut: Kind duplicates Cause for the activity-facing checks (DONE, CONTINUE, NATURAL_POINT) and 8 callers read it; fold it into Cause only with a behaviour-neutral mapping, e.g. when Recovery is next reworked
    public enum Kind { CONTINUE, NATURAL_POINT, DONE, PARKED, UNAVAILABLE }

    public enum Cause {
        /** An action was observed to land. */
        PROGRESS,
        /** Expected wait: walking, fighting, an animation, varbit lag. Consumes no budget. */
        WAITING,
        /** Temporarily blocked: a cooldown, a busy spot, a cap; retried after {@link #retryAfterMs} (0 = the default). */
        BLOCKED,
        /** Another decision must supply something first (food, arrows, runes). */
        MISSING_PREREQUISITE,
        /** A click, dialogue, withdraw or wear not observed to land; the activity keeps going. */
        INTERACTION_FAILED,
        /** A walk did not arrive; the activity keeps going. */
        NAVIGATION_FAILED,
        /** The world must be reset before planning again (stuck, after a death). */
        RECOVERY_REQUIRED,
        /** Permanent for this session (protected skill, opted out, no capability). */
        UNAVAILABLE,
        /** The objective is done. */
        COMPLETED,
        /** Aborted by the script, a break or a logout; consumes no budget. */
        CANCELLED,
        /** Wilderness, protected XP, trade, members world: the run stops. */
        UNSAFE
    }

    Kind kind;
    Cause cause;
    String reason;
    /** Drop the running activity before planning again. */
    boolean replan;
    /** BLOCKED only: when a retry makes sense; 0 = the default 20-40 min. */
    long retryAfterMs;
    /** MISSING_PREREQUISITE only: the missing thing is food, so the next kit takes some. */
    boolean food;

    private static Outcome of(Kind kind, Cause cause, String reason) {
        return new Outcome(kind, cause, reason, false, 0, false);
    }

    public static Outcome cont() { return of(Kind.CONTINUE, Cause.WAITING, ""); }
    /** A natural point to ask the planner again (a level up); the activity is kept when the planner picks it again. */
    public static Outcome natural(String reason) { return of(Kind.NATURAL_POINT, Cause.PROGRESS, reason); }
    /** The world must be reset: the activity is dropped and the planner asked again. */
    public static Outcome recovery(String reason) { return new Outcome(Kind.NATURAL_POINT, Cause.RECOVERY_REQUIRED, reason, true, 0, false); }
    /** Out of something another decision supplies (arrows, runes, catch-and-cook): the activity is dropped. */
    public static Outcome missing(String reason) { return new Outcome(Kind.NATURAL_POINT, Cause.MISSING_PREREQUISITE, reason, true, 0, false); }
    /** Out of food; replan drops the activity, otherwise the planner may keep it (its fresh kit takes food). */
    public static Outcome outOfFood(String reason, boolean replan) {
        return new Outcome(Kind.NATURAL_POINT, Cause.MISSING_PREREQUISITE, reason, replan, 0, true);
    }
    public static Outcome done(String reason) { return of(Kind.DONE, Cause.COMPLETED, reason); }
    public static Outcome parked(String reason) { return of(Kind.PARKED, Cause.BLOCKED, reason); }
    public static Outcome blocked(String reason, long retryAfterMs) {
        return new Outcome(Kind.PARKED, Cause.BLOCKED, reason, false, Math.max(0, retryAfterMs), false);
    }
    public static Outcome interactionFailed(String reason) { return of(Kind.CONTINUE, Cause.INTERACTION_FAILED, reason); }
    public static Outcome navigationFailed(String reason) { return of(Kind.CONTINUE, Cause.NAVIGATION_FAILED, reason); }
    /** Permanent for this run (a protected skill, a missing capability): never retried. */
    public static Outcome unavailable(String reason) { return of(Kind.UNAVAILABLE, Cause.UNAVAILABLE, reason); }
    public static Outcome cancelled(String reason) { return of(Kind.PARKED, Cause.CANCELLED, reason); }
    public static Outcome unsafe(String reason) { return of(Kind.PARKED, Cause.UNSAFE, reason); }
}
