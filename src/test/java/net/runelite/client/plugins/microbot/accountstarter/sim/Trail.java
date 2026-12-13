package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** The decisions of one run, each with the snapshot the planner saw. */
public final class Trail {
    public static final class Step {
        public final int n;
        public final AccountSnapshot before;
        public final Decision decision;
        /** The fault hook made the step fail: the world did not change. */
        public final boolean failed;
        /** The step before this one failed. */
        public final boolean afterFailure;

        Step(int n, AccountSnapshot before, Decision decision, boolean failed, boolean afterFailure) {
            this.n = n;
            this.before = before;
            this.decision = decision;
            this.failed = failed;
            this.afterFailure = afterFailure;
        }

        @Override
        public String toString() {
            Decision d = decision;
            return n + ":" + d.getKind() + (d.getTask() != null ? " " + d.getTask() : d.getVoucher() != null ? " " + d.getVoucher() : "")
                    + (failed ? " (failed)" : "");
        }
    }

    public final List<Step> steps = new ArrayList<>();
    /** DONE or STOP, null while the run is still going (or ran out of steps). */
    public Decision.Kind terminal;
    public String stopReason = "";

    public List<Step> of(Decision.Kind kind) {
        return steps.stream().filter(s -> s.decision.getKind() == kind && !s.failed).collect(Collectors.toList());
    }

    public List<ApTask> tasksDone() {
        return of(Decision.Kind.DO_TASK).stream().map(s -> s.decision.getTask()).collect(Collectors.toList());
    }

    public String text() {
        return steps.stream().map(Step::toString).collect(Collectors.joining(", ")) + " => " + terminal + " " + stopReason;
    }
}
