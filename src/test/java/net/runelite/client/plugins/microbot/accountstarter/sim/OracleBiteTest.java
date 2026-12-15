package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;

/** The invariants must fail on a trail that breaks the rule, or a green whole-run test says nothing. */
class OracleBiteTest {
    private static Trail trailOf(AccountSnapshot s, Decision d) {
        Trail t = new Trail();
        t.steps.add(new Trail.Step(0, s, d, false, false));
        return t;
    }

    private static Decision decision(Kind k, ApTask task, String reason) {
        return new Decision(k, task, null, reason, Map.of());
    }

    @Test
    void aClaimAfterOneFinishedTaskIsRejected() {
        SimWorld w = Snapshots.fresh();
        w.kit = true;
        Snapshots.state(w, TaskState.DONE_UNCLAIMED, ApTask.ATTACK_5);
        Choices c = Snapshots.preset(Preset.EVERYTHING);
        Trail t = trailOf(w.snapshot(), decision(Kind.CLAIM_AT_JON, null, "claim finished rewards from Jon"));
        assertThrows(AssertionError.class, () -> Invariants.claimsAreOnTheWay(t, c, 3));
    }

    @Test
    void startingAnotherPathWithOneTaskLeftIsRejected() {
        SimWorld w = Snapshots.fresh();
        Snapshots.state(w, TaskState.CLAIMED, ApTask.WOODCUTTING_5, ApTask.MINING_5);
        Choices c = Snapshots.preset(Preset.EVERYTHING);
        Trail t = trailOf(w.snapshot(), decision(Kind.DO_TASK, ApTask.ATTACK_5, "next"));
        assertThrows(AssertionError.class, () -> Invariants.pathFinishedBeforeSwitch(t, c));
    }

    @Test
    void ignoringTheGameFocusIsRejected() {
        SimWorld w = Snapshots.focus(Snapshots.fresh(), 0, ApTask.DEFENCE_5.focusIndex(), 0);
        Choices c = Snapshots.preset(Preset.EVERYTHING);
        Trail t = trailOf(w.snapshot(), decision(Kind.DO_TASK, ApTask.ATTACK_5, "next"));
        assertThrows(AssertionError.class, () -> Invariants.focusFollowed(t, c, PacingMode.SMART));
    }
}
