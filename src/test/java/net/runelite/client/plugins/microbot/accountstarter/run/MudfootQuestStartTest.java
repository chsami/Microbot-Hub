package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MudfootQuestStartTest {
    @Test
    void closedPromptCountsAsGone() {
        assertTrue(MudfootActivity.questStartGone(null));
    }

    @Test
    void openQuestStartPromptIsNotGone() {
        assertFalse(MudfootActivity.questStartGone("Start the Mudfoot's Big Adventure quest?"));
        assertFalse(MudfootActivity.questStartGone("START THE Mudfoot's Big Adventure quest?"));
    }

    @Test
    void anotherQuestionCountsAsGone() {
        assertTrue(MudfootActivity.questStartGone("Select an Option"));
        assertTrue(MudfootActivity.questStartGone(""));
    }
}
