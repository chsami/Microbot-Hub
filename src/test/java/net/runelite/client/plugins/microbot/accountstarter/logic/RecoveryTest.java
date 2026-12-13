package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.Recovery.Source;
import net.runelite.client.plugins.microbot.accountstarter.logic.Recovery.Verdict;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;
import org.junit.jupiter.api.Test;

/**
 * Part 1 pins each branch the script's settle() had before the move (AccountStarterScript 1.1.29, settle/retryParked/
 * retrySoon/questWaiting); part 2 is the Phase 2 behaviour (objective budgets, D1, U3, X4, D2, UNSAFE, CANCELLED).
 */
class RecoveryTest {
    private static final long NOW = 10 * 3_600_000L;
    private static final ApTask TASK = ApTask.ATTACK_5;

    private final Recovery rec = new Recovery();
    private final Random random = new Random(1);

    private static AccountSnapshot snap(int attackXp, boolean participating, TaskState attack5) {
        Map<ApTask, TaskState> tasks = new EnumMap<>(ApTask.class);
        tasks.put(TASK, attack5);
        Map<Skill, Integer> xp = new EnumMap<>(Skill.class);
        xp.put(Skill.ATTACK, attackXp);
        return AccountSnapshot.builder().loggedIn(true).xp(xp)
                .progress(new Progress(tasks, Map.of(), Set.of(), participating, Set.of(), false)).build();
    }

    private static AccountSnapshot snap() {
        return snap(0, true, TaskState.NOT_DONE);
    }

    private static Decision d(Decision.Kind k, ApTask task, VoucherReward v) {
        return new Decision(k, task, v, "r", Map.of());
    }

    private static final Decision DO_TASK = d(Decision.Kind.DO_TASK, TASK, null);
    private static final Decision JON = d(Decision.Kind.CLAIM_AT_JON, null, null);
    private static final Decision KIT = d(Decision.Kind.STARTER_KIT, null, null);
    private static final Decision QUEST = d(Decision.Kind.DO_QUEST, null, null);
    private static final Decision VOUCHER = d(Decision.Kind.REDEEM_VOUCHER, null, VoucherReward.values()[0]);

    private Recovery.Settled settle(Decision dec, Outcome o, AccountSnapshot after) {
        return settle(dec, Source.OTHER, o, snap(), after, false);
    }

    private Recovery.Settled settle(Decision dec, Source src, Outcome o, AccountSnapshot before, AccountSnapshot after, boolean questOnly) {
        return rec.settle(new Recovery.Attempt(dec, src, 77, false, before, after, questOnly), o, NOW, random);
    }

    private Verdict v(Decision dec, Outcome o) {
        return settle(dec, o, snap()).getVerdict();
    }

    private AccountSnapshot view(long now) {
        return rec.overlay(snap().toBuilder().mudfootToDo(true).build(), now, true);
    }

    // ---- part 1: the branches settle() had ----

    @Test
    void continueKeepsTheActivity() {
        assertEquals(Verdict.KEEP, v(DO_TASK, Outcome.cont()));
    }

    @Test
    void naturalPointAsksThePlannerAndReplanDropsTheActivityFirst() {
        assertEquals(Verdict.PLAN, v(DO_TASK, Outcome.natural("Attack level 5")));
        assertEquals(Verdict.REPLAN, v(DO_TASK, Outcome.missing("out of arrows")));
        assertEquals(Verdict.REPLAN, v(DO_TASK, Outcome.recovery("stuck; choosing again")));
    }

    @Test
    void outOfFoodAsksForFoodUntilSomeIsCarried() {
        assertEquals(Verdict.PLAN, v(DO_TASK, Outcome.outOfFood("out of food", false)));
        assertTrue(view(NOW).isWantsFood());
        AccountSnapshot fed = snap().toBuilder().inventory(Map.of(Needs.FOOD.iterator().next(), 3)).build();
        assertTrue(rec.overlay(fed, NOW, true).isWantsFood(), "the snapshot that sees food still asks once");
        assertFalse(view(NOW).isWantsFood());
    }

    @Test
    void aTaskDoneClearsTheActivity() {
        assertEquals(Verdict.CLEAR, v(DO_TASK, Outcome.done("ATTACK_5 marked complete")));
    }

    @Test
    void aFoodRunThatEndsShortHoldsFoodRunsOff() {
        assertEquals(Verdict.CLEAR, settle(QUEST, Source.FOOD_RUN, Outcome.done("caught 2"), snap(), snap(), false).getVerdict());
        assertTrue(rec.foodBlocked(NOW + 1));
        Recovery stocked = new Recovery();
        AccountSnapshot fed = snap().toBuilder().inventory(Map.of(Needs.FOOD.iterator().next(), 9)).build();
        stocked.settle(new Recovery.Attempt(QUEST, Source.FOOD_RUN, 0, false, snap(), fed, false), Outcome.done("caught 9"), NOW, random);
        assertFalse(stocked.foodBlocked(NOW + 1));
    }

    @Test
    void aStepReportedDoneThatChangedNothingIsRetriedThenStops() {
        AccountSnapshot same = snap();
        assertEquals(Verdict.CLEAR, settle(KIT, Outcome.done("kit"), same).getVerdict());
        assertTrue(rec.isRecovering());
        assertEquals("retry 1/3", rec.getLastRecovery());
        assertEquals(Verdict.CLEAR, settle(KIT, Outcome.done("kit"), same).getVerdict());
        Recovery.Settled third = settle(KIT, Outcome.done("kit"), same);
        assertEquals(Verdict.STOP, third.getVerdict());
        assertTrue(third.getReason().startsWith("STARTER_KIT did not change anything 3 times: expected "), third.getReason());
    }

    @Test
    void aVoucherThatChangedNothingIsSetAside() {
        assertEquals(Verdict.CLEAR, settle(VOUCHER, Outcome.done("voucher"), snap()).getVerdict());
        assertTrue(view(NOW).getVoucherSetAside().contains(VOUCHER.getVoucher()));
    }

    @Test
    void aVerifiedStepTwiceWithNoChangeStops() {
        AccountSnapshot kitClaimed = snap().toBuilder().starterKitClaimed(true).build();
        assertEquals(Verdict.CLEAR, settle(KIT, Outcome.done("kit"), kitClaimed).getVerdict());
        assertFalse(rec.isRecovering());
        Recovery.Settled again = settle(KIT, Outcome.done("kit"), kitClaimed);
        assertEquals(Verdict.STOP, again.getVerdict());
        assertEquals("STARTER_KIT finished twice without changing anything", again.getReason());
    }

    @Test
    void jonOptedOutOrNotRejoinedStopsOnTheKindNotTheText() {
        Recovery.Settled s = settle(JON, Outcome.unavailable("any words at all"), snap());
        assertEquals(Verdict.STOP, s.getVerdict());
        assertEquals("any words at all", s.getReason());
    }

    @Test
    void aFailedLampIsSetAside() {
        assertEquals(Verdict.CLEAR, settle(d(Decision.Kind.USE_LAMP, null, null), Source.LAMP, Outcome.parked("no skill"),
                snap(), snap(), false).getVerdict());
        assertEquals(Set.of(77), view(NOW).getSetAside());
    }

    @Test
    void aFailedFoodRunBlocksFoodRunsAndDropsTheFoodWish() {
        rec.settle(new Recovery.Attempt(DO_TASK, Source.OTHER, 0, false, snap(), snap(), false), Outcome.outOfFood("out of food", true), NOW, random);
        settle(DO_TASK, Source.FOOD_RUN, Outcome.parked("food run: no spot"), snap(), snap(), false);
        assertTrue(rec.foodBlocked(NOW + LoopRules.PARK_RETRY_MS - 1));
        assertFalse(view(NOW).isWantsFood());
        settle(DO_TASK, Source.FOOD_RUN, Outcome.unavailable("no food: Cooking protected"), snap(), snap(), false);
        assertTrue(rec.foodBlocked(Long.MAX_VALUE - 1), "an unavailable food run is blocked for the session");
    }

    @Test
    void aParkedTaskIsRetriedLaterAndStaysParkedAfterThreeParksWithoutXp() {
        for (int i = 1; i <= 3; i++) {
            assertEquals(Verdict.CLEAR, v(DO_TASK, Outcome.parked("spot busy")));
            assertEquals("spot busy", rec.parked().get(TASK));
            rec.retryParked(NOW + 2 * LoopRules.PARK_RETRY_MS + 1);
            assertEquals(i < 3, rec.parked().isEmpty(), "park " + i);
        }
    }

    @Test
    void xpSinceTheLastParkStartsTheParkCountOver() {
        v(DO_TASK, Outcome.parked("a"));
        v(DO_TASK, Outcome.parked("b"));
        settle(DO_TASK, Outcome.parked("c"), snap(100, true, TaskState.NOT_DONE));
        rec.retryParked(NOW + 2 * LoopRules.PARK_RETRY_MS + 1);
        assertTrue(rec.parked().isEmpty());
    }

    @Test
    void xpInAnotherSkillDoesNotResetATasksBudget() {
        for (int i = 1; i <= Recovery.REPLANS_WITHOUT_PROGRESS; i++) {
            AccountSnapshot other = snap().toBuilder().xp(Map.of(Skill.ATTACK, 0, Skill.FISHING, i * 100)).build();
            assertEquals(Verdict.REPLAN, settle(DO_TASK, Outcome.missing("out of arrows"), other).getVerdict(), "replan " + i);
        }
        AccountSnapshot other = snap().toBuilder().xp(Map.of(Skill.ATTACK, 0, Skill.FISHING, 999)).build();
        assertEquals(Verdict.CLEAR, settle(DO_TASK, Outcome.missing("out of arrows"), other).getVerdict());
        assertTrue(rec.parked().containsKey(TASK), "a food run's Fishing XP is not progress on Attack 5");
    }

    @Test
    void eatingOrLootDoesNotResetTheQuestBudget() {
        Object a = Recovery.progressMark(QUEST, snap().toBuilder().questStage(4).inventory(Map.of(379, 5)).build());
        Object b = Recovery.progressMark(QUEST, snap().toBuilder().questStage(4).inventory(Map.of(379, 4, 526, 1)).build());
        assertEquals(a, b);
        assertNotEquals(a, Recovery.progressMark(QUEST, snap().toBuilder().questStage(6).build()));
    }

    @Test
    void aClaimParkedForTheSessionGetsOneMoreTryWhenTheBagGainsRoom() {
        for (int i = 0; i < 3; i++) settle(JON, Outcome.parked("inventory too full for the rewards"), snap());
        AccountSnapshot full = snap().toBuilder().freeSlots(1).build();
        assertTrue(rec.overlay(full, NOW, true).isClaimParked());
        AccountSnapshot room = snap().toBuilder().freeSlots(6).build();
        assertFalse(rec.overlay(room, NOW, true).isClaimParked(), "room in the bag: try Jon again");
        settle(JON, Outcome.parked("inventory too full for the rewards"), snap());
        assertTrue(rec.overlay(full, NOW, true).isClaimParked());
        assertTrue(rec.overlay(room.toBuilder().freeSlots(20).build(), NOW, true).isClaimParked(), "only one extra try per session");
    }

    @Test
    void aSuccessfulClaimClearsTheClaimParks() {
        settle(JON, Outcome.parked("Adventurer Jon not found"), snap());
        settle(JON, Outcome.parked("Adventurer Jon not found"), snap());
        settle(JON, Source.OTHER, Outcome.done("Jon: claimed"), snap(0, true, TaskState.DONE_UNCLAIMED), snap(0, true, TaskState.CLAIMED), false);
        settle(JON, Outcome.parked("Adventurer Jon not found"), snap());
        assertFalse(view(NOW + 2 * LoopRules.PARK_RETRY_MS + 1).isClaimParked(), "the count started over: one park, not three");
    }

    @Test
    void anUnavailableTaskIsNeverRetried() {
        v(DO_TASK, Outcome.unavailable("protected"));
        rec.retryParked(Long.MAX_VALUE);
        assertEquals("protected", rec.parked().get(TASK));
        assertEquals("unavailable, no retry", rec.getLastRecovery());
    }

    @Test
    void theQuestIsRetriedInMinutesThenGivenUp() {
        assertEquals(Verdict.CLEAR, v(QUEST, Outcome.parked("quest: no outlaw")));
        view(NOW);
        long wait = rec.questWaitMs(NOW);
        assertTrue(wait >= 3 * 60_000L && wait <= 6 * 60_000L, "wait " + wait);
        assertFalse(view(NOW).isMudfootToDo(), "held back meanwhile");
        assertTrue(view(NOW).isQuestLatched());
        assertTrue(view(NOW + wait).isMudfootToDo());
        v(QUEST, Outcome.parked("quest: no outlaw"));
        assertEquals(Verdict.CLEAR, v(QUEST, Outcome.parked("quest: still no outlaw")));
        assertEquals("quest: still no outlaw", rec.getQuestGaveUpReason());
        assertFalse(view(NOW + 3_600_000L).isMudfootToDo());
    }

    @Test
    void questOnlyStopsWhenTheQuestIsGivenUp() {
        for (int i = 0; i < 2; i++) settle(QUEST, Source.OTHER, Outcome.parked("x"), snap(), snap(), true);
        Recovery.Settled s = settle(QUEST, Source.OTHER, Outcome.parked("quest: gone"), snap(), snap(), true);
        assertEquals(Verdict.STOP, s.getVerdict());
        assertEquals("quest: gone", s.getReason());
    }

    @Test
    void aFailedVoucherIsSetAside() {
        assertEquals(Verdict.CLEAR, v(VOUCHER, Outcome.parked("could not claim")));
        assertTrue(view(NOW).getVoucherSetAside().contains(VOUCHER.getVoucher()));
    }

    @Test
    void anotherStepIsTriedThreeTimesThenStops() {
        assertEquals(Verdict.CLEAR, v(KIT, Outcome.parked("could not open the starter kit")));
        assertEquals(Verdict.CLEAR, v(KIT, Outcome.parked("could not open the starter kit")));
        Recovery.Settled s = settle(KIT, Outcome.parked("could not open the starter kit"), snap());
        assertEquals(Verdict.STOP, s.getVerdict());
        assertEquals("STARTER_KIT failed 3 times: could not open the starter kit", s.getReason());
    }

    @Test
    void retrySoonBringsParkedWorkForwardThreeTimes() {
        // a little XP each time keeps the park count at one, so only the early retries run out
        settle(DO_TASK, Outcome.parked("busy"), snap(0, true, TaskState.NOT_DONE));
        for (int i = 0; i < Recovery.EARLY_RETRIES; i++) {
            assertTrue(rec.retrySoon(NOW, random), "early retry " + i);
            rec.retryParked(NOW + 200_000L);
            assertTrue(rec.parked().isEmpty());
            settle(DO_TASK, Outcome.parked("busy"), snap(i + 1, true, TaskState.NOT_DONE));
        }
        assertFalse(rec.retrySoon(NOW, random), "early retries spent");
    }

    // ---- part 2: Phase 2 ----

    @Test
    void unsafeStopsOnceWithItsReason() {
        Recovery.Settled s = settle(null, Outcome.unsafe("entered the Wilderness"), snap());
        assertEquals(Verdict.STOP, s.getVerdict());
        assertEquals("entered the Wilderness", s.getReason());
        assertEquals(Verdict.STOP, v(DO_TASK, Outcome.unsafe("XP landed in protected skill Prayer")));
    }

    @Test
    void replansWithoutProgressParkTheObjective() {
        for (int i = 1; i <= Recovery.REPLANS_WITHOUT_PROGRESS; i++) assertEquals(Verdict.REPLAN, v(DO_TASK, Outcome.missing("out of arrows")), "replan " + i);
        Recovery.Settled s = settle(DO_TASK, Outcome.missing("out of arrows"), snap());
        assertEquals(Verdict.CLEAR, s.getVerdict());
        String why = rec.parked().get(TASK);
        assertTrue(why.contains("planned again 4 times with no progress (last: out of arrows)"), why);
    }

    @Test
    void progressBetweenReplansStartsTheBudgetOver() {
        for (int i = 0; i < 20; i++) {
            assertEquals(Verdict.REPLAN, settle(DO_TASK, Outcome.missing("out of runes"), snap(i, true, TaskState.NOT_DONE)).getVerdict());
        }
        assertTrue(rec.parked().isEmpty());
    }

    @Test
    void watchdogStrikesRebuiltActivitiesAndLogoutsShareOneBudget() {
        // the script rebuilds the activity on each REPLAN and on a logout; the budget is the objective's, not the instance's
        v(DO_TASK, Outcome.missing("out of arrows"));
        v(DO_TASK, Outcome.recovery("stuck; choosing again"));
        assertEquals(Verdict.CLEAR, v(DO_TASK, Outcome.cancelled("logged out")));
        v(DO_TASK, Outcome.recovery("recovered after death"));
        v(DO_TASK, Outcome.missing("out of arrows"));
        assertTrue(rec.parked().isEmpty());
        v(DO_TASK, Outcome.missing("out of arrows"));
        assertTrue(rec.parked().containsKey(TASK));
    }

    @Test
    void waitingAndCancellingConsumeNoBudget() {
        for (int i = 0; i < 3; i++) v(DO_TASK, Outcome.missing("x"));
        for (int i = 0; i < 100; i++) assertEquals(Verdict.KEEP, v(DO_TASK, Outcome.cont()));
        for (int i = 0; i < 5; i++) v(DO_TASK, Outcome.cancelled("break"));
        assertEquals(Verdict.REPLAN, v(DO_TASK, Outcome.missing("x")), "fourth replan");
        assertTrue(rec.parked().isEmpty());
        assertEquals(Verdict.CLEAR, v(DO_TASK, Outcome.missing("x")), "fifth parks");
    }

    @Test
    void failedInteractionsWithoutProgressAreBoundedAndProgressResetsThem() {
        for (int i = 1; i < Recovery.FAILURES_WITHOUT_PROGRESS; i++) assertEquals(Verdict.KEEP, v(DO_TASK, Outcome.interactionFailed("no answer")));
        assertEquals(Verdict.KEEP, settle(DO_TASK, Outcome.navigationFailed("could not reach"), snap(5, true, TaskState.NOT_DONE)).getVerdict());
        for (int i = 2; i < Recovery.FAILURES_WITHOUT_PROGRESS; i++) {
            assertEquals(Verdict.KEEP, settle(DO_TASK, Outcome.interactionFailed("no answer"), snap(5, true, TaskState.NOT_DONE)).getVerdict());
        }
        assertEquals(Verdict.CLEAR, settle(DO_TASK, Outcome.interactionFailed("no answer"), snap(5, true, TaskState.NOT_DONE)).getVerdict());
        assertTrue(rec.parked().get(TASK).contains("25 failed tries with no progress (last: no answer)"), rec.parked().get(TASK));
    }

    @Test
    void aFailedJonClaimParksTheClaimAndTrainingCarriesOn() {
        Recovery.Settled s = settle(JON, Outcome.parked("inventory too full for the rewards"), snap());
        assertEquals(Verdict.CLEAR, s.getVerdict());
        assertTrue(view(NOW).isClaimParked());
        assertFalse(view(NOW + 2 * LoopRules.PARK_RETRY_MS + 1).isClaimParked(), "tried again after the park");
        assertTrue(rec.claimNote().contains("inventory too full"), rec.claimNote());
        settle(JON, Outcome.parked("Adventurer Jon not found"), snap());
        assertEquals(Verdict.CLEAR, settle(JON, Outcome.parked("Adventurer Jon not found"), snap()).getVerdict());
        assertTrue(view(Long.MAX_VALUE - 1).isClaimParked(), "the third park keeps the claim parked for the session");
    }

    @Test
    void aJonClaimThatChangedNothingThreeTimesParksInsteadOfStopping() {
        AccountSnapshot unclaimed = snap(0, true, TaskState.DONE_UNCLAIMED);
        for (int i = 0; i < 3; i++) {
            assertEquals(Verdict.CLEAR, settle(JON, Source.OTHER, Outcome.done("Jon: claimed"), unclaimed, unclaimed, false).getVerdict());
        }
        assertTrue(view(NOW).isClaimParked());
    }

    @Test
    void rejoiningCannotBeParkedSoItStillStopsAfterThreeTries() {
        AccountSnapshot out = snap(0, false, TaskState.NOT_DONE);
        settle(JON, Outcome.parked("Adventurer Jon not found"), out);
        settle(JON, Outcome.parked("Adventurer Jon not found"), out);
        assertEquals(Verdict.STOP, settle(JON, Outcome.parked("Adventurer Jon not found"), out).getVerdict());
    }

    @Test
    void aFocusGlanceBetweenTwoNoOpClaimsKeepsTheRepeatGuardArmed() {
        // members-only stall aside, a claim that passed the step check once and changed nothing the second time
        AccountSnapshot before = snap(0, true, TaskState.DONE_UNCLAIMED);
        AccountSnapshot after = snap(0, true, TaskState.CLAIMED);
        assertEquals(Verdict.CLEAR, settle(JON, Source.OTHER, Outcome.done("Jon: 1"), before, after, false).getVerdict());
        assertEquals(Verdict.CLEAR, settle(DO_TASK, Source.OTHER, Outcome.done("focus checked"), after, after, false).getVerdict());
        Recovery.Settled s = settle(JON, Source.OTHER, Outcome.done("Jon: 0"), before, after, false);
        assertEquals(Verdict.STOP, s.getVerdict());
        assertEquals("Jon gave nothing twice; the rewards left may need a members world", s.getReason());
    }

    @Test
    void aTaskThatChangedTheGameDisarmsTheRepeatGuard() {
        AccountSnapshot before = snap(0, true, TaskState.DONE_UNCLAIMED);
        AccountSnapshot after = snap(0, true, TaskState.CLAIMED);
        settle(JON, Source.OTHER, Outcome.done("Jon: 1"), before, after, false);
        AccountSnapshot changed = after.toBuilder().starterKitClaimed(true).build();
        settle(DO_TASK, Source.OTHER, Outcome.done("ATTACK_10 marked complete"), after, changed, false);
        assertEquals(Verdict.CLEAR, settle(JON, Source.OTHER, Outcome.done("Jon: 1"), before, after, false).getVerdict());
    }

    @Test
    void aBlockedOutcomeRetriesAtItsOwnTimeNotByItsText() {
        v(QUEST, Outcome.blocked("quest: anything", 25 * 60_000L));
        view(NOW);
        assertTrue(rec.questWaitMs(NOW) >= 25 * 60_000L, "quest waits out Harlan: " + rec.questWaitMs(NOW));
        v(DO_TASK, Outcome.blocked("Harlan in 7 min", 7 * 60_000L));
        rec.retryParked(NOW + 7 * 60_000L - 1);
        assertFalse(rec.parked().isEmpty());
        rec.retryParked(NOW + 7 * 60_000L);
        assertTrue(rec.parked().isEmpty());
    }
}
