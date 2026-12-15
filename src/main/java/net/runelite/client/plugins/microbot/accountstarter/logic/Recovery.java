package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;
import net.runelite.client.plugins.microbot.accountstarter.run.MudfootActivity;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;

/**
 * Settles every activity outcome and owns every recovery budget of one account's run. Pure: no game calls, the script
 * does the side effects ({@link Verdict}). Budgets are keyed by objective (the decision's kind and task or voucher), so a
 * rebuilt activity, a replan, a watchdog strike or a logout cannot reset them; only progress seen in a snapshot does.
 */
@Slf4j
public final class Recovery {
    public static final int QUEST_TRIES = 3;
    /** Tries of a kit, lamp or voucher step before a failure stops the run. */
    public static final int STEP_TRIES = 3;
    /** Times a parked task (or the parked Jon claim) is brought forward when nothing else is left to do. */
    public static final int EARLY_RETRIES = 3;
    /** Replans of one objective with no progress in between before it is parked (U3). */
    public static final int REPLANS_WITHOUT_PROGRESS = 4;
    /**
     * Failed interactions of one objective with no progress in between before it is parked. A backstop above the
     * activities' own caps (3-5 per instance, at most 5 instances by the replan cap), for counters that reset locally.
     */
    public static final int FAILURES_WITHOUT_PROGRESS = 25;
    /** Parks of the Jon claim before the claim is left for the rest of the session. */
    public static final int CLAIM_PARKS = LoopRules.MAX_PARKS;

    /** What the script does with the activity: keep it, ask the planner (keeping it if picked again), drop it then ask, drop it, stop. */
    public enum Verdict { KEEP, PLAN, REPLAN, CLEAR, STOP }

    /** The activity kinds whose outcome is settled their own way. */
    public enum Source { OTHER, LAMP, FOOD_RUN }

    @Value
    public static class Attempt {
        Decision decision;
        Source source;
        /** LAMP only. */
        int lampId;
        /** Jon gave no members reward (JonActivity.isMembersStalled). */
        boolean membersStalled;
        /** When the step started; COMPLETED steps are checked against it. */
        AccountSnapshot before;
        /** Now (read again after a COMPLETED step's short wait). */
        AccountSnapshot after;
        boolean questOnly;
    }

    @Value
    public static class Settled {
        Verdict verdict;
        String reason;
    }

    private static final class Budget {
        Object mark;
        int failures;
        int replans;
    }

    private final Map<ApTask, String> parked = Collections.synchronizedMap(new EnumMap<>(ApTask.class));
    private final Map<ApTask, Long> parkedUntil = new ConcurrentHashMap<>();
    private final Map<ApTask, Integer> earlyRetries = new EnumMap<>(ApTask.class);
    private final Map<ApTask, Integer> parkCounts = new EnumMap<>(ApTask.class);
    private final Map<ApTask, Integer> parkXp = new EnumMap<>(ApTask.class);
    private final Map<Decision.Kind, Integer> stepFails = new EnumMap<>(Decision.Kind.class);
    private final Map<String, Budget> budgets = new HashMap<>();
    /** Lamp id -> when the planner may try it again; Long.MAX_VALUE once it failed STEP_TRIES times or cannot be used. */
    private final Map<Integer, Long> lampsSetAside = new ConcurrentHashMap<>();
    private final Map<Integer, Integer> lampFails = new ConcurrentHashMap<>();
    /** Voucher rewards whose redemption failed this session; the planner tries the next one. */
    private final Set<VoucherReward> vouchersSetAside = ConcurrentHashMap.newKeySet();
    /** Jon gave no members reward this session: members rewards stop counting as pending so the run can finish. */
    @Getter
    private volatile boolean membersBlocked;
    private int questParks;
    /** The quest stage at the last park: parks at different stages are unrelated, so the count starts again. */
    private int questParkStage = -1;
    private volatile long questRetryAt;
    private volatile boolean questLatched;
    private volatile boolean questGaveUp;
    /** Why the quest was given up this session, or null. */
    @Getter
    private volatile String questGaveUpReason;
    /** The game's own "quest still to do", before the retry hold is applied. */
    @Getter
    private volatile boolean questPending;
    private volatile long foodBlockedUntil;
    private volatile boolean wantsFood;
    private Decision.Kind lastStepKind;
    private String lastStepFingerprint;
    private int claimParks;
    private int claimEarly;
    private volatile long claimParkedUntil;
    /** Free slots when the claim was parked; more room later gives the claim one more chance. */
    private int claimParkFree = -1;
    private boolean claimRoomRetried;
    private volatile String claimReason;
    @Getter
    private volatile boolean recovering;
    @Getter
    private volatile String lastExpected = "-";
    @Getter
    private volatile String lastObserved = "-";
    @Getter
    private volatile String lastRecovery = "-";

    /** The budgets' view on the snapshot: the script's read() passes every snapshot through here. */
    public AccountSnapshot overlay(AccountSnapshot base, long now, boolean questAllowed) {
        questPending = base.isMudfootToDo() && questAllowed && !questGaveUp;
        Set<Integer> lamps = lampsSetAside.entrySet().stream().filter(e -> now < e.getValue()).map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        AccountSnapshot s = base.toBuilder().setAside(Set.copyOf(lamps)).voucherSetAside(Set.copyOf(vouchersSetAside))
                .membersBlocked(membersBlocked)
                // a parked quest waits its turn: the planner carries on with other work meanwhile
                .mudfootToDo(questPending && now >= questRetryAt).questLatched(questLatched)
                .foodBlocked(base.isFoodBlocked() || now < foodBlockedUntil).wantsFood(base.isWantsFood() || wantsFood)
                .claimParked(claimStillParked(base, now)).build();
        if (wantsFood && Needs.edible(s) > 0) wantsFood = false;
        return s;
    }

    /** A parked claim un-parks once when the bag gains room (a full bag is the usual cause); later parks hold. */
    private boolean claimStillParked(AccountSnapshot base, long now) {
        if (now >= claimParkedUntil) {
            claimParkFree = -1;
            return false;
        }
        if (claimParkFree < 0) claimParkFree = base.getFreeSlots();
        else if (base.getFreeSlots() > claimParkFree && !claimRoomRetried) {
            claimRoomRetried = true;
            claimParkedUntil = 0;
            claimParkFree = -1;
            log.info("Account Starter: the bag has more room; trying Jon's claim again");
            return false;
        }
        return true;
    }

    /** A new activity started: what the last one expected and observed no longer applies. */
    public void newAttempt() {
        recovering = false;
        lastExpected = lastObserved = lastRecovery = "-";
    }

    /** A COMPLETED step of this decision is checked against the snapshot, after a short wait for varbits to land. */
    public static boolean checksStep(Decision d, Source source) {
        return d != null && d.getTask() == null && source != Source.FOOD_RUN;
    }

    public Settled settle(Attempt a, Outcome o, long now, Random random) {
        Decision d = a.getDecision();
        switch (o.getCause()) {
            case WAITING:
                return keep();
            case PROGRESS:
                return o.getKind() == Outcome.Kind.NATURAL_POINT ? settled(Verdict.PLAN, o.getReason()) : keep();
            case INTERACTION_FAILED:
            case NAVIGATION_FAILED: {
                Budget b = budget(d, a.getAfter());
                if (b == null || ++b.failures < FAILURES_WITHOUT_PROGRESS) return keep();
                return park(a, Outcome.parked(objective(d) + ": " + b.failures + " failed tries with no progress (last: "
                        + o.getReason() + "); tried again later"), now, random);
            }
            case MISSING_PREREQUISITE:
            case RECOVERY_REQUIRED: {
                if (o.isFood()) wantsFood = true;
                Budget b = budget(d, a.getAfter());
                if (b != null && ++b.replans > REPLANS_WITHOUT_PROGRESS) {
                    return park(a, Outcome.parked(objective(d) + ": planned again " + REPLANS_WITHOUT_PROGRESS
                            + " times with no progress (last: " + o.getReason() + "); tried again later"), now, random);
                }
                return settled(o.isReplan() ? Verdict.REPLAN : Verdict.PLAN, o.getReason());
            }
            case CANCELLED:
                return settled(Verdict.CLEAR, o.getReason());
            case UNSAFE:
                return settled(Verdict.STOP, o.getReason());
            case COMPLETED:
                return completed(a, o, now, random);
            default:
                return park(a, o, now, random);
        }
    }

    private Settled completed(Attempt a, Outcome o, long now, Random random) {
        log.info("Account Starter: done: {}", o.getReason());
        Decision d = a.getDecision();
        AccountSnapshot after = a.getAfter();
        if (d == null || d.getTask() != null) {
            // only a change disarms the repeat guard: a focus glance between two no-op claims must not (X4)
            if (lastStepFingerprint == null || !LoopRules.fingerprint(after).equals(lastStepFingerprint)) lastStepKind = null;
            return clear(o);
        }
        // a pre-quest food run changes little in the fingerprint and is not the step itself
        if (a.getSource() == Source.FOOD_RUN) {
            // finished but still short (no spot, nothing caught): no repeat-stop for it, so hold food runs off instead
            if (Needs.edible(after) < MudfootActivity.MIN_FOOD) {
                foodBlockedUntil = now + LoopRules.PARK_RETRY_MS + random.nextInt(LoopRules.PARK_RETRY_SPREAD_MS);
            }
            return clear(o);
        }
        AccountSnapshot before = a.getBefore();
        // Jon giving no members reward is not a failed step: stop asking for them, carry on with the rest
        boolean membersStall = d.getKind() == Decision.Kind.CLAIM_AT_JON
                && (a.isMembersStalled() || StepCheck.membersOnlyNoRise(before, after));
        if (membersStall && !membersBlocked) {
            membersBlocked = true;
            log.info("Account Starter: Jon gave no members reward; not asking again this session");
        }
        String bad = membersStall ? null : StepCheck.mismatch(d, before, after);
        if (bad != null && d.getKind() == Decision.Kind.REDEEM_VOUCHER && d.getVoucher() != null) {
            log.info("Account Starter: voucher {} set aside for this session: {}", d.getVoucher(), bad);
            vouchersSetAside.add(d.getVoucher());
            return clear(o);
        }
        if (bad != null) {
            int at = bad.indexOf("; observed ");
            lastExpected = at < 0 ? bad : bad.substring(0, at);
            lastObserved = at < 0 ? "-" : bad.substring(at + 2);
            int fails = stepFails.merge(d.getKind(), 1, Integer::sum);
            log.info("Account Starter: {} reported done but {}", d.getKind(), bad);
            if (fails >= STEP_TRIES) {
                String why = d.getKind() + " did not change anything " + STEP_TRIES + " times: " + bad;
                if (claimParkable(d, after)) {
                    stepFails.remove(d.getKind());
                    return parkClaim(Outcome.parked(why), now, random);
                }
                return settled(Verdict.STOP, why);
            }
            recovering = true;
            lastRecovery = "retry " + fails + "/" + STEP_TRIES;
            return clear(o);
        }
        stepFails.remove(d.getKind());
        recovering = false;
        if (d.getKind() == Decision.Kind.CLAIM_AT_JON) {
            claimReason = null;
            claimParks = 0;
            claimParkedUntil = 0;
            claimRoomRetried = false;
        }
        String fp = LoopRules.fingerprint(after);
        if (LoopRules.repeatsWithoutProgress(lastStepKind, lastStepFingerprint, d.getKind(), fp)) {
            return settled(Verdict.STOP, d.getKind() == Decision.Kind.CLAIM_AT_JON
                    ? "Jon gave nothing twice; the rewards left may need a members world"
                    : d.getKind() + " finished twice without changing anything");
        }
        lastStepKind = d.getKind();
        lastStepFingerprint = fp;
        return clear(o);
    }

    /** BLOCKED, UNAVAILABLE and the budgets' own parks: the activity ends, and what happens next depends on what it was. */
    private Settled park(Attempt a, Outcome o, long now, Random random) {
        Decision d = a.getDecision();
        // Jon: opted out, or did not take the account back. Nothing else can be done for it (was a reason-text match, D2)
        if (o.getCause() == Outcome.Cause.UNAVAILABLE && d != null
                && (d.getKind() == Decision.Kind.CLAIM_AT_JON || d.getKind() == Decision.Kind.STARTER_KIT)) {
            return settled(Verdict.STOP, o.getReason());
        }
        if (a.getSource() == Source.LAMP) {
            // one transient failure must not shelve the lamps for the session: retry later, up to STEP_TRIES failures
            int fails = lampFails.merge(a.getLampId(), 1, Integer::sum);
            long until = fails >= STEP_TRIES ? Long.MAX_VALUE : LoopRules.retryAtMs(o, now, random).orElse(Long.MAX_VALUE);
            lampsSetAside.put(a.getLampId(), until);
            log.info("Account Starter: lamp {} set aside {}, carrying on: {}", a.getLampId(),
                    until == Long.MAX_VALUE ? "for this session" : "for " + (until - now) / 60_000 + " min", o.getReason());
            return clear(o);
        }
        if (a.getSource() == Source.FOOD_RUN) {
            log.info("Account Starter: no food runs for a while: {}", o.getReason());
            foodBlockedUntil = LoopRules.retryAtMs(o, now, random).orElse(Long.MAX_VALUE);
            wantsFood = false;
            return clear(o);
        }
        if (d != null && d.getTask() != null) {
            ApTask task = d.getTask();
            log.info("Account Starter: parked {}: {}", task, o.getReason());
            parked.put(task, o.getReason());
            int xp = task.skill() == null ? 0 : a.getAfter().getXp().getOrDefault(task.skill(), 0);
            int parks = LoopRules.parkCount(parkCounts.getOrDefault(task, 0), parkXp.getOrDefault(task, 0), xp);
            parkCounts.put(task, parks);
            parkXp.put(task, xp);
            // an UNAVAILABLE outcome has no retry time, and a task parked this often stays parked for the run
            if (parks < LoopRules.MAX_PARKS) {
                LoopRules.retryAtMs(o, now, random).ifPresent(t -> parkedUntil.put(task, t));
            }
            lastRecovery = o.getCause() == Outcome.Cause.UNAVAILABLE ? "unavailable, no retry" : "parked, retry later";
            return clear(o);
        }
        if (d != null && d.getKind() == Decision.Kind.DO_QUEST) {
            int stage = a.getAfter() == null ? -1 : a.getAfter().getQuestStage();
            // 0 (unloaded mid-quest), odd and out-of-range reads are unknown: the last known stage's count carries on
            if (knownQuestStage(stage) && stage != questParkStage) {
                questParkStage = stage;
                questParks = 0;
            }
            if (++questParks < QUEST_TRIES) {
                long delay = LoopRules.questRetryDelayMs(o.getRetryAfterMs(), random);
                questRetryAt = now + delay;
                questLatched = true;
                log.info("Account Starter: Mudfoot's Big Adventure parked, trying again in {} min: {}", delay / 60_000, o.getReason());
                return clear(o);
            }
            log.info("Account Starter: Mudfoot's Big Adventure set aside this session: {}", o.getReason());
            questGaveUp = true;
            questGaveUpReason = o.getReason();
            return a.isQuestOnly() ? settled(Verdict.STOP, o.getReason()) : clear(o);
        }
        if (d != null && d.getKind() == Decision.Kind.REDEEM_VOUCHER && d.getVoucher() != null) {
            log.info("Account Starter: voucher {} set aside for this session: {}", d.getVoucher(), o.getReason());
            vouchersSetAside.add(d.getVoucher());
            return clear(o);
        }
        // D1: a failed claim no longer stops the run; training carries on and Jon is tried again later
        if (claimParkable(d, a.getAfter())) return parkClaim(o, now, random);
        if (d != null && stepFails.merge(d.getKind(), 1, Integer::sum) < STEP_TRIES) {
            log.info("Account Starter: {} failed, trying again: {}", d.getKind(), o.getReason());
            return clear(o);
        }
        return settled(Verdict.STOP, d == null ? o.getReason() : d.getKind() + " failed " + STEP_TRIES + " times: " + o.getReason());
    }

    /** A claim of a participating account; rejoining (not participating) cannot be parked, nothing else could run. */
    private static boolean claimParkable(Decision d, AccountSnapshot after) {
        return d != null && d.getKind() == Decision.Kind.CLAIM_AT_JON && after.getProgress() != null && after.getProgress().isParticipating();
    }

    private Settled parkClaim(Outcome o, long now, Random random) {
        claimReason = o.getReason();
        if (++claimParks >= CLAIM_PARKS) {
            claimParkedUntil = Long.MAX_VALUE;
            log.info("Account Starter: Jon's claim failed {} times; not claiming again this session: {}", CLAIM_PARKS, o.getReason());
        } else {
            claimParkedUntil = LoopRules.retryAtMs(o, now, random).orElse(Long.MAX_VALUE);
            log.info("Account Starter: Jon's claim parked, training meanwhile: {}", o.getReason());
        }
        lastRecovery = "claim parked";
        return clear(o);
    }

    /** Parked tasks whose time has come are planned again. */
    public void retryParked(long now) {
        parkedUntil.entrySet().removeIf(e -> {
            if (now < e.getValue()) return false;
            log.info("Account Starter: trying parked {} again", e.getKey());
            parked.remove(e.getKey());
            return true;
        });
    }

    /**
     * Nothing else is left to do: try the parked tasks (and a parked Jon claim) again in a minute or three instead of
     * stopping on the first park. Each is brought forward EARLY_RETRIES times; after that the run stops as before.
     */
    public boolean retrySoon(long now, Random random) {
        long soon = now + 60_000L + random.nextInt(120_000);
        boolean waiting = false;
        for (Map.Entry<ApTask, Long> e : parkedUntil.entrySet()) {
            // this runs every loop while waiting: only an entry beyond the whole window is brought forward
            if (e.getValue() > now + 180_000L) {
                if (earlyRetries.merge(e.getKey(), 1, Integer::sum) > EARLY_RETRIES) continue;
                e.setValue(soon);
                log.info("Account Starter: nothing else to do; trying parked {} again shortly", e.getKey());
            }
            waiting = true;
        }
        if (claimParkedUntil > now && claimParkedUntil != Long.MAX_VALUE) {
            boolean spent = false;
            if (claimParkedUntil > now + 180_000L) {
                spent = ++claimEarly > EARLY_RETRIES;
                if (!spent) {
                    claimParkedUntil = soon;
                    log.info("Account Starter: nothing else to do; trying Jon's claim again shortly");
                }
            }
            waiting |= !spent;
        }
        return waiting;
    }

    /** Time until the parked quest is tried again, or 0 when it is not waiting. */
    public long questWaitMs(long now) {
        long left = questRetryAt - now;
        return !questPending || left <= 0 ? 0 : left;
    }

    public boolean foodBlocked(long now) {
        return now < foodBlockedUntil;
    }

    /** A task the planner picked but no activity exists for. */
    public void parkUnbuilt(ApTask task, String reason) {
        parked.put(task, reason);
    }

    public Map<ApTask, String> parked() {
        synchronized (parked) {
            // EnumMap's copy constructor throws on an empty non-EnumMap source (parked is a synchronized wrapper)
            Map<ApTask, String> copy = new EnumMap<>(ApTask.class);
            copy.putAll(parked);
            return copy;
        }
    }

    public String parkedText() {
        return parked().entrySet().stream().map(e -> e.getKey().name() + ": " + e.getValue()).collect(Collectors.joining("; "));
    }

    /** Appended to a stop: a claim parked or given up is said, with what to do about it. */
    public String claimNote() {
        String why = claimReason;
        return why == null ? "" : "; Jon's claim was parked (" + why + "): claim the finished rewards from Adventurer Jon by hand";
    }

    static String objective(Decision d) {
        return d.getKind() + (d.getTask() != null ? " " + d.getTask() : d.getVoucher() != null ? " " + d.getVoucher() : "");
    }

    /**
     * Progress the snapshot shows for this objective only; any change resets its budget. Other work in between
     * (a food run, another task, eating, loot) must not reset it (Codex review of 1.2.0).
     */
    static Object progressMark(Decision d, AccountSnapshot s) {
        if (d.getTask() != null) {
            return Arrays.asList(s.getProgress() == null ? null : s.getProgress().of(d.getTask()),
                    s.getXp().getOrDefault(d.getTask().skill(), 0));
        }
        if (d.getKind() == Decision.Kind.DO_QUEST) return Arrays.asList(s.getQuestStage(), s.isMudfootToDo());
        // claims, kit, lamps, vouchers: the reward state, without the bag space that loot changes every fight
        return Arrays.asList(s.getProgress(), s.isStarterKitClaimed(), s.owned(ApTask.LAMP_ID), s.owned(ApTask.VOUCHER_ID),
                s.carried(ApTask.QUEST_LAMP_ID));
    }

    private Budget budget(Decision d, AccountSnapshot s) {
        if (d == null) return null;
        Object mark = progressMark(d, s);
        Budget b = budgets.computeIfAbsent(objective(d), k -> new Budget());
        if (!mark.equals(b.mark)) {
            b.mark = mark;
            b.failures = 0;
            b.replans = 0;
        }
        return b;
    }

    private static Settled keep() {
        return new Settled(Verdict.KEEP, "");
    }

    private static Settled clear(Outcome o) {
        return new Settled(Verdict.CLEAR, o.getReason());
    }

    private static Settled settled(Verdict v, String reason) {
        return new Settled(v, reason);
    }

    /** The in-progress stages MudfootActivity.stepFor maps: even, 2 to 30. */
    static boolean knownQuestStage(int stage) {
        return stage > 0 && stage <= 30 && stage % 2 == 0;
    }
}
