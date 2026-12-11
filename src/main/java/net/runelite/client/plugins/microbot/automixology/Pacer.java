package net.runelite.client.plugins.microbot.automixology;

import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Switches between two ways of playing, like a player whose attention comes and goes:
 * <ul>
 *   <li><b>Focused</b>: tick-perfect levers, straight to the vessel, next click in the same tick or one
 *   tick after a station finishes, straight back to the levers after a hand-in.</li>
 *   <li><b>Relaxed</b>: the earlier pace: one lever at a time (each waits for the last to land), a short
 *   pause after pulls and takes, 1-3 ticks before moving on from a station, a breather after a
 *   hand-in, and antiban pauses more often.</li>
 * </ul>
 * Stretches last a random time between the configured minimum and maximum (bunched towards the middle).
 */
final class Pacer
{
	private static final Logger log = LoggerFactory.getLogger(Pacer.class);

	enum Pace
	{
		FOCUSED("Focused"),
		RELAXED("Relaxed");

		final String displayName;

		Pace(String displayName)
		{
			this.displayName = displayName;
		}
	}

	private volatile Pace pace = Pace.FOCUSED;
	private volatile long switchAt = Long.MAX_VALUE;
	private volatile boolean enabled;

	/** Starts in a focused stretch. */
	void start(AutoMixologyConfig config)
	{
		enabled = config.pacing();
		pace = Pace.FOCUSED;
		switchAt = enabled ? System.currentTimeMillis() + stretchMs(config, Pace.FOCUSED) : Long.MAX_VALUE;
		if (enabled)
		{
			log.info("[AutoMixology] PACE Focused for {} s", (switchAt - System.currentTimeMillis()) / 1000);
		}
	}

	/**
	 * Moves to the other pace when the stretch is over. Turning the option off goes back to focused.
	 * True when the pace changed.
	 */
	boolean update(AutoMixologyConfig config)
	{
		long now = System.currentTimeMillis();
		if (!config.pacing())
		{
			enabled = false;
			switchAt = Long.MAX_VALUE;
			if (pace != Pace.FOCUSED)
			{
				pace = Pace.FOCUSED;
				log.info("[AutoMixology] PACE pacing turned off: Focused");
				return true;
			}
			return false;
		}
		if (!enabled)
		{
			start(config);
			return true;
		}
		if (now < switchAt)
		{
			return false;
		}
		pace = pace == Pace.FOCUSED ? Pace.RELAXED : Pace.FOCUSED;
		long ms = stretchMs(config, pace);
		switchAt = now + ms;
		log.info("[AutoMixology] PACE {} for {} s", pace.displayName, ms / 1000);
		return true;
	}

	boolean focused()
	{
		return pace == Pace.FOCUSED;
	}

	Pace pace()
	{
		return pace;
	}

	/** Time left in this stretch, or -1 when pacing is off. */
	long remainingMs()
	{
		return enabled ? Math.max(0, switchAt - System.currentTimeMillis()) : -1;
	}

	private static long stretchMs(AutoMixologyConfig config, Pace p)
	{
		int lo = p == Pace.FOCUSED ? config.focusedMinMinutes() : config.relaxedMinMinutes();
		int hi = p == Pace.FOCUSED ? config.focusedMaxMinutes() : config.relaxedMaxMinutes();
		if (hi < lo)
		{
			int t = lo;
			lo = hi;
			hi = t;
		}
		ThreadLocalRandom r = ThreadLocalRandom.current();
		double mid = (r.nextDouble() + r.nextDouble()) / 2; // triangular: mostly middling stretches
		double minutes = lo + (hi - lo) * mid;
		return Math.max(30_000L, (long) (minutes * 60_000));
	}

	// ---- the relaxed pace's timings

	/** Standing before the next click once a station finishes. */
	static long relaxedReactionMs()
	{
		ThreadLocalRandom r = ThreadLocalRandom.current();
		return r.nextDouble() < 0.7 ? r.nextInt(550, 950) : r.nextInt(1100, 1900);
	}

	/** After a lever pull lands, before the next one. */
	static long relaxedLeverGapMs()
	{
		return ThreadLocalRandom.current().nextInt(150, 500);
	}

	/** After taking a mix from the vessel. */
	static long relaxedAfterTakeMs()
	{
		return ThreadLocalRandom.current().nextInt(200, 650);
	}

	/** After a hand-in, before going back to the levers. */
	static long relaxedAfterHandInMs()
	{
		return ThreadLocalRandom.current().nextInt(800, 1600);
	}
}
