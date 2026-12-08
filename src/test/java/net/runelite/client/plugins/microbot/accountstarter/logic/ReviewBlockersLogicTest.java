package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import org.junit.jupiter.api.Test;

class ReviewBlockersLogicTest {
    private static final PlannerTuning TUNING = new PlannerTuning(0, 3, 1000, 2000, 1.25, 0);

    private static Progress progress(Map<ApTask, TaskState> tasks) {
        return new Progress(tasks, Collections.emptyMap(), Collections.emptySet(), true, Collections.emptySet(), false);
    }

    private static AccountSnapshot.AccountSnapshotBuilder snap(Map<ApTask, TaskState> tasks) {
        return AccountSnapshot.builder().loggedIn(true).bankKnown(true).starterKitClaimed(true).progress(progress(tasks));
    }

    private static Choices only(Skill... skills) {
        Map<Skill, Integer> m = new EnumMap<>(Skill.class);
        for (Skill s : skills) m.put(s, 20);
        return Choices.from(Preset.CUSTOM, m, true, true, true);
    }

    // item 2
    @Test
    void freeTargetIsCappedByWhatTheBagCanEverHold() {
        assertEquals(25, RewardSpace.freeTarget(41, 3));
        assertEquals(7, RewardSpace.freeTarget(7, 3));
        assertEquals(0, RewardSpace.freeTarget(5, 30));
    }

    // item 3
    @Test
    void onlyHarlansCooldownBlocksWhenReadyWouldFindWork() {
        Choices c = only(Skill.RANGED);
        AccountSnapshot s = snap(Collections.emptyMap()).levels(Map.of(Skill.RANGED, 1)).mudfootToDo(false).harlanReady(false).build();
        assertEquals(Decision.Kind.STOP, Planner.next(s, c, PacingMode.SMART, new PlannerMemory(), TUNING, 0, new Random(1), false, 0,
                id -> 0, t -> 0).getKind());
        assertTrue(Planner.harlanBlocks(s, c, PacingMode.SMART, TUNING, 0, t -> 0));
        // a quest still to do means Harlan is not handing out sets yet
        assertFalse(Planner.harlanBlocks(s.toBuilder().mudfootToDo(true).build(), c, PacingMode.SMART, TUNING, 0, t -> 0));
        assertFalse(Planner.harlanBlocks(s.toBuilder().harlanReady(true).build(), c, PacingMode.SMART, TUNING, 0, t -> 0));
    }

    @Test
    void aHarlanWaitIsBoundedPerTask() {
        Map<ApTask, Integer> waits = new EnumMap<>(ApTask.class);
        Set<ApTask> blocked = EnumSet.of(ApTask.RANGED_5);
        assertTrue(LoopRules.harlanWaitAllowed(blocked, waits));
        waits.put(ApTask.RANGED_5, 1);
        assertTrue(LoopRules.harlanWaitAllowed(blocked, waits));
        waits.put(ApTask.RANGED_5, 2);
        assertFalse(LoopRules.harlanWaitAllowed(blocked, waits));
        assertFalse(LoopRules.harlanWaitAllowed(EnumSet.noneOf(ApTask.class), waits));
    }

    // item 4
    @Test
    void questRetriesWaitThreeToSixMinutes() {
        for (int i = 0; i < 50; i++) {
            long ms = LoopRules.questRetryDelayMs(0, new Random(i));
            assertTrue(ms >= 3 * 60_000L && ms <= 6 * 60_000L, "delay " + ms);
        }
    }

    @Test
    void questRetryWaitsOutHarlansCooldown() {
        // the wait comes from the outcome (Outcome.blocked(reason, ms)), never from the reason text (D2)
        long ms = LoopRules.questRetryDelayMs(20 * 60_000L, new Random(1));
        assertTrue(ms >= 20 * 60_000L, "delay " + ms);
        assertTrue(LoopRules.questRetryDelayMs(25 * 60_000L, new Random(1)) >= 25 * 60_000L);
        // a park without a wait of its own ignores the cooldown, whatever its text says
        assertTrue(LoopRules.questRetryDelayMs(0, new Random(1)) <= 6 * 60_000L);
    }

    // item 6
    @Test
    void questNeedsRangedAndMagicXpSoNeitherMayBeProtected() {
        Map<Skill, Integer> lv = Map.of(Skill.ATTACK, 10, Skill.STRENGTH, 10, Skill.DEFENCE, 10);
        AccountSnapshot s = snap(Collections.emptyMap()).levels(lv).mudfootToDo(true).build();
        assertTrue(Planner.questDue(s, only(Skill.RANGED, Skill.MAGIC, Skill.ATTACK), false));
        Choices rangedOnly = only(Skill.RANGED);
        assertFalse(Planner.questDue(s, rangedOnly, false));
        assertNotNull(Planner.questSkipReason(rangedOnly));
        assertTrue(Planner.questSkipReason(rangedOnly).contains("Magic"));
        assertNull(Planner.questSkipReason(only(Skill.RANGED, Skill.MAGIC, Skill.ATTACK)));
    }

    // review 2, item 1: the retry latch
    @Test
    void aQuestParkedForRetryIsStillDueAfterRangedAndMagicFinish() {
        Map<ApTask, TaskState> done = new EnumMap<>(ApTask.class);
        for (ApTask t : ApTask.values()) done.put(t, TaskState.CLAIMED);
        Map<Skill, Integer> lv = Map.of(Skill.ATTACK, 10, Skill.STRENGTH, 10, Skill.DEFENCE, 10);
        AccountSnapshot s = snap(done).levels(lv).mudfootToDo(true).build();
        Choices c = only(Skill.RANGED, Skill.MAGIC, Skill.ATTACK);
        assertFalse(Planner.questDue(s, c, false));
        assertTrue(Planner.questDue(s.toBuilder().questLatched(true).build(), c, false));
        assertFalse(Planner.questDue(s.toBuilder().questLatched(true).build(), only(Skill.MAGIC, Skill.ATTACK), false));
    }

    // review 2, item 2: the ranger needs a stab style
    @Test
    void questNeedsAMeleeStyleThatTrainsNoProtectedSkill() {
        // Hitpoints protected (no Combat task chosen): every melee style would give it XP
        Choices skiller = Choices.from(Preset.SKILLER, Collections.emptyMap(), true, true, true);
        assertNotNull(Planner.questSkipReason(skiller));
        assertNull(Planner.questSkipReason(only(Skill.RANGED, Skill.MAGIC, Skill.ATTACK)));
    }

    // review 2, item 3
    @Test
    void aGivenUpQuestIsNotAFullFinish() {
        assertEquals("all tasks done; Mudfoot's Big Adventure was given up: quest: no outlaw",
                LoopRules.gaveUpFinish("quest: no outlaw"));
    }

    // review 2, item 5
    @Test
    void aHarlanWaitEndsWhenWhatItWaitsForChanges() {
        Set<ApTask> w = EnumSet.of(ApTask.RANGED_5);
        assertTrue(LoopRules.harlanWaitValid(true, false, w, EnumSet.of(ApTask.RANGED_5), true));
        assertFalse(LoopRules.harlanWaitValid(false, false, w, w, true));
        assertFalse(LoopRules.harlanWaitValid(true, true, w, w, true));
        assertFalse(LoopRules.harlanWaitValid(true, false, w, EnumSet.of(ApTask.MAGIC_5), true));
        assertFalse(LoopRules.harlanWaitValid(true, false, w, w, false));
    }

    // item 7
    @Test
    void aWaterStaffAnywhereCoversTheWaterRune() {
        AccountSnapshot base = AccountSnapshot.builder().levels(Map.of(Skill.MAGIC, 5)).bankKnown(true).build();
        assertTrue(Needs.forTask(ApTask.WIZARD_WATER_STRIKE, base).stream().anyMatch(n -> n.getAnyOf().contains(GearPlan.WATER)));
        for (AccountSnapshot s : new AccountSnapshot[]{
                base.toBuilder().bank(Map.of(GearPlan.STAFF_WATER, 1)).build(),
                base.toBuilder().inventory(Map.of(GearPlan.STAFF_WATER, 1)).build(),
                base.toBuilder().equipment(Map.of(GearPlan.STAFF_WATER, 1)).build()}) {
            assertTrue(Needs.forTask(ApTask.WIZARD_WATER_STRIKE, s).stream().noneMatch(n -> n.getAnyOf().contains(GearPlan.WATER)));
        }
    }

    // item 9
    @Test
    void aLampSetAsideIsNotChosenAgain() {
        Choices c = only(Skill.MINING);
        AccountSnapshot s = snap(Collections.emptyMap()).levels(Map.of(Skill.MINING, 1)).inventory(Map.of(ApTask.LAMP_ID, 1))
                .bank(Map.of(1265, 1)).build();
        assertEquals(Decision.Kind.USE_LAMP, Planner.next(s, c, PacingMode.SMART, new PlannerMemory(), TUNING, 0, new Random(1), false, 0,
                id -> 0, t -> 0).getKind());
        AccountSnapshot aside = s.toBuilder().setAside(Set.of(ApTask.LAMP_ID)).build();
        assertTrue(Planner.next(aside, c, PacingMode.SMART, new PlannerMemory(), TUNING, 0, new Random(1), false, 0,
                id -> 0, t -> 0).getKind() != Decision.Kind.USE_LAMP);
    }
}
