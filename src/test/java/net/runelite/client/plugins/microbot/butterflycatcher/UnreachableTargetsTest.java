package net.runelite.client.plugins.microbot.butterflycatcher;

import net.runelite.api.ChatMessageType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnreachableTargetsTest {

    private static final int MOTH = 4651;
    private static final int OTHER_MOTH = 4660;
    private static final long NOW = 1_000_000L;

    private final UnreachableTargets targets = new UnreachableTargets();

    @Test
    void clickedMothIsNotSkippedWithoutCantReachMessage() {
        targets.clicking(MOTH);

        assertFalse(targets.isSkipped(MOTH, NOW));
    }

    @Test
    void onlyTheUnreachableMothIsSkipped() {
        targets.clicking(MOTH);

        assertTrue(targets.skipClicked(NOW));
        assertTrue(targets.isSkipped(MOTH, NOW));
        assertFalse(targets.isSkipped(OTHER_MOTH, NOW));
    }

    @Test
    void secondUnreachableMothIsSkippedToo() {
        targets.clicking(MOTH);
        targets.skipClicked(NOW);
        targets.clicking(OTHER_MOTH);
        targets.skipClicked(NOW);

        assertTrue(targets.isSkipped(MOTH, NOW));
        assertTrue(targets.isSkipped(OTHER_MOTH, NOW));
    }

    @Test
    void skippedMothIsTriedAgainAfterTheSkipExpires() {
        targets.clicking(MOTH);
        targets.skipClicked(NOW);

        assertTrue(targets.isSkipped(MOTH, NOW + UnreachableTargets.SKIP_MS - 1));
        assertFalse(targets.isSkipped(MOTH, NOW + UnreachableTargets.SKIP_MS));
    }

    @Test
    void messageWithoutOwnClickSkipsNothing() {
        assertFalse(targets.skipClicked(NOW));
    }

    @Test
    void clearForgetsSkippedMothAndClick() {
        targets.clicking(MOTH);
        targets.skipClicked(NOW);
        targets.clicking(OTHER_MOTH);
        targets.clear();

        assertFalse(targets.isSkipped(MOTH, NOW));
        assertFalse(targets.skipClicked(NOW));
    }

    @Test
    void onlyTheGameCantReachMessageCounts() {
        assertTrue(UnreachableTargets.isCantReachMessage(ChatMessageType.ENGINE, "I can't reach that!"));
        assertTrue(UnreachableTargets.isCantReachMessage(ChatMessageType.GAMEMESSAGE, "I can't reach that!"));
        assertFalse(UnreachableTargets.isCantReachMessage(ChatMessageType.PUBLICCHAT, "I can't reach that!"));
        assertFalse(UnreachableTargets.isCantReachMessage(ChatMessageType.ENGINE, "You catch and release the moonlight moth."));
        assertFalse(UnreachableTargets.isCantReachMessage(ChatMessageType.ENGINE, null));
    }
}
