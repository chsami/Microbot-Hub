package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerMemory;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.ResumeState;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;

import java.util.Arrays;
import java.util.Random;

/** Loops snapshot, Planner, SimWorld for at most K steps and records the decision trail. */
public final class SimRunner {
    public final SimWorld world;
    public final Choices choices;
    public final PacingMode mode;
    public final PlannerTuning tuning;
    public final Trail trail = new Trail();
    private final long seed;
    private final Faults faults;
    private final boolean buyAllowed;
    private final boolean questLampPicked;
    private PlannerMemory memory = new PlannerMemory();
    private Random random;
    private int step;
    private boolean lastFailed;
    private Decision last;

    public SimRunner(SimWorld world, Choices choices, PacingMode mode, long seed) {
        this(world, choices, mode, seed, new PlannerTuning(0.3, 3, 90_000, 180_000, 1.25, 0), Faults.none(), false, false);
    }

    public SimRunner(SimWorld world, Choices choices, PacingMode mode, long seed, PlannerTuning tuning, Faults faults,
                     boolean buyAllowed, boolean questLampPicked) {
        this.world = world;
        this.choices = choices;
        this.mode = mode;
        this.seed = seed;
        this.tuning = tuning;
        this.faults = faults;
        this.buyAllowed = buyAllowed;
        this.questLampPicked = questLampPicked;
        this.random = new Random(seed);
        world.protectedSkills = choices.getProtectedSkills();
    }

    /** Runs until DONE, STOP or maxSteps more steps; a step that changes nothing is a planner loop and fails the run. */
    public Trail run(int maxSteps) {
        trail.terminal = null;
        for (int i = 0; i < maxSteps; i++) {
            AccountSnapshot before = world.snapshot();
            Decision d = Planner.next(before, choices.withAlternatives(before.getProgress()), mode, memory, tuning, world.nowMs,
                    random, buyAllowed, before.getCoins(), id -> 100, t -> 0, questLampPicked);
            if (d.getKind() == Kind.DONE || d.getKind() == Kind.STOP) {
                trail.steps.add(new Trail.Step(step++, before, d, false, lastFailed));
                trail.terminal = d.getKind();
                trail.stopReason = d.getReason();
                return trail;
            }
            boolean fail = d.getKind() != Kind.WAIT && faults.fails(d);
            trail.steps.add(new Trail.Step(step, before, d, fail, lastFailed));
            if (!fail && d.getKind() != Kind.WAIT) {
                String key = world.stateKey();
                world.apply(d, choices, questLampPicked);
                if (key.equals(world.stateKey())) {
                    throw new AssertionError("decision changed nothing, the planner would loop: " + trail.steps.get(trail.steps.size() - 1)
                            + " (" + d.getReason() + ")\n" + trail.text());
                }
            }
            lastFailed = fail;
            last = d;
            if (faults.bankLost(step)) world.bankKnown = false;
            step++;
            world.nowMs += 60_000;
        }
        return trail;
    }

    /** What the plugin writes to the resume file after the last step. */
    public ResumeState save() {
        ResumeState s = new ResumeState();
        if (last != null) s.setCurrentTask(last.getTask() != null ? last.getTask().name() : last.getKind().name());
        s.setStarterKitClaimed(world.kit);
        return s;
    }

    /** A restart: new planner memory restored from the resume file the way the script does it, the bank unread, a new random. */
    public void restart(ResumeState saved) {
        memory = new PlannerMemory();
        Arrays.stream(ApTask.values()).filter(x -> x.name().equals(saved.getCurrentTask())).findFirst().ifPresent(memory::setCurrentTask);
        random = new Random(seed + 7919);
        world.bankKnown = false;
        lastFailed = false;
    }
}
