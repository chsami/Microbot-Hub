package net.runelite.client.plugins.microbot.automixology.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Which value a mixing-vessel slot varbit holds for each paste.
 *
 * Seen in game (2026-12-08, two sessions): mox 1, aga 2, lye 3. The vessel is a newest-first queue:
 * a pull puts its paste in slot 0 and shifts the others right, dropping slot 2 when full
 * ([2,0,0] + lye = [3,2,0]). The script still confirms the values from what it sees.
 *
 * Thread-safe (the overlay reads it while the script updates it).
 */
public final class MixerMap
{
	private final Map<Paste, Integer> valueByPaste = new EnumMap<>(Paste.class);
	private final Map<Paste, Boolean> confirmed = new EnumMap<>(Paste.class);

	public MixerMap()
	{
		reset();
	}

	public synchronized void reset()
	{
		valueByPaste.put(Paste.MOX, 1);
		valueByPaste.put(Paste.AGA, 2);
		valueByPaste.put(Paste.LYE, 3);
		for (Paste p : Paste.values())
		{
			confirmed.put(p, false);
		}
	}

	/** The paste for a slot value; null for 0 (empty) or a value not mapped to any paste. */
	public synchronized Paste decode(int value)
	{
		if (value <= 0)
		{
			return null;
		}
		for (Map.Entry<Paste, Integer> e : valueByPaste.entrySet())
		{
			if (e.getValue() == value)
			{
				return e.getKey();
			}
		}
		return null;
	}

	/**
	 * The vessel's contents, oldest first, from the three slot varbits. Empty slots are skipped;
	 * a filled slot with an unmapped value becomes null (unknown paste).
	 */
	public synchronized List<Paste> decodeSlots(int[] raw)
	{
		List<Paste> out = new ArrayList<>(3);
		for (int v : raw)
		{
			if (v > 0)
			{
				out.add(decode(v));
			}
		}
		return Collections.unmodifiableList(out);
	}

	/**
	 * Records that pulling {@code paste}'s lever put {@code value} in a slot.
	 *
	 * @return true if this changed the map (worth logging)
	 */
	public synchronized boolean learn(Paste paste, int value)
	{
		if (value <= 0)
		{
			return false;
		}
		confirmed.put(paste, true);
		Integer current = valueByPaste.get(paste);
		if (current != null && current == value)
		{
			return false;
		}
		// Another paste claimed this value: it can't be right, so mark it unknown (-1) until seen.
		for (Map.Entry<Paste, Integer> e : valueByPaste.entrySet())
		{
			if (e.getKey() != paste && e.getValue() == value)
			{
				e.setValue(-1);
				confirmed.put(e.getKey(), false);
			}
		}
		valueByPaste.put(paste, value);
		return true;
	}

	/**
	 * The value a lever pull just added, from the slot readings before and after it: slot 0 when the
	 * others moved one slot right (the game's newest-first queue), else the one empty slot that got
	 * filled. 0 if it can't tell.
	 */
	public static int addedValue(int[] before, int[] after)
	{
		if (before.length == 3 && after.length == 3 && after[0] > 0 && after[1] == before[0] && after[2] == before[1])
		{
			return after[0];
		}
		return singleFilledSlot(before, after);
	}

	/** Compares two raw slot readings: the value newly put in a previously empty slot, if that is the only change. */
	public static int singleFilledSlot(int[] before, int[] after)
	{
		int filled = 0;
		int changes = 0;
		for (int i = 0; i < before.length && i < after.length; i++)
		{
			if (before[i] != after[i])
			{
				changes++;
				if (before[i] == 0 && after[i] > 0)
				{
					filled = after[i];
				}
			}
		}
		return changes == 1 ? filled : 0;
	}

	/** "A=1 L=2 M=3" with a * after each value confirmed this session. */
	public synchronized String describe()
	{
		StringBuilder sb = new StringBuilder();
		for (Paste p : new Paste[]{Paste.AGA, Paste.LYE, Paste.MOX})
		{
			if (sb.length() > 0)
			{
				sb.append(' ');
			}
			int v = valueByPaste.get(p);
			sb.append(p.letter()).append('=').append(v < 0 ? "?" : String.valueOf(v));
			if (confirmed.get(p))
			{
				sb.append('*');
			}
		}
		return sb.toString();
	}
}
