package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.runelite.client.plugins.microbot.accountstarter.logic.Recovery.Source;
import net.runelite.client.plugins.microbot.accountstarter.logic.Recovery.Verdict;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;
import org.junit.jupiter.api.Test;

/** Quest parks count per stage; a lamp failure holds the lamp off for a while, and only repeated failures shelve it. */
class RecoveryQuestLampTest {
    private static final long NOW = 10 * 3_600_000L;
    private static final Decision QUEST = new Decision(Decision.Kind.DO_QUEST, null, null, "r", Map.of());
    private static final Decision LAMP = new Decision(Decision.Kind.USE_LAMP, null, null, "r", Map.of());

    private final Recovery rec = new Recovery();
    private final Random random = new Random(1);

    private static AccountSnapshot stage(int stage) {
        return AccountSnapshot.builder().loggedIn(true).questStage(stage).build();
    }

    private Verdict parkQuest(int stage, boolean questOnly) {
        return rec.settle(new Recovery.Attempt(QUEST, Source.OTHER, 0, false, stage(stage), stage(stage), questOnly),
                Outcome.parked("quest: at " + stage), NOW, random).getVerdict();
    }

    private void failLamp(Outcome o, long now) {
        rec.settle(new Recovery.Attempt(LAMP, Source.LAMP, 77, false, stage(0), stage(0), false), o, now, random);
    }

    private Set<Integer> setAside(long now) {
        return rec.overlay(stage(0), now, true).getSetAside();
    }

    @Test
    void parksAtThreeDifferentStagesDoNotGiveTheQuestUp() {
        assertEquals(Verdict.CLEAR, parkQuest(4, true));
        assertEquals(Verdict.CLEAR, parkQuest(6, true));
        assertEquals(Verdict.CLEAR, parkQuest(8, true));
        assertNull(rec.getQuestGaveUpReason(), "each park was at a new stage");
        assertEquals(Verdict.CLEAR, parkQuest(8, true));
        assertEquals(Verdict.STOP, parkQuest(8, true), "three parks at one stage still give up a quest-only run");
        assertEquals("quest: at 8", rec.getQuestGaveUpReason());
    }

    @Test
    void anUnknownStageDoesNotResetTheParkCount() {
        assertEquals(Verdict.CLEAR, parkQuest(8, true));
        assertEquals(Verdict.CLEAR, parkQuest(0, true), "0 mid-quest is an unloaded varbit, not a new stage");
        assertEquals(Verdict.STOP, parkQuest(8, true), "the third park at stage 8 still gives up");
    }

    @Test
    void anOddStageIsUnknownToo() {
        assertTrue(Recovery.knownQuestStage(8));
        assertTrue(!Recovery.knownQuestStage(0) && !Recovery.knownQuestStage(9) && !Recovery.knownQuestStage(32)
                && !Recovery.knownQuestStage(-1));
    }

    @Test
    void oneLampFailureHoldsTheLampOffForAWhileNotTheSession() {
        failLamp(Outcome.parked("could not use the antique lamp"), NOW);
        assertEquals(Set.of(77), setAside(NOW));
        long later = NOW + LoopRules.PARK_RETRY_MS + LoopRules.PARK_RETRY_SPREAD_MS;
        assertEquals(Set.of(), setAside(later), "tried again after the delay");
        failLamp(Outcome.parked("again"), later);
        failLamp(Outcome.parked("and again"), later);
        assertTrue(setAside(Long.MAX_VALUE - 1).contains(77), "the third failure shelves it for the session");
    }

    @Test
    void aLampWithNoSkillToGoToIsShelvedAtOnce() {
        failLamp(Outcome.unavailable("no chosen skill"), NOW);
        assertTrue(setAside(Long.MAX_VALUE - 1).contains(77));
    }
}
