package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.ResumeStore;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.logic.ResumeState;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whole runs through the real Planner against the simulated game, checked by invariants rather than exact order. */
class WholeRunTest {
    static final int MAX_STEPS = 300;
    static final int BATCH = 3;

    private static Trail runAndCheck(SimWorld w, Choices c, PacingMode mode, long seed, Faults faults, int batch) {
        PlannerTuning tuning = new PlannerTuning(0.3, batch, 90_000, 180_000, 1.25, Math.floorMod((int) seed, 4));
        SimRunner r = new SimRunner(w, c, mode, seed, tuning, faults, false, false);
        Trail t = r.run(MAX_STEPS);
        Invariants.all(t, w, c, mode, batch);
        return t;
    }

    private static List<DynamicTest> matrix(String label, Supplier<SimWorld> world, List<Choices> choices, List<String> names) {
        List<DynamicTest> out = new ArrayList<>();
        for (int i = 0; i < choices.size(); i++) {
            Choices c = choices.get(i);
            for (PacingMode mode : PacingMode.values()) {
                String name = label + " " + names.get(i) + "/" + mode;
                out.add(DynamicTest.dynamicTest(name, () -> runAndCheck(world.get(), c, mode, name.hashCode(), Faults.none(), BATCH)));
            }
        }
        return out;
    }

    private static final List<Choices> PRESETS = List.of(Snapshots.preset(Preset.EVERYTHING), Snapshots.preset(Preset.SKILLER),
            Snapshots.preset(Preset.COMBAT_ONLY));
    private static final List<String> PRESET_NAMES = List.of("Everything", "Skiller", "Combat only");
    /** Choose skills with most skills Off: no Defence, Ranged, Magic, Woodcutting. */
    private static final List<Choices> CHOSEN = List.of(
            Snapshots.custom(Skill.ATTACK, 20, Skill.STRENGTH, 10, Skill.FISHING, 5, Skill.MINING, 5),
            Snapshots.custom(Skill.FISHING, 5),
            Snapshots.custom(Skill.DEFENCE, 20, Skill.WOODCUTTING, 5));
    private static final List<String> CHOSEN_NAMES = List.of("Atk20+Str10+Fish+Mine", "Fishing only", "Def20+Wc");

    @TestFactory
    List<DynamicTest> freshF2pEveryPresetAndPacing() {
        return matrix("fresh", Snapshots::fresh, PRESETS, PRESET_NAMES);
    }

    @TestFactory
    List<DynamicTest> chooseSkillsWithSomeOff() {
        return matrix("fresh choose", Snapshots::fresh, CHOSEN, CHOSEN_NAMES);
    }

    @TestFactory
    List<DynamicTest> partialAccounts() {
        List<DynamicTest> out = matrix("partial", Snapshots::partial, PRESETS, PRESET_NAMES);
        out.addAll(matrix("partial choose", Snapshots::partial, CHOSEN, CHOSEN_NAMES));
        out.addAll(matrix("high level", Snapshots::highLevel, PRESETS, PRESET_NAMES));
        return out;
    }

    @TestFactory
    List<DynamicTest> membersClaimTheirRewards() {
        List<DynamicTest> out = matrix("members fresh", () -> Snapshots.members(Snapshots.fresh()), PRESETS, PRESET_NAMES);
        out.addAll(matrix("members partial", () -> Snapshots.members(Snapshots.partial()), PRESETS, PRESET_NAMES));
        return out;
    }

    @TestFactory
    List<DynamicTest> everyStartingFocus() {
        int[][] focus = {{2047, 0, 0}, {0, 1, 0}, {0, 3, 0}, {0, 15, 0}, {1, 0, 1}, {1, 0, 2}, {1, 0, 3}, {0, 0, 0}};
        List<DynamicTest> out = new ArrayList<>();
        for (int[] f : focus) {
            for (PacingMode mode : PacingMode.values()) {
                String name = "focus " + f[0] + "/" + f[1] + "/" + f[2] + " " + mode;
                out.add(DynamicTest.dynamicTest(name, () -> runAndCheck(Snapshots.focus(Snapshots.fresh(), f[0], f[1], f[2]),
                        Snapshots.preset(Preset.EVERYTHING), mode, 5, Faults.none(), BATCH)));
            }
        }
        return out;
    }

    @TestFactory
    List<DynamicTest> everyClaimBatch() {
        List<DynamicTest> out = new ArrayList<>();
        for (int batch = 0; batch <= 4; batch++) {
            int b = batch;
            out.add(DynamicTest.dynamicTest("claimBatch " + b, () -> runAndCheck(Snapshots.fresh(), Snapshots.preset(Preset.EVERYTHING),
                    PacingMode.SMART, 11 + b, Faults.none(), b)));
        }
        return out;
    }

    @TestFactory
    List<DynamicTest> stepsThatFailAndABankThatIsLost() {
        List<DynamicTest> out = new ArrayList<>();
        for (long seed = 1; seed <= 12; seed++) {
            long sd = seed;
            PacingMode mode = PacingMode.values()[(int) (seed % 4)];
            out.add(DynamicTest.dynamicTest("seeded faults " + sd + " " + mode, () -> runAndCheck(
                    sd % 2 == 0 ? Snapshots.fresh() : Snapshots.partial(), Snapshots.preset(Preset.EVERYTHING), mode, sd,
                    Faults.seeded(sd, 0.25, 2), BATCH)));
        }
        out.add(DynamicTest.dynamicTest("each step kind fails twice", () -> runAndCheck(Snapshots.fresh(), Snapshots.preset(Preset.EVERYTHING),
                PacingMode.SMART, 3, Faults.none().failTimes(Kind.STARTER_KIT, null, 2).failTimes(Kind.CLAIM_AT_JON, null, 2)
                        .failTimes(Kind.DO_QUEST, null, 2).failTimes(Kind.USE_LAMP, null, 2).failTimes(Kind.REDEEM_VOUCHER, null, 2)
                        .failTimes(Kind.DO_TASK, ApTask.MINING_5, 2), BATCH)));
        out.add(DynamicTest.dynamicTest("bank unknown after every early step", () -> {
            Faults f = Faults.none();
            for (int i = 0; i < 40; i++) f.bankUnknownAfterStep(i);
            runAndCheck(Snapshots.fresh(), Snapshots.preset(Preset.EVERYTHING), PacingMode.SMART, 4, f, BATCH);
        }));
        return out;
    }

    /** A few hundred seeded combinations of account, choices, pacing, claim batch and faults. */
    @TestFactory
    List<DynamicTest> randomSweep() {
        List<DynamicTest> out = new ArrayList<>();
        Skill[] skills = {Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED, Skill.MAGIC, Skill.FISHING, Skill.WOODCUTTING, Skill.MINING};
        for (long seed = 100; seed < 260; seed++) {
            long sd = seed;
            out.add(DynamicTest.dynamicTest("sweep " + sd, () -> {
                java.util.Random r = new java.util.Random(sd);
                int kind = r.nextInt(3);
                SimWorld w = kind == 0 ? Snapshots.fresh() : kind == 1 ? Snapshots.partial() : Snapshots.highLevel();
                if (r.nextInt(3) == 0) Snapshots.members(w);
                if (r.nextInt(4) == 0) w.wantsFood = true;
                Choices c;
                if (r.nextBoolean()) {
                    c = Snapshots.preset(Preset.values()[r.nextInt(3)]);
                } else {
                    java.util.Map<Skill, Integer> picked = new java.util.EnumMap<>(Skill.class);
                    for (Skill sk : skills) {
                        if (r.nextInt(3) != 0) picked.put(sk, new int[]{5, 10, 20}[r.nextInt(3)]);
                    }
                    // Ranged needs Mudfoot's bow; the quest is skipped with Magic off and waits for all three melee skills at 5 (DisabledBugs)
                    if (picked.containsKey(Skill.RANGED)) {
                        for (Skill m : new Skill[]{Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.MAGIC}) picked.putIfAbsent(m, 5);
                    }
                    List<Object> pairs = new ArrayList<>();
                    picked.forEach((k, v) -> {
                        pairs.add(k);
                        pairs.add(v);
                    });
                    c = Snapshots.custom(pairs.toArray());
                }
                PacingMode mode = PacingMode.values()[r.nextInt(4)];
                Faults f = r.nextBoolean() ? Faults.none() : Faults.seeded(sd, 0.2, 2);
                int batch = r.nextInt(5);
                try {
                    runAndCheck(w, c, mode, sd, f, batch);
                } catch (AssertionError e) {
                    throw new AssertionError("world " + kind + " members " + w.members + " chosen " + c.getChosen() + " " + mode + " batch " + batch
                            + ": " + e.getMessage(), e);
                }
            }));
        }
        return out;
    }

    @Test
    void ironmanNeverStartsAndNeverTouchesTheWorld() {
        SimWorld w = Snapshots.ironman();
        Trail t = new SimRunner(w, Snapshots.preset(Preset.EVERYTHING), PacingMode.SMART, 1).run(MAX_STEPS);
        assertEquals(Kind.STOP, t.terminal);
        assertEquals(1, t.steps.size());
        assertEquals(0, w.jonVisits);
    }

    @Test
    void optedOutRejoinsWhenAllowedAndStopsWhenNot() {
        SimWorld stays = Snapshots.optedOut(false);
        Trail stopped = new SimRunner(stays, Snapshots.preset(Preset.EVERYTHING), PacingMode.SMART, 1).run(MAX_STEPS);
        assertEquals(Kind.STOP, stopped.terminal);
        assertEquals(Planner.OPTED_OUT, stopped.stopReason);
        SimWorld rejoins = Snapshots.optedOut(true);
        Choices c = Snapshots.preset(Preset.EVERYTHING);
        Trail t = new SimRunner(rejoins, c, PacingMode.SMART, 1).run(MAX_STEPS);
        assertEquals(Planner.REJOIN, t.steps.get(0).decision.getReason());
        Invariants.finishedCleanly(t, rejoins, c);
    }

    @Test
    void jonIsNotVisitedAfterEveryTask() {
        SimWorld w = Snapshots.fresh();
        Choices c = Snapshots.preset(Preset.EVERYTHING);
        Trail t = runAndCheck(w, c, PacingMode.SMART, 9, Faults.none(), BATCH);
        int tasks = t.tasksDone().size();
        assertTrue(w.jonVisits < tasks, "Jon " + w.jonVisits + " visits for " + tasks + " tasks: " + t.text());
    }

    /** Stop mid-run, write the resume file, rebuild everything the plugin rebuilds, and finish without repeating work. */
    @TestFactory
    List<DynamicTest> resumeMidRunFinishesWithoutRepeating(@TempDir Path dir) {
        List<DynamicTest> out = new ArrayList<>();
        for (int cut = 1; cut <= 14; cut++) {
            int at = cut;
            for (PacingMode mode : new PacingMode[]{PacingMode.SMART, PacingMode.PATH_BY_PATH}) {
                out.add(DynamicTest.dynamicTest("resume after step " + at + " " + mode, () -> {
                    SimWorld w = Snapshots.fresh();
                    Choices c = Snapshots.preset(Preset.EVERYTHING);
                    SimRunner r = new SimRunner(w, c, mode, 21);
                    r.run(at);
                    assertFalse(r.trail.terminal != null && at < 14 && r.trail.terminal == Kind.STOP, r.trail.text());
                    ResumeStore store = new ResumeStore(dir.resolve(mode + "" + at));
                    store.save("acct", r.save());
                    ResumeState loaded = new ResumeStore(dir.resolve(mode + "" + at)).load("acct");
                    assertEquals(r.save(), loaded);
                    r.restart(loaded);
                    Trail t = r.run(MAX_STEPS);
                    Invariants.finishedCleanly(t, w, c);
                    Invariants.noExcludedXp(w, c);
                    Invariants.claimsAreOnTheWay(t, c, 3);
                    Invariants.noRepeats(t);
                }));
            }
        }
        return out;
    }
}
