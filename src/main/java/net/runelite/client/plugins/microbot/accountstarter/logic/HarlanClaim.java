package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.function.LongConsumer;

public final class HarlanClaim {
    static final long COOLDOWN_MS = 30 * 60_000L;

    private static volatile long claimedAt;
    private static volatile LongConsumer saver = ms -> { };

    private HarlanClaim() {}

    public static void load(long lastClaimMs, LongConsumer save) {
        claimedAt = lastClaimMs;
        saver = save;
    }

    /** Drops the saver on script shutdown so a stale script cannot write into the next account's state. */
    public static void clearSaver() {
        saver = ms -> { };
    }

    public static void claimed(long nowMs) {
        claimedAt = nowMs;
        saver.accept(nowMs);
    }

    public static boolean ready(long nowMs) {
        return ready(claimedAt, nowMs);
    }

    public static long minutesLeft(long nowMs) {
        return minutesLeft(claimedAt, nowMs);
    }

    static long minutesLeft(long lastClaimMs, long nowMs) {
        return ready(lastClaimMs, nowMs) ? 0 : (COOLDOWN_MS - (nowMs - lastClaimMs) + 59_999) / 60_000;
    }

    static boolean ready(long lastClaimMs, long nowMs) {
        return lastClaimMs == 0 || nowMs - lastClaimMs >= COOLDOWN_MS;
    }
}
