package net.runelite.client.plugins.microbot.accountstarter;

import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerMemory;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.logic.Progress;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Jon is visited on the way to the bank, not after every task. */
class ClaimOnTheWayTest {
    private static final int PICKAXE = 1265;

    private static Decision next(int claimBatch, Map<ApTask, TaskState> tasks, Map<Integer, Integer> inv, Map<Integer, Integer> bank) {
        Progress p = new Progress(tasks, Collections.emptyMap(), Collections.emptySet(), true, Collections.emptySet(), false);
        Map<Skill, Integer> want = new EnumMap<>(Skill.class);
        want.put(Skill.MINING, 5);
        want.put(Skill.WOODCUTTING, 5);
        want.put(Skill.FISHING, 5);
        Choices c = Choices.from(Preset.CUSTOM, want, true, true, true).withAlternatives(p);
        AccountSnapshot s = AccountSnapshot.builder().loggedIn(true).bankKnown(true).starterKitClaimed(true).progress(p)
                .levels(Map.of(Skill.MINING, 1, Skill.WOODCUTTING, 5, Skill.FISHING, 1))
                .inventory(inv).bank(bank).build();
        PlannerTuning t = new PlannerTuning(0, claimBatch, 1000, 2000, 1.25, 0);
        return Planner.next(s, c, PacingMode.SMART, new PlannerMemory(), t, 0, new Random(1), true, 0, id -> 100,
                x -> x == ApTask.MINING_5 ? 0 : 500);
    }

    private static Map<ApTask, TaskState> woodcuttingUnclaimed() {
        Map<ApTask, TaskState> m = new EnumMap<>(ApTask.class);
        m.put(ApTask.WOODCUTTING_5, TaskState.DONE_UNCLAIMED);
        m.put(ApTask.FISHING_5, TaskState.CLAIMED);
        return m;
    }

    @Test
    void carriedKitCarriesOnWithoutJon() {
        Decision d = next(3, woodcuttingUnclaimed(), Map.of(PICKAXE, 1), Map.of());
        assertEquals(Kind.DO_TASK, d.getKind());
        assertEquals(ApTask.MINING_5, d.getTask());
    }

    @Test
    void aSingleUnclaimedRewardSkipsJonOnABankTrip() {
        Decision d = next(2, woodcuttingUnclaimed(), Map.of(), Map.of(PICKAXE, 1));
        assertEquals(Kind.DO_TASK, d.getKind());
        assertEquals(ApTask.MINING_5, d.getTask());
    }

    @Test
    void aBatchedBankTripForTheKitTakesJonOnTheWay() {
        Map<ApTask, TaskState> two = new EnumMap<>(ApTask.class);
        two.put(ApTask.WOODCUTTING_5, TaskState.DONE_UNCLAIMED);
        two.put(ApTask.FISHING_5, TaskState.DONE_UNCLAIMED);
        Decision d = next(2, two, Map.of(), Map.of(PICKAXE, 1));
        assertEquals(Kind.CLAIM_AT_JON, d.getKind());
    }

    @Test
    void aFullPileIsClaimedEvenWithTheKitCarried() {
        // batch 0 means a pile of one is already full
        Decision d = next(0, woodcuttingUnclaimed(), Map.of(PICKAXE, 1), Map.of());
        assertEquals(Kind.CLAIM_AT_JON, d.getKind());
    }

    @Test
    void aFoodTopUpIsNoBankTrip() {
        java.util.List<net.runelite.client.plugins.microbot.accountstarter.logic.Need> food = java.util.List.of(
                new net.runelite.client.plugins.microbot.accountstarter.logic.Need("food", java.util.Set.of(333), 5, null, 315, "shrimps", 0, 0));
        AccountSnapshot s = AccountSnapshot.builder().inventory(Map.of(333, 2)).bank(Map.of(333, 10)).build();
        org.junit.jupiter.api.Assertions.assertFalse(Planner.bankTrip(ApTask.DEFENCE_10, food, s,
                Choices.from(Preset.CUSTOM, Map.of(Skill.DEFENCE, 10), true, true, true)));
    }
}
