package net.runelite.client.plugins.microbot.accountstarter;

import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.FocusPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerMemory;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.logic.Progress;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AltPathPlannerTest {
    private static final PlannerTuning TUNING = new PlannerTuning(0, 3, 1000, 2000, 1.25, 0);
    private static final Map<Integer, Integer> MAGIC_KIT = Map.of(1379, 1, 556, 200, 558, 200, 555, 200);
    private static final Map<Integer, Integer> BOW_ONLY = Map.of(841, 1);

    private static Progress progress(ApPath alt, Map<ApTask, TaskState> tasks) {
        return new Progress(tasks, Collections.emptyMap(), Collections.emptySet(), true,
                alt == null ? Collections.emptySet() : EnumSet.of(alt), false);
    }

    private static Map<ApTask, TaskState> claimed(ApTask... done) {
        Map<ApTask, TaskState> m = new EnumMap<>(ApTask.class);
        for (ApTask t : done) m.put(t, TaskState.CLAIMED);
        return m;
    }

    private static Choices only(Progress p, Skill... skills) {
        Map<Skill, Integer> m = new EnumMap<>(Skill.class);
        for (Skill s : skills) m.put(s, 20);
        return Choices.from(Preset.CUSTOM, m, true, true, true).withAlternatives(p);
    }

    private static AccountSnapshot.AccountSnapshotBuilder snap(Progress p) {
        return AccountSnapshot.builder().loggedIn(true).bankKnown(true).starterKitClaimed(true).progress(p);
    }

    private static Decision next(AccountSnapshot s, Choices c) {
        return Planner.next(s, c, PacingMode.SMART, new PlannerMemory(), TUNING, 0, new Random(1), true, 0, id -> 100, t -> 0);
    }

    @Test
    void wizardTasksRunInOrder() {
        Progress p0 = progress(ApPath.WIZARD, claimed());
        assertEquals(ApTask.WIZARD_MAGIC_5, next(snap(p0).bank(MAGIC_KIT).build(), only(p0, Skill.MAGIC)).getTask());
        Progress p1 = progress(ApPath.WIZARD, claimed(ApTask.WIZARD_MAGIC_5));
        assertEquals(ApTask.WIZARD_WATER_STRIKE,
                next(snap(p1).levels(Map.of(Skill.MAGIC, 5)).bank(MAGIC_KIT).build(), only(p1, Skill.MAGIC)).getTask());
        Progress p2 = progress(ApPath.WIZARD, claimed(ApTask.WIZARD_MAGIC_5, ApTask.WIZARD_WATER_STRIKE));
        assertEquals(ApTask.WIZARD_MAGIC_10,
                next(snap(p2).levels(Map.of(Skill.MAGIC, 5)).bank(MAGIC_KIT).build(), only(p2, Skill.MAGIC)).getTask());
    }

    @Test
    void protectedMagicNeverPicksWizardTasks() {
        Progress p = progress(ApPath.WIZARD, claimed());
        Choices c = only(p, Skill.RANGED);
        assertTrue(c.getChosen().stream().noneMatch(t -> t.path() == ApPath.WIZARD));
        Decision d = next(snap(p).bank(BOW_ONLY).build(), c);
        assertTrue(d.getTask() == null || d.getTask().path() != ApPath.WIZARD);
    }

    @Test
    void waterStrikeWaitsForMagicFive() {
        Progress p = progress(ApPath.WIZARD, claimed(ApTask.WIZARD_MAGIC_5));
        Decision d = next(snap(p).levels(Map.of(Skill.MAGIC, 4)).bank(MAGIC_KIT).build(), only(p, Skill.MAGIC));
        assertNotEquals(ApTask.WIZARD_WATER_STRIKE, d.getTask());
        assertTrue(d.getParked().containsKey(ApTask.WIZARD_WATER_STRIKE));
    }

    @Test
    void ironArrowsParkedUntilArrowsOwned() {
        Progress p = progress(ApPath.RANGER, claimed(ApTask.RANGER_RANGED_5));
        Choices c = only(p, Skill.RANGED);
        Decision d = next(snap(p).bank(BOW_ONLY).build(), c);
        assertNotEquals(ApTask.RANGER_IRON_ARROWS, d.getTask());
        assertTrue(d.getParked().get(ApTask.RANGER_IRON_ARROWS).contains("iron arrows"));
        assertEquals(ApTask.RANGER_IRON_ARROWS,
                next(snap(p).bank(Map.of(841, 1, 884, 100)).build(), c).getTask());
    }

    @Test
    void anyStarterKitIsOpened() {
        Progress p = progress(ApPath.WARRIOR, claimed());
        Decision d = next(snap(p).starterKitClaimed(false).inventory(Map.of(24859, 1)).build(), only(p, Skill.ATTACK));
        assertEquals(Kind.STARTER_KIT, d.getKind());
    }

    @Test
    void normalAccountKeepsItsCombatTasks() {
        Progress p = progress(null, claimed());
        Choices base = Choices.from(Preset.EVERYTHING, Collections.emptyMap(), true, true, true);
        assertSame(base, base.withAlternatives(p));
        assertTrue(base.getChosen().stream().noneMatch(ApTask::alternative));
    }

    @Test
    void alternativeAccountDropsCombatPathTasks() {
        Progress p = progress(ApPath.WARRIOR, claimed());
        Choices c = Choices.from(Preset.EVERYTHING, Collections.emptyMap(), true, true, true).withAlternatives(p);
        assertTrue(c.getChosen().stream().noneMatch(t -> t.path() == ApPath.COMBAT));
        assertTrue(c.getChosen().containsAll(ApTask.of(ApPath.WARRIOR)));
        assertTrue(c.getChosen().stream().noneMatch(t -> t.path() == ApPath.WIZARD || t.path() == ApPath.RANGER));
    }

    @Test
    void questRunsAfterWarriorTasksBeforeWizardAndRangerTasks() {
        Progress p = new Progress(claimed(ApTask.WARRIOR_ATTACK_5, ApTask.WARRIOR_STRENGTH_5, ApTask.WARRIOR_DEFENCE_5),
                Collections.emptyMap(), Collections.emptySet(), true,
                EnumSet.of(ApPath.WARRIOR, ApPath.WIZARD, ApPath.RANGER), false);
        Choices c = only(p, Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED, Skill.MAGIC);
        Map<Skill, Integer> five = Map.of(Skill.ATTACK, 5, Skill.STRENGTH, 5, Skill.DEFENCE, 5);
        assertEquals(Kind.DO_QUEST, next(snap(p).levels(five).mudfootToDo(true).bank(MAGIC_KIT).build(), c).getKind());
        Map<Skill, Integer> four = Map.of(Skill.ATTACK, 5, Skill.STRENGTH, 5, Skill.DEFENCE, 4);
        assertNotEquals(Kind.DO_QUEST, next(snap(p).levels(four).mudfootToDo(true).bank(MAGIC_KIT).build(), c).getKind());
        // quest done: the Wizard/Ranger tasks proceed
        Decision after = next(snap(p).levels(five).bank(MAGIC_KIT).build(), c);
        assertEquals(Kind.DO_TASK, after.getKind());
        assertTrue(after.getTask().path() != ApPath.WARRIOR);
    }

    @Test
    void alternativeTasksNeedNoFocus() {
        assertFalse(FocusPlan.needed(ApTask.WIZARD_MAGIC_5, 0, 13, 0));
    }

    @Test
    void theGamesNextFocusIsKeptInsteadOfSwitchingPaths() {
        Progress p = progress(null, claimed(ApTask.WOODCUTTING_5));
        Choices c = only(p, Skill.MINING, Skill.STRENGTH);
        Decision d = next(snap(p).levels(Map.of(Skill.MINING, 1, Skill.STRENGTH, 1)).inventory(Map.of(1265, 1, 1277, 1))
                .gameFocus(FocusPlan.focused(1, 0, ApTask.MINING_5.focusIndex())).build(), c);
        assertEquals(ApTask.MINING_5, d.getTask());
        assertEquals(ApTask.MINING_5, FocusPlan.focused(1, 0, ApTask.MINING_5.focusIndex()));
        assertEquals(null, FocusPlan.focused(2047, 0, 0));
    }

    @Test
    void aFinishedTasksStaleFocusHandsOnToThePathsNextTask() {
        Map<ApTask, TaskState> m = claimed(ApTask.WOODCUTTING_5);
        m.put(ApTask.MINING_5, TaskState.DONE_UNCLAIMED);
        Progress p = progress(null, m);
        Choices c = only(p, Skill.FISHING, Skill.ATTACK);
        Decision d = next(snap(p).levels(Map.of(Skill.FISHING, 1, Skill.ATTACK, 1)).inventory(Map.of(303, 1, 1277, 1))
                .gameFocus(ApTask.MINING_5).build(), c);
        assertEquals(ApTask.FISHING_5, d.getTask());
    }

    @Test
    void aPathsLastTaskIsFinishedBeforeTheOtherPath() {
        Progress p = progress(null, claimed(ApTask.WOODCUTTING_5, ApTask.MINING_5));
        Choices c = only(p, Skill.FISHING, Skill.WOODCUTTING, Skill.MINING, Skill.ATTACK);
        Decision d = next(snap(p).levels(Map.of(Skill.FISHING, 1, Skill.ATTACK, 1)).inventory(Map.of(303, 1, 1277, 1))
                .gameFocus(ApTask.ATTACK_5).build(), c);
        assertEquals(ApTask.FISHING_5, d.getTask());
    }
}
