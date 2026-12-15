package net.runelite.client.plugins.microbot.accountstarter.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Whole runs where a step keeps failing, settled through Recovery as the script does. Every fault path must end, parked,
 * set aside or stopped, within a bounded number of steps and with a reason a person can act on. A permanent WAITING is
 * not a fault here: the stuck watchdog owns it (WatchdogsRulesTest, U2).
 */
class RecoveryRunTest {
    static final int MAX_STEPS = 1500;

    private static final List<Outcome> EVERY_FAILURE = List.of(
            Outcome.interactionFailed("no answer"), Outcome.navigationFailed("could not reach the spot"),
            Outcome.parked("spot busy"), Outcome.blocked("Harlan in 20 min", 20 * 60_000L), Outcome.missing("out of arrows"),
            Outcome.recovery("stuck; choosing again"), Outcome.outOfFood("out of food", true), Outcome.unavailable("protected"),
            Outcome.unsafe("entered the Wilderness"));

    private static SimRunner runner(SimWorld w, Choices c, long seed, Faults f) {
        PlannerTuning tuning = new PlannerTuning(0.3, 3, 90_000, 180_000, 1.25, 0);
        return new SimRunner(w, c, PacingMode.SMART, seed, tuning, f, false, false).withRecovery();
    }

    private static Trail ends(SimRunner r) {
        Trail t = r.run(MAX_STEPS);
        assertNotNull(t.terminal, "the run never ended: " + t.text());
        assertFalse(t.stopReason.trim().isEmpty(), "ended with no reason: " + t.text());
        return t;
    }

    @TestFactory
    List<DynamicTest> aStepThatAlwaysFailsEndsWithAReason() {
        Choices everything = Snapshots.preset(Preset.EVERYTHING);
        List<DynamicTest> out = new ArrayList<>();
        for (Outcome o : EVERY_FAILURE) {
            out.add(DynamicTest.dynamicTest("Attack 5 always " + o.getCause(), () -> {
                SimRunner r = runner(Snapshots.fresh(), everything, 11, Faults.none().failAlways(Kind.DO_TASK, ApTask.ATTACK_5, o));
                Trail t = ends(r);
                if (o.getCause() == Outcome.Cause.UNSAFE) {
                    assertEquals("entered the Wilderness", t.stopReason);
                } else {
                    assertEquals(Kind.STOP, t.terminal, t.text());
                    assertTrue(t.stopReason.contains("ATTACK_5"), "the parked task is named: " + t.stopReason);
                    assertEquals(TaskState.NOT_DONE, r.world.state(ApTask.ATTACK_5));
                    // the rest of the run went on around it
                    assertEquals(TaskState.CLAIMED, r.world.state(ApTask.FISHING_5), t.text());
                }
            }));
            out.add(DynamicTest.dynamicTest("Jon always " + o.getCause(), () -> {
                Trail t = ends(runner(Snapshots.fresh(), everything, 12, Faults.none().failAlways(Kind.CLAIM_AT_JON, null, o)));
                if (o.getCause() == Outcome.Cause.UNSAFE || o.getCause() == Outcome.Cause.UNAVAILABLE) {
                    assertEquals(Kind.STOP, t.terminal);
                } else {
                    // D1: the claim is parked, training goes on, and the end says what to do about Jon
                    assertTrue(t.stopReason.contains("Adventurer Jon by hand"), t.stopReason);
                    assertTrue(t.tasksDone().size() > 5, "training carried on: " + t.text());
                }
            }));
            out.add(DynamicTest.dynamicTest("quest always " + o.getCause(), () -> ends(runner(Snapshots.fresh(), everything, 13,
                    Faults.none().failAlways(Kind.DO_QUEST, null, o)))));
            out.add(DynamicTest.dynamicTest("every task always " + o.getCause(), () -> ends(runner(Snapshots.fresh(), everything, 14,
                    Faults.none().failAlways(Kind.DO_TASK, null, o)))));
        }
        return out;
    }

    @Test
    void lampsVouchersAndTheKitThatAlwaysFailEnd() {
        Choices everything = Snapshots.preset(Preset.EVERYTHING);
        for (Kind k : new Kind[]{Kind.USE_LAMP, Kind.REDEEM_VOUCHER, Kind.STARTER_KIT}) {
            Trail t = ends(runner(Snapshots.fresh(), everything, 15, Faults.none().failAlways(k, null, Outcome.parked(k + " failed"))));
            if (k == Kind.STARTER_KIT) assertEquals("STARTER_KIT failed 3 times: STARTER_KIT failed", t.stopReason);
        }
    }

    @TestFactory
    List<DynamicTest> seededFaultsOfEveryKindAlwaysEnd() {
        List<DynamicTest> out = new ArrayList<>();
        for (long seed = 1; seed <= 25; seed++) {
            long s = seed;
            out.add(DynamicTest.dynamicTest("seed " + s, () -> {
                Faults f = Faults.seeded(s, 0.35, Integer.MAX_VALUE).withOutcomes(EVERY_FAILURE);
                SimWorld w = s % 2 == 0 ? Snapshots.fresh() : Snapshots.partial();
                ends(runner(w, Snapshots.preset(s % 3 == 0 ? Preset.SKILLER : Preset.EVERYTHING), s, f));
            }));
        }
        return out;
    }
}
