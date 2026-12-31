package net.runelite.client.plugins.microbot.butterflycatcher;

import net.runelite.api.ChatMessageType;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

class UnreachableTargets {

    static final long SKIP_MS = 30_000;

    private static final int NO_TARGET = -1;

    private final Map<Integer, Long> skippedUntil = new ConcurrentHashMap<>();
    private int clickedIndex = NO_TARGET;

    static boolean isCantReachMessage(ChatMessageType type, String message) {
        return (type == ChatMessageType.ENGINE || type == ChatMessageType.GAMEMESSAGE)
                && "I can't reach that!".equalsIgnoreCase(message);
    }

    synchronized void clicking(int npcIndex) {
        clickedIndex = npcIndex;
    }

    synchronized boolean skipClicked(long now) {
        if (clickedIndex == NO_TARGET) return false;
        skippedUntil.put(clickedIndex, now + SKIP_MS);
        clickedIndex = NO_TARGET;
        return true;
    }

    boolean isSkipped(int npcIndex, long now) {
        Long until = skippedUntil.get(npcIndex);
        return until != null && now < until;
    }

    synchronized void clear() {
        skippedUntil.clear();
        clickedIndex = NO_TARGET;
    }
}
