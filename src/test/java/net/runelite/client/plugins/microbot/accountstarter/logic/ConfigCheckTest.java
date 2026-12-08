package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.api.Skill;
import org.junit.jupiter.api.Test;

class ConfigCheckTest {
    private static Choices custom(Skill... on) {
        Map<Skill, Integer> t = new EnumMap<>(Skill.class);
        for (Skill s : on) t.put(s, 20);
        return Choices.from(Preset.CUSTOM, t, false, false, false);
    }

    private static ConfigCheck.Result check(Choices c, Preset preset, boolean questOnly, LampChoice lamp, QuestLampChoice quest,
                                            boolean shops, int budget) {
        return ConfigCheck.check(c, preset, questOnly, true, lamp, quest, shops, budget);
    }

    private static ConfigCheck.Result plain(Choices c) {
        return check(c, Preset.CUSTOM, false, LampChoice.AUTO, QuestLampChoice.AUTO, false, 0);
    }

    @Test
    void everySkillOffBlocks() {
        ConfigCheck.Result r = plain(custom());
        assertTrue(r.blocked());
        assertEquals(List.of("Choose skills: every skill is Off, nothing to do"), r.getErrors());
    }

    @Test
    void questOnlyNeverBlocksAndNotesIgnoredSettings() {
        ConfigCheck.Result r = check(Choices.questOnly(), Preset.SKILLER, true, LampChoice.AUTO, QuestLampChoice.AUTO, true, 0);
        assertFalse(r.blocked());
        assertEquals(List.of("Quest only ignores Paths and skill settings"), r.getNotes());
        assertTrue(check(Choices.questOnly(), Preset.EVERYTHING, true, LampChoice.AUTO, QuestLampChoice.AUTO, true, 0).getNotes().isEmpty());
    }

    @Test
    void aQuestThatCannotRunIsNoted() {
        ConfigCheck.Result r = plain(custom(Skill.RANGED));
        assertFalse(r.blocked());
        assertTrue(r.getNotes().get(0).contains("Magic"), r.getNotes().toString());
        assertTrue(plain(custom(Skill.RANGED, Skill.MAGIC, Skill.ATTACK)).getNotes().isEmpty());
    }

    @Test
    void aProtectedLampSkillSaysWhereTheLampGoes() {
        Choices c = Choices.from(Preset.CUSTOM, Map.of(Skill.ATTACK, 20, Skill.RANGED, 20, Skill.MAGIC, 20, Skill.FISHING, 5), false, false, false);
        ConfigCheck.Result r = check(c, Preset.CUSTOM, false, LampChoice.MINING, QuestLampChoice.PRAYER, false, 0);
        assertTrue(r.getNotes().contains("Lamp of the Gatherer: Mining is Off, so they go to Fishing"), r.getNotes().toString());
        assertTrue(r.getNotes().stream().anyMatch(n -> n.startsWith("Quest lamps: Prayer is Off, so they go to ")), r.getNotes().toString());
        ConfigCheck.Result unused = check(custom(Skill.RANGED, Skill.MAGIC, Skill.ATTACK), Preset.CUSTOM, false, LampChoice.MINING, QuestLampChoice.AUTO, false, 0);
        assertTrue(unused.getNotes().contains("Lamp of the Gatherer: Mining is Off, so they stay unused"), unused.getNotes().toString());
    }

    @Test
    void theDefaultShopsWithNoBudgetIsNotNoise() {
        Choices c = custom(Skill.RANGED, Skill.MAGIC, Skill.ATTACK);
        assertTrue(check(c, Preset.CUSTOM, false, LampChoice.AUTO, QuestLampChoice.AUTO, true, 0).getNotes().stream().noneMatch(n -> n.contains("Spending limit")));
    }

    @Test
    void anIronmanQuestOnlyRunStillGoesToTheQuest() {
        Progress ironman = new Progress(Map.of(), Map.of(), Set.of(), true, Set.of(), true);
        AccountSnapshot s = AccountSnapshot.builder().loggedIn(true).mudfootToDo(true).progress(ironman).build();
        assertEquals(Decision.Kind.DO_QUEST, Planner.questOnly(s, false).getKind());
        assertEquals(Decision.Kind.STOP, Planner.next(s, Choices.from(Preset.EVERYTHING, Map.of(), false, false, false), PacingMode.SMART,
                new PlannerMemory(), new PlannerTuning(0, 3, 1000, 2000, 1.25, 0), 0L, new java.util.Random(1), false, 0, id -> 0, t -> 0).getKind());
    }
}
