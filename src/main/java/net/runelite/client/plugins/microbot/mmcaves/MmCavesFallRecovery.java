package net.runelite.client.plugins.microbot.mmcaves;

import net.runelite.api.coords.WorldPoint;

final class MmCavesFallRecovery {
    static final long GIVE_UP_MS = 60000;
    static final int MAX_FALLS_IN_A_ROW = 3;

    private boolean active;
    private WorldPoint lastLocation;
    private long lastProgressTime;
    private int falls;

    void start(long now) {
        if (active) return;
        active = true;
        falls++;
        lastLocation = null;
        lastProgressTime = now;
    }

    void clear() {
        active = false;
    }

    void reset() {
        active = false;
        falls = 0;
    }

    void routeCompleted() {
        falls = 0;
    }

    int falls() {
        return falls;
    }

    boolean tooManyFalls() {
        return falls >= MAX_FALLS_IN_A_ROW;
    }

    boolean shouldGiveUp(WorldPoint location, long now) {
        if (!active) return false;
        if (location != null && !location.equals(lastLocation)) {
            lastLocation = location;
            lastProgressTime = now;
            return false;
        }
        return now - lastProgressTime >= GIVE_UP_MS;
    }
}
