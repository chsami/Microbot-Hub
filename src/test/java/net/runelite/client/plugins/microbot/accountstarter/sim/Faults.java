package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Seeded fault injection: a step that fails N times before it works, and a bank that is unknown again (a relog). Each
 * failure carries the Outcome the activity would have returned; SimRunner settles it through Recovery when asked to.
 */
public final class Faults {
    private static final class Rule {
        final Decision.Kind kind;
        final ApTask task;
        final Outcome outcome;
        int left;

        Rule(Decision.Kind kind, ApTask task, int times, Outcome outcome) {
            this.kind = kind;
            this.task = task;
            this.left = times;
            this.outcome = outcome;
        }
    }

    private final List<Rule> rules = new ArrayList<>();
    private final List<Integer> bankLostAfter = new ArrayList<>();
    private final Random random;
    private final double failChance;
    private final int maxConsecutive;
    private int consecutive;
    /** Random failures draw their outcome from these; empty = a plain park. */
    private List<Outcome> randomOutcomes = List.of();
    private Outcome last = Outcome.parked("sim fault");

    private Faults(Random random, double failChance, int maxConsecutive) {
        this.random = random;
        this.failChance = failChance;
        this.maxConsecutive = maxConsecutive;
    }

    public static Faults none() {
        return new Faults(new Random(0), 0, 0);
    }

    /** Every decision fails with the chance (at most maxConsecutive in a row); the bank is lost after a step with half of it. */
    public static Faults seeded(long seed, double failChance, int maxConsecutive) {
        return new Faults(new Random(seed), failChance, maxConsecutive);
    }

    /** The next times decisions of this kind (and this task, when not null) fail. */
    public Faults failTimes(Decision.Kind kind, ApTask task, int times) {
        return failTimes(kind, task, times, Outcome.parked("sim fault"));
    }

    /** The next times decisions of this kind (and task) fail, each with this outcome. */
    public Faults failTimes(Decision.Kind kind, ApTask task, int times, Outcome outcome) {
        rules.add(new Rule(kind, task, times, outcome));
        return this;
    }

    /** Every decision of this kind (and task) fails, for the whole run, with this outcome. */
    public Faults failAlways(Decision.Kind kind, ApTask task, Outcome outcome) {
        return failTimes(kind, task, Integer.MAX_VALUE, outcome);
    }

    /** Random failures (see seeded) carry one of these outcomes, picked by the same seed. */
    public Faults withOutcomes(List<Outcome> outcomes) {
        randomOutcomes = outcomes;
        return this;
    }

    /** What the last failing decision returned. */
    Outcome lastOutcome() {
        return last;
    }

    public Faults bankUnknownAfterStep(int step) {
        bankLostAfter.add(step);
        return this;
    }

    boolean fails(Decision d) {
        for (Rule r : rules) {
            if (r.left > 0 && r.kind == d.getKind() && (r.task == null || r.task == d.getTask())) {
                r.left--;
                last = r.outcome;
                return true;
            }
        }
        if (failChance <= 0) return false;
        boolean fail = consecutive < maxConsecutive && random.nextDouble() < failChance;
        consecutive = fail ? consecutive + 1 : 0;
        if (fail) last = randomOutcomes.isEmpty() ? Outcome.parked("sim fault") : randomOutcomes.get(random.nextInt(randomOutcomes.size()));
        return fail;
    }

    boolean bankLost(int step) {
        return bankLostAfter.contains(step) || failChance > 0 && random.nextDouble() < failChance / 2;
    }
}
