package net.runelite.client.plugins.microbot.mmcaves;

final class MmCavesFallRecovery {
    static final long GIVE_UP_MS = 60000;

    private boolean active;
    private int bestDistance;
    private long lastProgressTime;

    void start(long now) {
        active = true;
        bestDistance = Integer.MAX_VALUE;
        lastProgressTime = now;
    }

    void clear() {
        active = false;
    }

    boolean shouldGiveUp(int distanceToEntrance, long now) {
        if (!active) return false;
        if (distanceToEntrance < bestDistance) {
            bestDistance = distanceToEntrance;
            lastProgressTime = now;
            return false;
        }
        return now - lastProgressTime >= GIVE_UP_MS;
    }
}
