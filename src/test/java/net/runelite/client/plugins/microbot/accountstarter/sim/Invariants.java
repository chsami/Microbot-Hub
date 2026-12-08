package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.Progress;
import net.runelite.client.plugins.microbot.accountstarter.logic.RewardSpace;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.RewardItem;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What must hold for any whole run, whatever order the planner picks. Each check names the rule it guards. */
public final class Invariants {
    private Invariants() {}

    /** The planner's candidates, worked out from the snapshot: the lowest open tier of each skill, chosen, not parked. */
    public static List<ApTask> candidates(AccountSnapshot s, Choices c, Decision d) {
        List<ApTask> out = new ArrayList<>();
        Set<Skill> seen = EnumSet.noneOf(Skill.class);
        for (ApTask t : ApTask.values()) {
            if (t.alternative() || s.getProgress().of(t) != TaskState.NOT_DONE || !seen.add(t.skill())) continue;
            if (c.getChosen().contains(t) && !d.getParked().containsKey(t)) out.add(t);
        }
        return out;
    }

    /** Candidates whose path has no other chosen task open: the planner must finish these before anything else. */
    public static List<ApTask> pathClosers(AccountSnapshot s, Choices c, Decision d) {
        Progress p = s.getProgress();
        return candidates(s, c, d).stream().filter(x -> c.getChosen().stream()
                .filter(o -> o.path() == x.path() && o != x).allMatch(o -> p.of(o) != TaskState.NOT_DONE)).collect(Collectors.toList());
    }

    /** The run reached DONE (not STOP, not out of steps). */
    public static void completes(Trail t) {
        assertEquals(Kind.DONE, t.terminal, "run did not finish: " + t.text());
    }

    /** Every chosen task claimed, finished paths claimed, lamps spent, the voucher fully redeemed, members rewards taken. */
    public static void finishedCleanly(Trail t, SimWorld w, Choices c) {
        completes(t);
        for (ApTask x : c.getChosen()) assertEquals(TaskState.CLAIMED, w.state(x), x + " not claimed: " + t.text());
        for (ApPath p : new ApPath[]{ApPath.COMBAT, ApPath.GATHERER}) {
            if (!c.getChosen().containsAll(ApTask.of(p))) continue;
            assertEquals(TaskState.CLAIMED, w.paths.get(p), p + " path not claimed: " + t.text());
        }
        Map<Skill, Integer> levels = w.snapshot().getLevels();
        if (Planner.lampSkill(c, levels).isPresent()) assertEquals(0, w.inventory.getOrDefault(ApTask.LAMP_ID, 0), "lamp left unspent");
        if (Planner.questLampSkill(c, levels).isPresent()) assertEquals(0, w.inventory.getOrDefault(ApTask.QUEST_LAMP_ID, 0), "quest lamps left");
        if (w.paths.get(ApPath.COMBAT) == TaskState.CLAIMED) {
            assertEquals(VoucherReward.values().length, w.vouchers.size(), "voucher rewards left: " + w.vouchers);
            assertEquals(0, w.owned(ApTask.VOUCHER_ID), "voucher item left");
        }
        assertEquals(0, RewardSpace.membersPending(w.snapshot()), "members rewards still pending");
    }

    /** Nothing was trained that the user switched off (including Prayer, Firemaking, Cooking and Hitpoints). */
    public static void noExcludedXp(SimWorld w, Choices c) {
        for (Skill s : c.getProtectedSkills()) assertEquals(0, w.xpGained.getOrDefault(s, 0), "XP gained in excluded " + s);
    }

    /**
     * Jon is visited only when the castle is on the way (memory decision 2026-11-01): the account is rejoining, a path is done,
     * a reward resolves a need, members rewards are due, the pile is claimBatch+1, nothing else is left, or the next task
     * banks anyway. Never after every task.
     */
    public static void claimsAreOnTheWay(Trail t, Choices c, int claimBatch) {
        for (Trail.Step st : t.steps) {
            if (st.decision.getKind() != Kind.CLAIM_AT_JON) continue;
            AccountSnapshot s = st.before;
            Progress p = s.getProgress();
            if (!p.isParticipating()) continue;
            long unclaimed = c.getChosen().stream().filter(x -> p.of(x) == TaskState.DONE_UNCLAIMED).count();
            boolean pathDone = c.getChosen().stream().anyMatch(x -> p.getPaths().get(x.path()) == TaskState.DONE_UNCLAIMED);
            boolean members = RewardSpace.membersPending(s) > 0;
            boolean full = unclaimed >= claimBatch + 1;
            boolean nothingElse = unclaimed > 0 && candidates(s, c, st.decision).isEmpty();
            boolean needed = rewardResolvesANeed(s, c);
            boolean bankAnyway = false;
            String prefix = "claim from Jon on the way to the bank for ";
            if (st.decision.getReason().startsWith(prefix)) {
                ApTask next = ApTask.valueOf(st.decision.getReason().substring(prefix.length()));
                List<Need> needs = Needs.forTask(next, s);
                bankAnyway = unclaimed > 0 && Planner.bankTrip(next, needs, s, c);
            }
            assertTrue(pathDone || members || full || nothingElse || needed || bankAnyway,
                    "Jon visited with no reason (unclaimed " + unclaimed + ", batch " + claimBatch + ") at " + st + ": " + t.text());
        }
    }

    private static boolean rewardResolvesANeed(AccountSnapshot s, Choices c) {
        Progress p = s.getProgress();
        Set<Integer> rewards = new java.util.HashSet<>();
        for (ApTask d : ApTask.values()) {
            if (p.of(d) == TaskState.DONE_UNCLAIMED) d.f2pRewards().stream().map(RewardItem::getItemId).forEach(rewards::add);
        }
        Set<Skill> seen = EnumSet.noneOf(Skill.class);
        for (ApTask task : ApTask.values()) {
            if (task.alternative() || p.of(task) != TaskState.NOT_DONE || !seen.add(task.skill()) || !c.getChosen().contains(task)) continue;
            for (Need n : Needs.forTask(task, s)) {
                if (n.getAnyOf().stream().mapToInt(s::owned).sum() < n.getMinimum()
                        && n.getAnyOf().stream().anyMatch(rewards::contains)) return true;
            }
        }
        return false;
    }

    /** A path down to its last open task finishes it before another path is started (Fishing 5 left behind, 1.1.27). */
    public static void pathFinishedBeforeSwitch(Trail t, Choices c) {
        for (Trail.Step st : t.steps) {
            if (st.decision.getKind() != Kind.DO_TASK || st.afterFailure) continue;
            List<ApTask> closers = pathClosers(st.before, c, st.decision);
            assertTrue(closers.isEmpty() || closers.contains(st.decision.getTask()),
                    st + " started while " + closers + " would close its path: " + t.text());
        }
    }

    /** Smart order carries on with the task the game has in focus whenever it is a candidate and no path is waiting to close. */
    public static void focusFollowed(Trail t, Choices c, PacingMode mode) {
        if (mode != PacingMode.SMART) return;
        for (Trail.Step st : t.steps) {
            if (st.decision.getKind() != Kind.DO_TASK || st.afterFailure) continue;
            ApTask focus = st.before.getGameFocus();
            if (focus == null || !pathClosers(st.before, c, st.decision).isEmpty()) continue;
            if (candidates(st.before, c, st.decision).contains(focus)) {
                assertEquals(focus, st.decision.getTask(), st + " ignored the game focus: " + t.text());
            }
        }
    }

    /** No finished work is done twice across the whole trail (the sim also refuses it when it happens). */
    public static void noRepeats(Trail t) {
        List<ApTask> done = t.tasksDone();
        assertEquals(done.size(), new java.util.HashSet<>(done).size(), "a task ran twice: " + done);
        for (Kind k : new Kind[]{Kind.STARTER_KIT, Kind.DO_QUEST}) assertTrue(t.of(k).size() <= 1, k + " ran twice: " + t.text());
        List<VoucherReward> v = t.of(Kind.REDEEM_VOUCHER).stream().map(s -> s.decision.getVoucher()).collect(Collectors.toList());
        assertEquals(v.size(), new java.util.HashSet<>(v).size(), "a voucher reward twice: " + v);
        assertNotNull(t);
    }

    public static void all(Trail t, SimWorld w, Choices c, PacingMode mode, int claimBatch) {
        finishedCleanly(t, w, c);
        noExcludedXp(w, c);
        claimsAreOnTheWay(t, c, claimBatch);
        pathFinishedBeforeSwitch(t, c);
        focusFollowed(t, c, mode);
        noRepeats(t);
    }
}
