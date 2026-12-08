package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.JonReply;
import net.runelite.client.plugins.microbot.accountstarter.logic.LoopRules;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerMemory;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.logic.Progress;
import net.runelite.client.plugins.microbot.accountstarter.logic.RewardSpace;
import net.runelite.client.plugins.microbot.accountstarter.logic.StepCheck;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;
import org.junit.jupiter.api.Test;

class StuckFixesTest {
    private static final PlannerTuning TUNING = new PlannerTuning(0, 3, 1000, 2000, 1.25, 0);

    private static AccountSnapshot allClaimed(Set<ApTask> membersClaimed, Set<VoucherReward> vouchers) {
        Map<ApTask, TaskState> tasks = new EnumMap<>(ApTask.class);
        Arrays.stream(ApTask.values()).forEach(t -> tasks.put(t, TaskState.CLAIMED));
        Map<ApPath, TaskState> paths = new EnumMap<>(ApPath.class);
        Arrays.stream(ApPath.values()).forEach(p -> paths.put(p, TaskState.CLAIMED));
        Progress p = new Progress(tasks, paths, vouchers, true, Collections.emptySet(), false, membersClaimed, Collections.emptySet());
        return AccountSnapshot.builder().loggedIn(true).bankKnown(true).starterKitClaimed(true).progress(p)
                .membersWorld(true).members(true).build();
    }

    private static Decision next(AccountSnapshot s) {
        Choices all = Choices.from(Preset.EVERYTHING, Collections.emptyMap(), true, true, true);
        return Planner.next(s, all, PacingMode.SMART, new PlannerMemory(), TUNING, 0, new Random(1), false, 0, id -> 0, t -> 0);
    }

    // fix 1
    @Test
    void membersBlockedLetsTheRunFinish() {
        AccountSnapshot s = allClaimed(Collections.emptySet(), EnumSet.allOf(VoucherReward.class));
        assertEquals(Decision.Kind.CLAIM_AT_JON, next(s).getKind());
        assertEquals(Decision.Kind.DONE, next(s.toBuilder().membersBlocked(true).build()).getKind());
        assertEquals(0, RewardSpace.membersPending(s.toBuilder().membersBlocked(true).build()));
    }

    @Test
    void anotherMembersClaimNeedsProgressWithOneGraceReply() {
        JonActivity j = new JonActivity(Decision.Kind.CLAIM_AT_JON, List.of(), null, null, null, null, null, null, false, Set.of(), () -> 0);
        assertTrue(j.membersProgress(1));
        assertTrue(j.membersProgress(1), "grace for a late varbit");
        assertFalse(j.membersProgress(1));
        assertTrue(j.membersProgress(2), "a rise is still progress");
    }

    @Test
    void membersLeftOnlyFlagsStalled() {
        JonActivity j = new JonActivity(Decision.Kind.CLAIM_AT_JON, List.of(), null, null, null, null, null, null, false, Set.of(), () -> 0);
        assertEquals(Outcome.Kind.DONE, j.settle(JonReply.MEMBERS_LEFT_ONLY).getKind());
        assertTrue(j.isMembersStalled());
    }

    @Test
    void aMembersOnlyClaimWithNoRiseIsNotAMismatch() {
        AccountSnapshot s = allClaimed(Collections.emptySet(), EnumSet.allOf(VoucherReward.class));
        assertTrue(StepCheck.membersOnlyNoRise(s, s));
        assertFalse(StepCheck.membersOnlyNoRise(s, allClaimed(Set.of(ApTask.ATTACK_5), EnumSet.allOf(VoucherReward.class))));
    }

    // fix 2
    @Test
    void thirdParkWithoutXpIsPermanent() {
        int n = LoopRules.parkCount(0, 0, 100);
        n = LoopRules.parkCount(n, 100, 100);
        assertTrue(n < LoopRules.MAX_PARKS);
        n = LoopRules.parkCount(n, 100, 100);
        assertEquals(LoopRules.MAX_PARKS, n);
        assertEquals(1, LoopRules.parkCount(n, 100, 101), "XP gained starts the count over");
    }

    // fix 3
    @Test
    void aSetAsideVoucherIsSkippedAndTheNextOneOffered() {
        AccountSnapshot s = allClaimed(Collections.emptySet(), Collections.emptySet()).toBuilder().membersBlocked(true)
                .inventory(Map.of(ApTask.VOUCHER_ID, 1)).build();
        Decision first = next(s);
        assertEquals(Decision.Kind.REDEEM_VOUCHER, first.getKind());
        Decision second = next(s.toBuilder().voucherSetAside(EnumSet.of(first.getVoucher())).build());
        assertEquals(Decision.Kind.REDEEM_VOUCHER, second.getKind());
        assertNotEquals(first.getVoucher(), second.getVoucher());
        assertEquals(Decision.Kind.DONE, next(s.toBuilder().voucherSetAside(EnumSet.allOf(VoucherReward.class)).build()).getKind());
    }

    // fix 4
    @Test
    void shopOverBudgetIsSkippedOnlyWhenEnoughIsOwned() {
        assertTrue(Kit.shopSkippable(5, 5));
        assertFalse(Kit.shopSkippable(4, 5));
    }

    // fix 5
    @Test
    void openingOneOfTwoKitsChangesTheFingerprint() {
        AccountSnapshot a = AccountSnapshot.builder().progress(allClaimed(Collections.emptySet(), Collections.emptySet()).getProgress())
                .freeSlots(10).build();
        assertNotEquals(LoopRules.fingerprint(a), LoopRules.fingerprint(a.toBuilder().freeSlots(11).build()));
    }

    // fix 6
    @Test
    void foodTripsThatRaiseNothingAreCounted() {
        assertEquals(0, MudfootActivity.foodMisses(0, -1, 0));
        assertEquals(1, MudfootActivity.foodMisses(0, 0, 0));
        assertEquals(2, MudfootActivity.foodMisses(1, 0, 0));
        assertEquals(0, MudfootActivity.foodMisses(2, 0, 5));
    }

    // fix 7
    @Test
    void anOccupiedRockIsSharedOnceTheWaitIsOver() {
        assertFalse(GatherActivity.shareDue(10_000, 0));
        assertFalse(GatherActivity.shareDue(10_000, 1_000));
        assertTrue(GatherActivity.shareDue(30_000, 1_000));
    }
}
