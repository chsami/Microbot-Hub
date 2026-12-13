package net.runelite.client.plugins.microbot.automixology.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Pure decisions for the brewing loop: which open orders still need a potion, which potions in the
 * bag are ready for a station, and which lever to pull next. No game calls, so it can be unit-tested.
 */
public final class MixPlanner
{
	public static final int VESSEL_SIZE = 3;

	private MixPlanner()
	{
	}

	/** What the open orders still need, given the bag and the stations. */
	public static final class Plan
	{
		/** Open orders with no potion for them yet: make one at the vessel. */
		public final List<Order> toMake;
		/** Open orders whose unfinished potion is in the bag: take it to the order's station. */
		public final List<Order> toProcess;
		/** Unfinished potions in the bag that no open order needs. */
		public final Map<Mix, Integer> spare;

		Plan(List<Order> toMake, List<Order> toProcess, Map<Mix, Integer> spare)
		{
			this.toMake = Collections.unmodifiableList(toMake);
			this.toProcess = Collections.unmodifiableList(toProcess);
			this.spare = Collections.unmodifiableMap(spare);
		}
	}

	/** The mix to work on at the vessel and how many pulls it still needs: 0 means take it out now. */
	public static final class Step
	{
		public final Order order;
		public final int pulls;

		public Step(Order order, int pulls)
		{
			this.order = order;
			this.pulls = pulls;
		}

	}

	/**
	 * Covers each open order, in board order: first by a station already processing its mix with its
	 * modifier, then by an unfinished potion of its mix in the bag. Fulfilled orders need nothing.
	 *
	 * @param unfinishedInBag  count of unfinished potions per mix in the bag
	 * @param stationContents  the mix in each station right now (absent = empty)
	 */
	public static Plan plan(OrderBook book, Map<Mix, Integer> unfinishedInBag, Map<Modifier, Mix> stationContents)
	{
		Map<Mix, Integer> bag = new EnumMap<>(Mix.class);
		for (Map.Entry<Mix, Integer> e : unfinishedInBag.entrySet())
		{
			if (e.getValue() != null && e.getValue() > 0)
			{
				bag.put(e.getKey(), e.getValue());
			}
		}
		Map<Modifier, Mix> stations = new EnumMap<>(Modifier.class);
		stations.putAll(stationContents);

		List<Order> open = book.openOrders();
		List<Order> uncovered = new ArrayList<>();
		for (Order o : open)
		{
			if (stations.get(o.modifier()) == o.mix())
			{
				stations.remove(o.modifier());
			}
			else
			{
				uncovered.add(o);
			}
		}

		List<Order> toMake = new ArrayList<>();
		List<Order> toProcess = new ArrayList<>();
		for (Order o : uncovered)
		{
			int have = bag.getOrDefault(o.mix(), 0);
			if (have > 0)
			{
				bag.put(o.mix(), have - 1);
				toProcess.add(o);
			}
			else
			{
				toMake.add(o);
			}
		}

		Map<Mix, Integer> spare = new EnumMap<>(Mix.class);
		for (Map.Entry<Mix, Integer> e : bag.entrySet())
		{
			if (e.getValue() > 0)
			{
				spare.put(e.getKey(), e.getValue());
			}
		}
		return new Plan(toMake, toProcess, spare);
	}

	/**
	 * The vessel after pulling these levers, oldest paste dropped when full and shifted down
	 * (mox-lye-mox + aga = lye-mox-aga). The game may instead overwrite the oldest slot in place; the
	 * lever choice ({@link #nextLever}) works either way and the tests check both.
	 */
	public static List<Paste> afterPulls(List<Paste> slots, List<Paste> pulls)
	{
		List<Paste> v = new ArrayList<>(slots);
		for (Paste p : pulls)
		{
			v.add(p);
			while (v.size() > VESSEL_SIZE)
			{
				v.remove(0);
			}
		}
		return v;
	}

	/** True when the vessel holds exactly this mix's three pastes, in any order. */
	public static boolean holds(List<Paste> slots, Mix mix)
	{
		if (slots.size() != VESSEL_SIZE || slots.contains(null))
		{
			return false;
		}
		return counts(slots).equals(counts(mix.recipe()));
	}

	/** A partly filled vessel whose pastes are all part of the recipe: just add what's missing. */
	public static boolean fits(List<Paste> slots, Mix mix)
	{
		if (slots.size() >= VESSEL_SIZE || slots.contains(null))
		{
			return false;
		}
		Map<Paste, Integer> have = counts(slots);
		Map<Paste, Integer> need = counts(mix.recipe());
		for (Map.Entry<Paste, Integer> e : have.entrySet())
		{
			if (e.getValue() > need.getOrDefault(e.getKey(), 0))
			{
				return false;
			}
		}
		return true;
	}

	/** Pulls still needed if we only add pastes (vessel fits the recipe), else 3 (overwrite all). */
	public static int pullsNeeded(List<Paste> slots, Mix mix)
	{
		if (holds(slots, mix))
		{
			return 0;
		}
		return fits(slots, mix) ? VESSEL_SIZE - slots.size() : VESSEL_SIZE;
	}

	/**
	 * The lever to pull next for this mix, or null if the vessel already holds it.
	 *
	 * Partly filled and fitting: the first recipe paste that's missing. Otherwise the recipe in order,
	 * {@code seq} counting the overwrite pulls made so far for this mix: three in a row leave exactly the
	 * recipe in the vessel however the game picks the slot to overwrite (always the oldest paste).
	 */
	public static Paste nextLever(List<Paste> slots, Mix mix, int seq)
	{
		if (holds(slots, mix))
		{
			return null;
		}
		if (fits(slots, mix))
		{
			Map<Paste, Integer> have = counts(slots);
			for (Paste p : mix.recipe())
			{
				int n = have.getOrDefault(p, 0);
				if (n > 0)
				{
					have.put(p, n - 1);
				}
				else
				{
					return p;
				}
			}
		}
		return mix.recipe().get(Math.floorMod(seq, VESSEL_SIZE));
	}

	/**
	 * Of the orders that need a potion, the one to work on: the current target if it still needs one
	 * (so we don't flip between mixes mid-way), else the one the vessel is closest to (ties: board order).
	 */
	public static Step nextToMake(List<Paste> slots, List<Order> toMake, Mix currentTarget)
	{
		Step best = null;
		for (Order o : toMake)
		{
			int k = pullsNeeded(slots, o.mix());
			if (k == 0)
			{
				return new Step(o, 0);
			}
			if (o.mix() == currentTarget && (best == null || best.order.mix() != currentTarget))
			{
				best = new Step(o, k);
				continue;
			}
			if (best == null || (best.order.mix() != currentTarget && k < best.pulls))
			{
				best = new Step(o, k);
			}
		}
		return best;
	}

	/** Same as {@link #nextToMake(List, List, Mix)} with no current target. */
	public static Step nextToMake(List<Paste> slots, List<Order> toMake)
	{
		return nextToMake(slots, toMake, null);
	}

	private static Map<Paste, Integer> counts(List<Paste> pastes)
	{
		Map<Paste, Integer> m = new EnumMap<>(Paste.class);
		for (Paste p : pastes)
		{
			m.merge(p, 1, Integer::sum);
		}
		return m;
	}
}
