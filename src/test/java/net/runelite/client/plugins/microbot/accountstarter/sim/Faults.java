package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Seeded fault injection: a step that fails N times before it works, and a bank that is unknown again (a relog). */
public final class Faults {
    private static final class Rule {
        final Decision.Kind kind;
        final ApTask task;
        int left;

        Rule(Decision.Kind kind, ApTask task, int times) {
            this.kind = kind;
            this.task = task;
            this.left = times;
        }
    }

    private final List<Rule> rules = new ArrayList<>();
    private final List<Integer> bankLostAfter = new ArrayList<>();
    private final Random random;
    private final double failChance;
    private final int maxConsecutive;
    private int consecutive;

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
        rules.add(new Rule(kind, task, times));
        return this;
    }

    public Faults bankUnknownAfterStep(int step) {
        bankLostAfter.add(step);
        return this;
    }

    boolean fails(Decision d) {
        for (Rule r : rules) {
            if (r.left > 0 && r.kind == d.getKind() && (r.task == null || r.task == d.getTask())) {
                r.left--;
                return true;
            }
        }
        if (failChance <= 0) return false;
        boolean fail = consecutive < maxConsecutive && random.nextDouble() < failChance;
        consecutive = fail ? consecutive + 1 : 0;
        return fail;
    }

    boolean bankLost(int step) {
        return bankLostAfter.contains(step) || failChance > 0 && random.nextDouble() < failChance / 2;
    }
}
