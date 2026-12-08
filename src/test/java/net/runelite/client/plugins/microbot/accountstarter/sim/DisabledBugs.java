package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

/** Real planner problems the sim found. Each stays here, disabled, until the owner decides what the planner should do. */
class DisabledBugs {
    @Disabled("BUG: Planner.questDue needs Attack, Strength AND Defence at level 5 even when one is switched off, so Ranged with Defence off never gets Mudfoot's bow and the run STOPs")
    @Test
    void rangedWithAMeleeSkillOffNeverGetsABow() {
        SimWorld w = Snapshots.fresh();
        Choices c = Snapshots.custom(Skill.ATTACK, 5, Skill.STRENGTH, 5, Skill.RANGED, 5, Skill.MAGIC, 5);
        Trail t = new SimRunner(w, c, PacingMode.SMART, 1).run(WholeRunTest.MAX_STEPS);
        Invariants.finishedCleanly(t, w, c);
    }
}
