package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;

import java.util.EnumMap;
import java.util.Map;

/**
 * Starting accounts as {@link SimWorld}s ({@code world.snapshot()} is the AccountSnapshot). Other planner tests build
 * their snapshots by hand (see ClaimOnTheWayTest, AltPathPlannerTest); the same shapes are named here once.
 */
public final class Snapshots {
    private Snapshots() {}

    /** Post-tutorial: level 1 everywhere, 25 coins, an empty bank that has been read, no kit, Mudfoot to do, nothing focused. */
    public static SimWorld fresh() {
        return new SimWorld();
    }

    /** A few finished tasks: Attack 10 and Woodcutting 5 waiting at Jon, the rest of the early tasks claimed and their rewards banked. */
    public static SimWorld partial() {
        SimWorld w = fresh();
        level(w, Skill.ATTACK, 10);
        level(w, Skill.STRENGTH, 5);
        level(w, Skill.FISHING, 5);
        level(w, Skill.WOODCUTTING, 5);
        w.kit = true;
        state(w, TaskState.CLAIMED, ApTask.ATTACK_5, ApTask.STRENGTH_5, ApTask.FISHING_5);
        state(w, TaskState.DONE_UNCLAIMED, ApTask.ATTACK_10, ApTask.WOODCUTTING_5);
        for (ApTask t : new ApTask[]{ApTask.ATTACK_5, ApTask.STRENGTH_5, ApTask.FISHING_5}) {
            t.f2pRewards().forEach(r -> w.bank.merge(r.getItemId(), r.getQuantity(), Integer::sum));
        }
        w.pathFocus = 0;
        w.combatFocus = ApTask.ATTACK_20.focusIndex();
        return w;
    }

    /** Levels far past every target, every task still open: the game credits them when focused. */
    public static SimWorld highLevel() {
        SimWorld w = fresh();
        for (Skill s : new Skill[]{Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED, Skill.MAGIC, Skill.FISHING,
                Skill.WOODCUTTING, Skill.MINING}) {
            level(w, s, 40);
        }
        level(w, Skill.HITPOINTS, 40);
        w.kit = true;
        return w;
    }

    public static SimWorld members(SimWorld base) {
        base.members = true;
        base.membersWorld = true;
        return base;
    }

    public static SimWorld ironman() {
        SimWorld w = fresh();
        w.ironman = true;
        return w;
    }

    public static SimWorld optedOut(boolean rejoinAllowed) {
        SimWorld w = fresh();
        w.participating = false;
        w.optInAllowed = rejoinAllowed;
        return w;
    }

    /** The three focus varbits (path 0 Combat, 1 Gatherer, 2047 none; the task rows are the tasks' focusIndex). */
    public static SimWorld focus(SimWorld w, int path, int combatRow, int gatherRow) {
        w.pathFocus = path;
        w.combatFocus = combatRow;
        w.gatherFocus = gatherRow;
        return w;
    }

    public static void level(SimWorld w, Skill s, int level) {
        w.xp.put(s, Experience.getXpForLevel(level));
    }

    public static void state(SimWorld w, TaskState st, ApTask... tasks) {
        for (ApTask t : tasks) w.tasks.put(t, st);
    }

    public static Choices preset(Preset p) {
        return Choices.from(p, new EnumMap<Skill, Integer>(Skill.class), true, true, true);
    }

    /** Choose skills: the skills named are on up to the level, everything else is off (protected). */
    public static Choices custom(Object... skillLevelPairs) {
        Map<Skill, Integer> m = new EnumMap<>(Skill.class);
        for (int i = 0; i < skillLevelPairs.length; i += 2) m.put((Skill) skillLevelPairs[i], (Integer) skillLevelPairs[i + 1]);
        return Choices.from(Preset.CUSTOM, m, true, true, true);
    }
}
