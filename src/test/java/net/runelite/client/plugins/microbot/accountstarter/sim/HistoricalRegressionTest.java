package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerMemory;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One test per bug that shipped, named after it. Each fails on the planner as it was before the fix. */
class HistoricalRegressionTest {
    private static final PlannerTuning TUNING = new PlannerTuning(0.3, 3, 90_000, 180_000, 1.25, 0);
    private static final int TROUT = 333;

    private static Decision next(SimWorld w, Choices c, PacingMode mode, long seed, ApTask current) {
        PlannerMemory mem = new PlannerMemory();
        mem.setCurrentTask(current);
        w.protectedSkills = c.getProtectedSkills();
        net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot s = w.snapshot();
        return Planner.next(s, c.withAlternatives(s.getProgress()), mode, mem, TUNING, w.nowMs, new Random(seed), false, s.getCoins(),
                id -> 100, t -> 0);
    }

    /** Woodcutting and Mining finished, Fishing the path's last task, everything in Combat still open. */
    private static SimWorld gathererDownToFishing(TaskState mining) {
        SimWorld w = Snapshots.fresh();
        w.kit = true;
        Snapshots.level(w, Skill.WOODCUTTING, 5);
        Snapshots.level(w, Skill.MINING, 5);
        Snapshots.state(w, TaskState.CLAIMED, ApTask.WOODCUTTING_5);
        Snapshots.state(w, mining, ApTask.MINING_5);
        return w;
    }

    @Test
    void miningToCombatJumpAfterMining5_1_1_17() {
        // Mining 5 has just finished and the focus still names it: the game's next gatherer task is Fishing, a player carries on
        SimWorld w = gathererDownToFishing(TaskState.DONE_UNCLAIMED);
        w.tasks.remove(ApTask.WOODCUTTING_5);
        Snapshots.focus(w, 1, 0, ApTask.MINING_5.focusIndex());
        Choices c = Snapshots.preset(Preset.EVERYTHING);
        for (long seed = 0; seed < 40; seed++) {
            Decision d = next(w, c, PacingMode.SMART, seed, null);
            assertEquals(Kind.DO_TASK, d.getKind(), d.getReason());
            assertTrue(d.getTask().path() == net.runelite.client.plugins.microbot.accountstarter.model.ApPath.GATHERER,
                    "seed " + seed + " jumped to combat: " + d.getTask());
        }
    }

    @Test
    void fishing5LeftUndoneWhileAnotherPathRan_1_1_27() {
        SimWorld w = gathererDownToFishing(TaskState.DONE_UNCLAIMED);
        Choices c = Snapshots.preset(Preset.EVERYTHING);
        for (PacingMode mode : PacingMode.values()) {
            for (long seed = 0; seed < 40; seed++) {
                Decision d = next(w, c, mode, seed, null);
                assertEquals(Kind.DO_TASK, d.getKind(), mode + ": " + d.getReason());
                assertEquals(ApTask.FISHING_5, d.getTask(), mode + " seed " + seed);
            }
        }
    }

    @Test
    void claimAtJonMidTaskOverOneMissingTrout_1_1_11() {
        // Defence 10 is under way, the bag is one trout short of the food stock and the bank has plenty, a batch waits at Jon
        SimWorld w = Snapshots.fresh();
        w.kit = true;
        Snapshots.level(w, Skill.DEFENCE, 5);
        Snapshots.state(w, TaskState.DONE_UNCLAIMED, ApTask.DEFENCE_5, ApTask.ATTACK_5, ApTask.STRENGTH_5);
        w.inventory.put(TROUT, 4);
        w.bank.put(TROUT, 20);
        w.wantsFood = true;
        Choices c = Snapshots.preset(Preset.COMBAT_ONLY);
        // the scenario bites: a fresh pick would bank for the trout and take Jon on the way
        assertEquals(Kind.CLAIM_AT_JON, next(w, c, PacingMode.SMART, 1, null).getKind());
        for (long seed = 0; seed < 20; seed++) {
            Decision d = next(w, c, PacingMode.SMART, seed, ApTask.DEFENCE_10);
            assertEquals(Kind.DO_TASK, d.getKind(), "broke the task off: " + d.getReason());
            assertEquals(ApTask.DEFENCE_10, d.getTask());
        }
    }

    @Test
    void claimAfterEveryTask_1_1_10() {
        // batch 3: Jon is not on the way after each finished task, so a whole run visits him far less often than it finishes tasks
        for (Preset p : new Preset[]{Preset.EVERYTHING, Preset.COMBAT_ONLY, Preset.SKILLER}) {
            SimWorld w = Snapshots.fresh();
            Choices c = Snapshots.preset(p);
            SimRunner r = new SimRunner(w, c, PacingMode.SMART, 17);
            Trail t = r.run(WholeRunTest.MAX_STEPS);
            Invariants.claimsAreOnTheWay(t, c, 3);
            int tasks = t.tasksDone().size();
            assertTrue(t.of(Kind.CLAIM_AT_JON).size() * 2 < tasks, p + ": " + t.of(Kind.CLAIM_AT_JON).size() + " Jon visits for "
                    + tasks + " tasks: " + t.text());
        }
    }

    // focus step while the bank is open causing a double bank visit (1.1.12) is not expressible here: FocusPlan.needed is a
    // pure predicate and the bank visits are made by FocusActivity / the bank code in run/, which the planner never sees.
}
