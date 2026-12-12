package net.runelite.client.plugins.microbot.herbsweep.plan;

import java.util.Collections;
import java.util.List;
import net.runelite.client.plugins.microbot.herbsweep.data.Herb;

/** One bank trip's worth of work, chosen by {@link Planner} from what the bank holds. */
public final class Job
{
	public enum Kind
	{
		/** "Empty to bank" on the reagent pouch, so the bank count of a secondary is the whole story. */
		POUCH_EMPTY,
		GRIND,
		CLEAN,
		UNF,
		BREW,
		UPGRADE
	}

	/** An item the inventory must hold, exactly {@code qty} of it, before the trip starts. */
	public static final class Need
	{
		public final int id;
		public final int qty;

		public Need(int id, int qty)
		{
			this.id = id;
			this.qty = qty;
		}

		@Override
		public String toString()
		{
			return qty + "x" + id;
		}
	}

	public final Kind kind;
	/** Stable id for failure tracking: the same work gets the same key every trip. */
	public final String key;
	public final String label;
	/** Item used (clicked first). -1 for CLEAN / POUCH_EMPTY. */
	public final int useId;
	/** Item it's used on; also the input whose consumption counts as progress. */
	public final int onId;
	/** How many products this trip should give (unf/base potions or herbs taken). */
	public final int count;
	public final List<Need> loadout;
	/** Brew with the reagent pouch: fill it with {@link #pouchSecondaryId} before withdrawing the rest. */
	public final boolean pouch;
	public final int pouchSecondaryId;
	/** CLEAN only. */
	public final Herb herb;
	/** CLEAN only: cast Degrime instead of clicking each herb. */
	public final boolean degrime;

	private Job(Builder b)
	{
		kind = b.kind;
		key = b.key;
		label = b.label;
		useId = b.useId;
		onId = b.onId;
		count = b.count;
		loadout = Collections.unmodifiableList(b.loadout);
		pouch = b.pouch;
		pouchSecondaryId = b.pouchSecondaryId;
		herb = b.herb;
		degrime = b.degrime;
	}

	public static Builder builder(Kind kind, String key, String label)
	{
		return new Builder(kind, key, label);
	}

	@Override
	public String toString()
	{
		return kind + " " + label + " x" + count + (pouch ? " (pouch)" : "") + (degrime ? " (degrime)" : "")
			+ " loadout=" + loadout;
	}

	public static final class Builder
	{
		private final Kind kind;
		private final String key;
		private final String label;
		private int useId = -1;
		private int onId = -1;
		private int count;
		private List<Need> loadout = Collections.emptyList();
		private boolean pouch;
		private int pouchSecondaryId = -1;
		private Herb herb;
		private boolean degrime;

		private Builder(Kind kind, String key, String label)
		{
			this.kind = kind;
			this.key = key;
			this.label = label;
		}

		public Builder use(int useId, int onId)
		{
			this.useId = useId;
			this.onId = onId;
			return this;
		}

		public Builder onId(int onId)
		{
			this.onId = onId;
			return this;
		}

		public Builder count(int count)
		{
			this.count = count;
			return this;
		}

		public Builder loadout(List<Need> loadout)
		{
			this.loadout = loadout;
			return this;
		}

		public Builder pouch(int secondaryId)
		{
			this.pouch = true;
			this.pouchSecondaryId = secondaryId;
			return this;
		}

		public Builder herb(Herb herb, boolean degrime)
		{
			this.herb = herb;
			this.degrime = degrime;
			return this;
		}

		public Job build()
		{
			return new Job(this);
		}
	}
}
