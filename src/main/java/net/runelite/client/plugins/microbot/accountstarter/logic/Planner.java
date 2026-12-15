package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.ArrayList;
import java.util.Set;
import java.util.EnumSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.LongUnaryOperator;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.RewardItem;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;

public final class Planner {
    private static final Skill[] LAMP_ORDER = {Skill.FISHING, Skill.WOODCUTTING, Skill.MINING};
    public static final String REJOIN = "rejoin Adventure Paths at Adventurer Jon";
    public static final String OPTED_OUT = "account is not taking part in Adventure Paths (it opted out, or told the Gielinor Guide it is experienced and is never eligible): "
            + "if it opted out, turn on Rejoin Adventure Paths or talk to Adventurer Jon and rejoin";

    private Planner() {}

    public static Optional<Skill> lampSkill(Choices c, Map<Skill, Integer> levels) {
        Skill best = null;
        for (Skill s : LAMP_ORDER) {
            boolean chosen = c.getChosen().stream().anyMatch(t -> t.skill() == s);
            if (!chosen || c.getProtectedSkills().contains(s)) continue;
            if (best == null || levels.getOrDefault(s, 1) < levels.getOrDefault(best, 1)) best = s;
        }
        return Optional.ofNullable(best);
    }

    public static Optional<Skill> questLampSkill(Choices c, Map<Skill, Integer> levels) {
        for (Set<Skill> group : List.of(RANGED_MAGIC, MELEE)) {
            Optional<Skill> best = group.stream()
                    .filter(s -> c.getChosen().stream().anyMatch(t -> t.skill() == s) && !c.getProtectedSkills().contains(s))
                    .min(Comparator.comparingInt(s -> levels.getOrDefault(s, 1)));
            if (best.isPresent()) return best;
        }
        return Optional.empty();
    }

    static final Set<Skill> MELEE = EnumSet.of(Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE);
    static final Set<Skill> RANGED_MAGIC = EnumSet.of(Skill.RANGED, Skill.MAGIC);
    public static final String MELEE_FIRST = "waits for the chosen melee tasks";
    private static final double SUPPLY_WEIGHT = 3.0;
    /** The outlaws are level 6-8 and hit for 2: melee 5 (about 11 HP) plus food is enough. */
    public static final int QUEST_MELEE = 5;

    /** The mage fight needs Ranged XP and the warrior fight Magic XP: a protected one means the quest cannot be done. */
    public static String questSkipReason(Choices c) {
        for (Skill sk : RANGED_MAGIC) {
            if (c.getProtectedSkills().contains(sk)) {
                return "Mudfoot's Big Adventure skipped: its fights need Ranged and Magic XP and " + sk.getName() + " is protected";
            }
        }
        // the ranger only takes stab damage: Stab, Lunge or Block, never Controlled
        Set<Skill> prot = c.getProtectedSkills();
        if (!XpGuard.allowed(Action.MELEE_ACCURATE, prot) && !XpGuard.allowed(Action.MELEE_AGGRESSIVE, prot)
                && !XpGuard.allowed(Action.MELEE_DEFENSIVE, prot)) {
            return "Mudfoot's Big Adventure skipped: its ranger fight needs a stab style and every melee style would give protected XP";
        }
        return null;
    }

    /** True when planning with Harlan's cooldown over would find work: only his 30-minute wait is in the way. */
    public static boolean harlanBlocks(AccountSnapshot s, Choices c, PacingMode m, PlannerTuning t, long nowMs,
                                       ToIntFunction<ApTask> tilesFromHere) {
        if (s.isHarlanReady() || s.isMudfootToDo()) return false;
        Kind k = next(s.toBuilder().harlanReady(true).build(), c, m, new PlannerMemory(), t, nowMs, new Random(), false, 0,
                id -> 0, tilesFromHere).getKind();
        return k != Kind.STOP && k != Kind.WAIT && k != Kind.DONE;
    }

    static boolean questDue(AccountSnapshot s, Choices c, boolean meleeLeft) {
        if (!s.isMudfootToDo() || meleeLeft || questSkipReason(c) != null) return false;
        // a quest parked for retry stays due even once the Ranged and Magic tasks are done
        if (s.isQuestLatched()) return true;
        boolean rangedOrMagic = c.getChosen().stream()
                .anyMatch(x -> RANGED_MAGIC.contains(x.skill()) && s.getProgress().of(x) == TaskState.NOT_DONE);
        // a melee skill switched off cannot be trained, so it does not gate the quest (sim 2026-12-08)
        return rangedOrMagic && MELEE.stream().filter(sk -> !c.getProtectedSkills().contains(sk))
                .allMatch(sk -> s.getLevels().getOrDefault(sk, 1) >= QUEST_MELEE);
    }

    public static Decision questOnly(AccountSnapshot s, boolean lampPicked) {
        Map<ApTask, String> none = Collections.emptyMap();
        if (!s.isLoggedIn()) return d(Kind.WAIT, null, null, "not logged in", none);
        if (lampPicked && s.carried(ApTask.QUEST_LAMP_ID) > 0 && !s.getSetAside().contains(ApTask.QUEST_LAMP_ID)) return d(Kind.USE_LAMP, null, null, "spend the quest lamps", none);
        if (s.isMudfootToDo()) return d(Kind.DO_QUEST, null, null, "Mudfoot's Big Adventure", none);
        return d(Kind.DONE, null, null, "Mudfoot's Big Adventure is complete", none);
    }

    public static Decision next(AccountSnapshot s, Choices c, PacingMode m, PlannerMemory mem, PlannerTuning t, long nowMs,
                                Random r, boolean buyAllowed, int budgetLeft, LongUnaryOperator guidePrice,
                                ToIntFunction<ApTask> tilesFromHere) {
        return next(s, c, m, mem, t, nowMs, r, buyAllowed, budgetLeft, guidePrice, tilesFromHere, false);
    }

    /** questLampPicked: the user named a quest lamp skill, so the lamps are spent even when the build has no Ranged/Magic/melee task. */
    public static Decision next(AccountSnapshot s, Choices c, PacingMode m, PlannerMemory mem, PlannerTuning t, long nowMs,
                                Random r, boolean buyAllowed, int budgetLeft, LongUnaryOperator guidePrice,
                                ToIntFunction<ApTask> tilesFromHere, boolean questLampPicked) {
        if (!s.isLoggedIn()) return d(Kind.WAIT, null, null, "not logged in", Collections.emptyMap());
        Progress p = s.getProgress();
        // ironmen cannot see Jon, so rejoining is never an option for them
        if (p.isIronman()) return d(Kind.STOP, null, null, "ironmen cannot do Adventure Paths", Collections.emptyMap());
        if (!p.isParticipating()) {
            return s.isOptInAllowed()
                    ? d(Kind.CLAIM_AT_JON, null, null, REJOIN, Collections.emptyMap())
                    : d(Kind.STOP, null, null, OPTED_OUT, Collections.emptyMap());
        }

        boolean kitToOpen = ApTask.STARTER_KIT_IDS.stream().anyMatch(id -> s.carried(id) > 0);
        boolean nearJon = s.getLocation() != null && s.getLocation().getPlane() == ApTask.JON_TILE.getPlane()
                && s.getLocation().distanceTo2D(ApTask.JON_TILE) <= 35;
        if ((kitToOpen || !s.isStarterKitClaimed() && (s.isBankKnown() || nearJon))
                && c.getChosen().stream().anyMatch(x -> x.path() != ApPath.GATHERER)) {
            return d(Kind.STARTER_KIT, null, null, "claim the starter kit", Collections.emptyMap());
        }

        boolean meleeLeft = c.getChosen().stream().anyMatch(x -> MELEE.contains(x.skill()) && p.of(x) == TaskState.NOT_DONE);
        // declaration order is ascending target
        Map<ApTask, String> parked = new EnumMap<>(ApTask.class);
        Map<ApTask, List<Need>> needs = new LinkedHashMap<>();
        Map<ApTask, List<Resolution>> res = new LinkedHashMap<>();
        // shop sources (Aubury, Lowe) spend coins too, so the spending limit caps what the needs may count on
        AccountSnapshot shopView = s.toBuilder().coins(Math.max(0, Math.min(s.getCoins(), budgetLeft))).build();
        List<Skill> seen = new ArrayList<>();
        // a chosen tier waiting behind the unfinished tier below it
        Map<ApTask, ApTask> blocked = new LinkedHashMap<>();
        Map<Skill, ApTask> lowest = new EnumMap<>(Skill.class);
        for (ApTask task : ApTask.values()) {
            // an account with an alternative path trains its tasks instead of the Combat path's
            if (task.alternative() ? !p.altPathsActive().contains(task.path()) : task.path() == ApPath.COMBAT && p.isAltPaths()) continue;
            // the game opens one tier per skill at a time: a tier waits until the one below it is done, chosen or not
            if (p.of(task) != TaskState.NOT_DONE) continue;
            if (seen.contains(task.skill())) {
                if (c.getChosen().contains(task)) blocked.put(task, lowest.get(task.skill()));
                continue;
            }
            seen.add(task.skill());
            lowest.put(task.skill(), task);
            if (!c.getChosen().contains(task)) continue;
            if (meleeLeft && RANGED_MAGIC.contains(task.skill())) {
                parked.put(task, MELEE_FIRST);
                continue;
            }
            if (task.kind() == ApTask.Kind.AUTOCAST && s.getLevels().getOrDefault(task.skill(), 1) < task.target()) {
                parked.put(task, "needs " + task.skill().getName() + " " + task.target());
                continue;
            }
            if (task.kind() == ApTask.Kind.EQUIP && s.owned(GearPlan.IRON_ARROWS) == 0) {
                parked.put(task, "needs iron arrows (Ranger path Ranged 5 reward)");
                continue;
            }
            List<Need> ns = Needs.forTask(task, shopView);
            needs.put(task, ns);
            res.put(task, NeedResolver.resolveAll(ns, s, buyAllowed, budgetLeft, guidePrice, t.getBuyBuffer()));
        }
        List<ApTask> candidates = new ArrayList<>();
        for (ApTask task : res.keySet()) {
            Optional<Resolution> park = res.get(task).stream().filter(x -> x.getKind() == Resolution.Kind.PARK).findFirst();
            if (park.isPresent()) parked.put(task, park.get().getReason());
            else candidates.add(task);
        }

        long unclaimed = c.getChosen().stream().filter(x -> p.of(x) == TaskState.DONE_UNCLAIMED).count();
        boolean pathUnclaimed = Arrays.stream(ApPath.values()).anyMatch(path ->
                p.getPaths().getOrDefault(path, TaskState.NOT_DONE) == TaskState.DONE_UNCLAIMED
                        && c.getChosen().stream().anyMatch(x -> x.path() == path));
        // parked and unchosen tasks count: Jon hands over every earned reward
        boolean unparks = res.values().stream().flatMap(List::stream).anyMatch(x -> x.getKind() == Resolution.Kind.CLAIM_REWARD);
        boolean membersDue = RewardSpace.membersPending(s) > 0;
        // Jon is visited when the castle is on the way: a reward is needed, a path is done, the account's pile is full,
        // or nothing else is left; otherwise the next task decides (below) whether a bank trip, and so Jon, is due anyway
        boolean pileFull = unclaimed >= t.getClaimBatch() + 1;
        // a failed claim is parked: training carries on and Jon is tried again when the park ends
        if (!s.isClaimParked() && (pathUnclaimed || unparks || membersDue || pileFull || (unclaimed > 0 && candidates.isEmpty()))) {
            return d(Kind.CLAIM_AT_JON, null, null, "claim finished rewards from Jon", parked);
        }

        Optional<Skill> lamp = lampSkill(c, s.getLevels());
        if (lamp.isPresent() && s.carried(ApTask.LAMP_ID) > 0 && !s.getSetAside().contains(ApTask.LAMP_ID)) {
            return d(Kind.USE_LAMP, null, null, "spend the lamp on " + lamp.get(), parked);
        }
        // antique lamps cannot be banked, so only carried ones count
        if (s.carried(ApTask.QUEST_LAMP_ID) > 0 && !s.getSetAside().contains(ApTask.QUEST_LAMP_ID)
                && (questLampPicked || questLampSkill(c, s.getLevels()).isPresent())) {
            return d(Kind.USE_LAMP, null, null, "spend the quest lamps", parked);
        }
        if (s.owned(ApTask.VOUCHER_ID) > 0) {
            VoucherReward[] all = VoucherReward.values();
            for (int i = 0; i < all.length; i++) {
                VoucherReward v = all[(i + t.getVoucherStart()) % all.length];
                if (!p.getVoucherClaimed().contains(v) && !s.getVoucherSetAside().contains(v)) {
                    return d(Kind.REDEEM_VOUCHER, null, v, "claim the voucher reward from " + v.npcName(), parked);
                }
            }
        }

        if (questDue(s, c, meleeLeft)) {
            return d(Kind.DO_QUEST, null, null, "Mudfoot's Big Adventure: a bow, a staff, runes and coins", parked);
        }

        if (candidates.isEmpty()) {
            if (finished(s, c)) {
                return d(Kind.DONE, null, null, "everything chosen is done and claimed"
                        + (anyMembersLeft(p) ? " (members rewards are waiting: they need a members world and membership)" : ""), parked);
            }
            String why = stopReason(parked, blocked);
            return d(Kind.STOP, null, null, why, parked);
        }

        boolean voucherEarned = p.getPaths().getOrDefault(ApPath.COMBAT, TaskState.NOT_DONE) != TaskState.NOT_DONE;
        Map<ApTask, Double> score = new LinkedHashMap<>();
        for (ApTask task : candidates) {
            double sc = 0;
            if (unlocksAnother(task, res, needs)) sc += 3.0;
            if (task.path() == ApPath.COMBAT && !voucherEarned && lastCombat(task, c, p)) sc += 2.0;
            sc -= remainingXp(task, s) / 2000.0;
            sc -= tilesFromHere.applyAsInt(task) / 200.0;
            if (task.skill() == mem.getLastSkill()) sc -= 1.5;
            if (RANGED_MAGIC.contains(task.skill())) sc += SUPPLY_WEIGHT * supplyShare(needs.get(task), s);
            sc += t.getNoise() * r.nextGaussian();
            score.put(task, sc);
        }

        ApTask current = mem.getCurrentTask();
        boolean keep = current != null && candidates.contains(current) && (m != PacingMode.MIX_IT_UP || nowMs < mem.getBlockEndsAtMs());
        // a path down to its last task is finished first: its reward (the Gatherer lamp) is a step away, and a player
        // would not leave one 5-minute task hanging for hours (live 2026-12-08: Fishing 5 left behind after Mining 5)
        ApTask closer = keep ? null : candidates.stream().filter(x -> lastOfPath(x, c, p)).findFirst().orElse(null);
        boolean nothingDone = c.getChosen().stream().allMatch(x -> p.of(x) == TaskState.NOT_DONE);
        ApTask pick = keep ? current : closer != null ? closer : pick(m, candidates, score, mem, t, nowMs, r, s.getGameFocus(), nothingDone);
        mem.setLastSkill(pick.skill());
        mem.setCurrentTask(pick);
        // a task already under way is never broken off for Jon; only a new pick that must bank takes him on the way
        // once enough rewards have built up (at least 2, or claimBatch), avoiding a Jon detour after every single task
        int onTheWayBatch = Math.max(2, t.getClaimBatch());
        if (unclaimed >= onTheWayBatch && !keep && !s.isClaimParked() && bankTrip(pick, needs.get(pick), s, c)) {
            return d(Kind.CLAIM_AT_JON, null, null, "claim from Jon on the way to the bank for " + pick.name(), parked);
        }
        return d(Kind.DO_TASK, pick, null, "next: " + pick.name(), parked);
    }

    /** Every other chosen task of this task's path is done: finishing this one completes the path. */
    static boolean lastOfPath(ApTask task, Choices c, Progress p) {
        return c.getChosen().stream().filter(x -> x.path() == task.path() && x != task)
                .allMatch(x -> p.of(x) != TaskState.NOT_DONE);
    }

    /** The path's next open task after this one, in the game's focus order (wrapping), or null. */
    static ApTask nextInPath(ApTask from, List<ApTask> cands) {
        int n = ApTask.values().length + 1;
        return cands.stream().filter(x -> !x.alternative() && x.path() == from.path() && x.focusIndex() > 0)
                .min(Comparator.comparingInt(x -> Math.floorMod(x.focusIndex() - from.focusIndex() - 1, n)))
                .orElse(null);
    }

    /** The task cannot start from the bag: a need is below its minimum (not a food top-up) or a piece of gear is banked. */
    public static boolean bankTrip(ApTask task, List<Need> needs, AccountSnapshot s, Choices c) {
        for (Need n : needs == null ? List.<Need>of() : needs) {
            int carried = n.getAnyOf().stream().mapToInt(s::carried).sum();
            int owned = n.getAnyOf().stream().mapToInt(s::owned).sum();
            if (carried < Math.min(n.getMinimum(), owned)) return true;
        }
        return LoopRules.gearPicks(task, s, c).stream().anyMatch(id -> s.carried(id) == 0 && s.owned(id) > 0);
    }

    /** Names what is in the way; "waiting for rewards" only when nothing is parked or blocked. */
    static String stopReason(Map<ApTask, String> parked, Map<ApTask, ApTask> blocked) {
        List<String> parts = parked.entrySet().stream().map(e -> e.getKey().name() + ": " + e.getValue()).collect(Collectors.toList());
        blocked.forEach((hi, lo) -> parts.add(hi.name() + ": blocked behind "
                + (parked.containsKey(lo) ? "parked " : "unfinished ") + lo.name()));
        return parts.isEmpty() ? "waiting for rewards" : String.join("; ", parts);
    }

    /** Chance in SMART mode to weave across paths after finishing a task instead of staying locked to OSRS's Combat focus. */
    private static final double SMART_MIX_CHANCE = 0.30;

    private static ApTask pick(PacingMode m, List<ApTask> cands, Map<ApTask, Double> score, PlannerMemory mem, PlannerTuning t,
                               long now, Random r, ApTask gameFocus, boolean nothingDone) {
        // the game moves the focus to the path's next task: a player carries on with it instead of reopening the panel.
        // Right after a task finishes the focus can still name it for a tick, so its path's next task stands in
        if (gameFocus != null && !cands.contains(gameFocus)) gameFocus = nextInPath(gameFocus, cands);
        boolean follow = gameFocus != null;
        switch (m) {
            case WHOLE_SET:
                for (ApTask x : cands) if (x.skill() == mem.getLastSkill()) return x;
                return smart(cands, score, r);
            case PATH_BY_PATH: {
                List<ApTask> g = cands.stream().filter(x -> x.path() == ApPath.GATHERER).collect(Collectors.toList());
                if (follow && (g.isEmpty() || g.contains(gameFocus))) return gameFocus;
                return smart(g.isEmpty() ? cands : g, score, r);
            }
            case MIX_IT_UP: {
                if (mem.getLastSkill() != null && now < mem.getBlockEndsAtMs()) {
                    for (ApTask x : cands) if (x.skill() == mem.getLastSkill()) return x;
                }
                List<ApTask> other = cands.stream().filter(x -> x.skill() != mem.getLastSkill()).collect(Collectors.toList());
                List<ApTask> from = other.isEmpty() ? cands : other;
                long span = Math.max(0, t.getBlockMaxMs() - t.getBlockMinMs());
                mem.setBlockEndsAtMs(now + t.getBlockMinMs() + (long) (r.nextDouble() * span));
                return from.get(r.nextInt(from.size()));
            }
            default: {
                // Fresh accounts default to Combat focus in OSRS; let each account's personality roll Gatherer vs Combat first
                if (nothingDone && mem.getLastSkill() == null && t.isGatherFirst()) {
                    List<ApTask> g = cands.stream().filter(x -> x.path() == ApPath.GATHERER).collect(Collectors.toList());
                    if (!g.isEmpty()) return smart(g, score, r);
                }
                // After finishing a task, occasionally weave across paths instead of doing all 15 Combat tasks straight
                if (follow && mem.getLastSkill() != null && r.nextDouble() < SMART_MIX_CHANCE) {
                    return smart(cands, score, r);
                }
                return follow ? gameFocus : smart(cands, score, r);
            }
        }
    }

    private static ApTask smart(List<ApTask> cands, Map<ApTask, Double> score, Random r) {
        if (cands.size() == 1) return cands.get(0);
        List<ApTask> top = cands.stream().sorted(Comparator.comparingDouble((ApTask x) -> score.get(x)).reversed())
                .limit(3).collect(Collectors.toList());
        double min = score.get(top.get(top.size() - 1));
        double roll = r.nextDouble() * top.stream().mapToDouble(x -> score.get(x) - min + 0.5).sum();
        for (ApTask x : top) {
            roll -= score.get(x) - min + 0.5;
            if (roll < 0) return x;
        }
        return top.get(0);
    }

    static double supplyShare(List<Need> needs, AccountSnapshot s) {
        double share = 1;
        for (Need n : needs == null ? List.<Need>of() : needs) {
            if (n.getQuantity() <= 0 || n.getFree() == FreeSource.CATCH_AND_COOK) continue;
            long have = n.getAnyOf().stream().mapToLong(s::owned).sum();
            share = Math.min(share, Math.min(1.0, (double) have / n.getQuantity()));
        }
        return share;
    }

    private static double remainingXp(ApTask task, AccountSnapshot s) {
        int level = s.getLevels().getOrDefault(task.skill(), 1);
        if (level >= task.target()) return 0;
        int have = s.getXp().getOrDefault(task.skill(), Experience.getXpForLevel(level));
        return Math.max(0, Experience.getXpForLevel(task.target()) - have);
    }

    private static boolean lastCombat(ApTask task, Choices c, Progress p) {
        return c.getChosen().stream().noneMatch(o -> o != task && o.path() == ApPath.COMBAT && p.of(o) == TaskState.NOT_DONE);
    }

    private static boolean unlocksAnother(ApTask task, Map<ApTask, List<Resolution>> res, Map<ApTask, List<Need>> needs) {
        for (Map.Entry<ApTask, List<Need>> e : needs.entrySet()) {
            if (e.getKey() == task) continue;
            List<Need> ns = e.getValue();
            for (int i = 0; i < ns.size(); i++) {
                Resolution.Kind k = res.get(e.getKey()).get(i).getKind();
                if (k != Resolution.Kind.PARK && k != Resolution.Kind.BUY) continue;
                for (RewardItem ri : task.f2pRewards()) {
                    if (ns.get(i).getAnyOf().contains(ri.getItemId())) return true;
                }
            }
        }
        return false;
    }

    private static boolean anyMembersLeft(Progress p) {
        return Arrays.stream(ApTask.values()).anyMatch(p::membersLeft) || Arrays.stream(ApPath.values()).anyMatch(p::membersLeft);
    }

    /** Claimed vouchers plus the ones set aside after a failure: neither is offered again. */
    private static Set<VoucherReward> voucherDone(AccountSnapshot s, Progress p) {
        Set<VoucherReward> done = new HashSet<>(p.getVoucherClaimed());
        done.addAll(s.getVoucherSetAside());
        return done;
    }

    private static boolean finished(AccountSnapshot s, Choices c) {
        // members rewards only hold DONE back where they can be claimed
        if (RewardSpace.membersPending(s) > 0) return false;
        Progress p = s.getProgress();
        if (c.getChosen().stream().anyMatch(x -> p.of(x) != TaskState.CLAIMED)) return false;
        for (ApPath path : ApPath.values()) {
            // a path only completes when all its tasks are chosen
            if (!c.getChosen().containsAll(ApTask.of(path))) continue;
            if (p.getPaths().getOrDefault(path, TaskState.NOT_DONE) != TaskState.CLAIMED) return false;
            // the voucher is taken after the last reward: once it is gone (bank checked) the redemption is over
            if (path == ApPath.COMBAT && (s.owned(ApTask.VOUCHER_ID) > 0 || !s.isBankKnown()) && !voucherDone(s, p).containsAll(Arrays.asList(VoucherReward.values()))) return false;
        }
        return true;
    }

    private static Decision d(Kind k, ApTask t, VoucherReward v, String reason, Map<ApTask, String> parked) {
        return new Decision(k, t, v, reason, parked);
    }
}
