package net.runelite.client.plugins.microbot.scootslms;
/** Elapsed liveness uses only monotonic time; wall clock is diagnostic metadata. */
final class HeartbeatClock {
 static long ageMillis(long nowNanos,long lastNanos){return Math.max(0,java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(nowNanos-lastNanos));}
 static boolean expired(long nowNanos,long lastNanos){return ageMillis(nowNanos,lastNanos)>1800;}
}
