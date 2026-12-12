package net.runelite.client.plugins.microbot.herbsweep;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.inject.Singleton;

/**
 * What the script publishes for the panel and overlay. Written on the script thread, read on the
 * Swing / client threads: every field is a volatile reference to an immutable value.
 */
@Singleton
public final class SweepStatus
{
	public volatile String state = "Idle";
	public volatile String job = "";
	public volatile String message = "Set up your sweep, then press Start.";
	public volatile int trips;
	public volatile int potionsMade;
	public volatile int herbsCleaned;
	public volatile int unfMade;
	public volatile int ground;
	/** Secondaries the prescription goggles saved (counted where the bag shows it). */
	public volatile int secondariesSaved;
	public volatile int xpGained;
	public volatile long startedAt;
	public volatile boolean running;
	public volatile List<String> skipped = Collections.emptyList();
	/** One-off problems (missing gear, Degrime off...), oldest first. */
	public volatile List<String> warnings = Collections.emptyList();
	/** Bank + inventory counts of every relevant item at the last bank visit; empty before one. */
	public volatile Map<Integer, Integer> bankCounts = Collections.emptyMap();

	public void reset()
	{
		state = "Idle";
		job = "";
		trips = 0;
		potionsMade = 0;
		herbsCleaned = 0;
		unfMade = 0;
		ground = 0;
		secondariesSaved = 0;
		xpGained = 0;
		startedAt = 0;
		skipped = Collections.emptyList();
		warnings = Collections.emptyList();
	}

	public long elapsedMs()
	{
		long start = startedAt;
		return start == 0 ? 0 : System.currentTimeMillis() - start;
	}

	public int xpPerHour()
	{
		long ms = elapsedMs();
		return ms < 60_000 ? 0 : (int) (xpGained * 3_600_000L / ms);
	}
}
