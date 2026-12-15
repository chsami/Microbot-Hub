package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;

/** The alternative paths' one-off tasks: autocast Water Strike, and wield iron arrows with a shortbow. */
@Slf4j
public final class PathActionActivity extends WalkingActivity {
    private static final int MAX_FAILURES = 3;
    /** How long the game gets to mark a confirmed action as done before giving up. */
    private static final long MARK_WAIT_MS = 20_000;

    private final ApTask task;
    private final Choices choices;
    private final Supplier<AccountSnapshot> snapshots;
    private final ApPace pace;
    private final Random random;
    private Kit kit;
    private int failures;
    private long confirmedAt;

    public PathActionActivity(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random) {
        if (task.kind() == ApTask.Kind.LEVEL) throw new IllegalArgumentException("PathActionActivity cannot run " + task);
        this.task = task;
        this.choices = choices;
        this.snapshots = snapshots;
        this.pace = pace;
        this.random = random;
        this.kit = new Kit(task, choices, snapshots, pace, random);
    }

    @Override
    public String describe() {
        return task.kind() == ApTask.Kind.AUTOCAST ? "Autocasting Water Strike" : "Wielding iron arrows";
    }

    @Override
    public Outcome tick(AccountSnapshot s) {
        if (s.getProgress().of(task) != TaskState.NOT_DONE) return Outcome.done(task.name() + " marked complete");
        if (kit != null) {
            Outcome o = whileWalking(null, () -> kit.prepare(Needs.forTask(task, s), keep(s)));
            if (o.getKind() != Outcome.Kind.DONE) return o;
            kit = null;
        }
        if (task.kind() == ApTask.Kind.AUTOCAST) return autocast();
        return wieldArrows(s);
    }

    private Outcome autocast() {
        // already set: re-running ensure would reopen the Magic tab on every tick of the mark wait
        if (Rs2Magic.getCurrentAutoCastSpell() == Rs2CombatSpells.WATER_STRIKE) return waitForMark();
        Global.sleep((int) pace.reactionMs(random));
        String why = CombatStyle.ensure(Action.MAGIC_CAST, choices.getProtectedSkills(), Rs2CombatSpells.WATER_STRIKE);
        if (why != null) return failure(why);
        return waitForMark();
    }

    private Outcome wieldArrows(AccountSnapshot s) {
        int arrows = GearPlan.IRON_ARROWS;
        if (s.getEquipment().containsKey(arrows)) return waitForMark();
        if (!s.getInventory().containsKey(arrows)) return failure("no iron arrows in the inventory");
        Global.sleep((int) pace.reactionMs(random));
        if (Rs2Inventory.interact(arrows, "Wield") && Global.sleepUntil(() -> !Rs2Inventory.hasItem(arrows), 2000)) {
            return Outcome.cont();
        }
        return failure("could not wield the iron arrows");
    }

    /**
     * The varbit flips a tick or two after the action, but time-based so a slow loop does not give up early.
     * Unverified live: whether the game marks "autocast Water Strike" done on selecting the autocast or only on a cast.
     */
    private Outcome waitForMark() {
        long now = System.currentTimeMillis();
        if (confirmedAt == 0) confirmedAt = now;
        return markWaitExpired(confirmedAt, now) ? Outcome.parked(task.name() + " was not marked done by the game") : Outcome.cont();
    }

    static boolean markWaitExpired(long confirmedAt, long now) {
        return now - confirmedAt > MARK_WAIT_MS;
    }

    private Outcome failure(String why) {
        log.info("Account Starter: {}: {}", task, why);
        return ++failures >= MAX_FAILURES ? Outcome.parked(why) : Outcome.interactionFailed(why);
    }

    private Set<Integer> keep(AccountSnapshot s) {
        Set<Integer> keep = new HashSet<>(Needs.FOOD);
        for (Need n : Needs.forTask(task, s)) keep.addAll(n.getAnyOf());
        return keep;
    }
}
