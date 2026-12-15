package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import org.junit.jupiter.api.Test;

class ReviewFixesRound3Test {
    private static final PlannerTuning TUNING = new PlannerTuning(0, 3, 1000, 2000, 1.25, 0);

    @Test
    void unclaimedPathRewardsTakeASlotEach() {
        Map<ApPath, TaskState> paths = new EnumMap<>(ApPath.class);
        paths.put(ApPath.COMBAT, TaskState.DONE_UNCLAIMED);
        paths.put(ApPath.GATHERER, TaskState.CLAIMED);
        assertEquals(1, RewardSpace.slotsNeeded(List.of(), Collections.emptyMap(), paths));
        assertEquals(8, RewardSpace.slotsNeeded(List.of(ApTask.STRENGTH_5), Collections.emptyMap(), paths));
    }

    @Test
    void aBankTripAfterNoSpaceFreesMoreThanTheBagHas() {
        assertEquals(0, RewardSpace.bankTarget(0, 0, false, 3));
        assertEquals(1, RewardSpace.bankTarget(0, 0, true, 3));
        assertEquals(5, RewardSpace.bankTarget(2, 4, true, 3));
        assertEquals(2, RewardSpace.bankTarget(2, 0, false, 3));
        // never more than the bag can hold beside what stays in it
        assertEquals(25, RewardSpace.bankTarget(3, 28, true, 3));
    }

    private static AccountSnapshot magic5() {
        return AccountSnapshot.builder().levels(Map.of(Skill.MAGIC, 5)).bankKnown(true).build();
    }

    private static boolean needs(AccountSnapshot s, int itemId) {
        return Needs.forTask(ApTask.WIZARD_WATER_STRIKE, s).stream().anyMatch(n -> n.getAnyOf().contains(itemId));
    }

    @Test
    void onlyTheWornStaffCoversItsRune() {
        AccountSnapshot both = magic5().toBuilder().bank(Map.of(GearPlan.STAFF_AIR, 1, GearPlan.STAFF_WATER, 1)).build();
        // the air staff is the one worn, so the water rune is still needed
        assertFalse(needs(both, GearPlan.AIR));
        assertTrue(needs(both, GearPlan.WATER));
        assertFalse(needs(both, GearPlan.STAFF_AIR));
    }

    @Test
    void noStaffAtAllNeedsOne() {
        AccountSnapshot runesOnly = magic5().toBuilder()
                .inventory(Map.of(GearPlan.AIR, 50, GearPlan.MIND, 50, GearPlan.WATER, 50)).build();
        assertTrue(needs(runesOnly, GearPlan.STAFF));
        assertFalse(needs(magic5().toBuilder().bank(Map.of(GearPlan.STAFF, 1)).build(), GearPlan.STAFF_FIRE));
    }

    @Test
    void stopReasonNamesTheBlockingTierAndWaitsForRewardsOnlyWhenNothingElse() {
        assertEquals("waiting for rewards", Planner.stopReason(Collections.emptyMap(), Collections.emptyMap()));
        String why = Planner.stopReason(Map.of(), Map.of(ApTask.RANGED_10, ApTask.RANGED_5));
        assertTrue(why.contains("RANGED_10: blocked behind unfinished RANGED_5"), why);
        Map<ApTask, String> parked = new EnumMap<>(ApTask.class);
        parked.put(ApTask.RANGED_5, "buying is off");
        assertTrue(Planner.stopReason(parked, Map.of(ApTask.RANGED_10, ApTask.RANGED_5)).contains("blocked behind parked RANGED_5"));
    }

    @Test
    void anExplicitQuestLampChoiceSpendsTheLampOnASkillerBuild() {
        Choices c = Choices.from(Preset.CUSTOM, Map.of(Skill.MINING, 20), true, true, true);
        Progress p = new Progress(Collections.emptyMap(), Collections.emptyMap(), Collections.emptySet(), true,
                Collections.emptySet(), false);
        AccountSnapshot s = AccountSnapshot.builder().loggedIn(true).bankKnown(true).starterKitClaimed(true).progress(p)
                .levels(Map.of(Skill.MINING, 1)).inventory(Map.of(ApTask.QUEST_LAMP_ID, 1)).bank(Map.of(1265, 1)).build();
        assertNotEquals(Decision.Kind.USE_LAMP, Planner.next(s, c, PacingMode.SMART, new PlannerMemory(), TUNING, 0,
                new Random(1), false, 0, id -> 0, t -> 0).getKind());
        assertEquals(Decision.Kind.USE_LAMP, Planner.next(s, c, PacingMode.SMART, new PlannerMemory(), TUNING, 0,
                new Random(1), false, 0, id -> 0, t -> 0, true).getKind());
    }
}
