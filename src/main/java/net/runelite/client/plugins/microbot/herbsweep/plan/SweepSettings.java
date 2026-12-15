package net.runelite.client.plugins.microbot.herbsweep.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.runelite.client.plugins.microbot.herbsweep.data.Grindable;
import net.runelite.client.plugins.microbot.herbsweep.data.Herb;
import net.runelite.client.plugins.microbot.herbsweep.data.Potion;
import net.runelite.client.plugins.microbot.herbsweep.data.Upgrade;

/**
 * What the player picked in the panel. Plain fields so Gson can store it in the profile config.
 * The script works from a {@link #copy()} taken when the sweep starts.
 */
public class SweepSettings
{
	public static final String CLEAN_ONLY = "CLEAN";
	public static final String UNF_ONLY = "UNF";

	public static final String ORDER_LOW_FIRST = "LOW_FIRST";
	public static final String ORDER_HIGH_FIRST = "HIGH_FIRST";

	public static class HerbChoice
	{
		public boolean enabled;
		/** {@link #CLEAN_ONLY}, {@link #UNF_ONLY} or a {@link Potion} name. */
		public String product;

		public HerbChoice()
		{
		}

		public HerbChoice(boolean enabled, String product)
		{
			this.enabled = enabled;
			this.product = product;
		}
	}

	public Map<String, HerbChoice> herbs = new LinkedHashMap<>();
	public List<String> upgrades = new ArrayList<>();
	public List<String> grinds = new ArrayList<>();
	public boolean degrime;
	public boolean goggles;
	public boolean amulet;
	public boolean pouch;
	public String order = ORDER_LOW_FIRST;
	public boolean logoutWhenDone;
	/** Bank trips as quick click sequences (default) instead of one checked action per tick. */
	public boolean fastBanking = true;

	public static SweepSettings defaults()
	{
		SweepSettings s = new SweepSettings();
		for (Grindable g : Grindable.values())
		{
			if (g.defaultOn)
			{
				s.grinds.add(g.name());
			}
		}
		return s;
	}

	/** Never null: an unknown herb reads as off, making its first potion. */
	public HerbChoice choice(Herb herb)
	{
		HerbChoice c = herbs.get(herb.name());
		if (c == null)
		{
			List<Potion> potions = Potion.forHerb(herb);
			return new HerbChoice(false, potions.isEmpty() ? UNF_ONLY : potions.get(0).name());
		}
		return c;
	}

	/** The potion chosen for this herb, or null for clean-only / unf-only (or an unknown name). */
	public Potion potionFor(Herb herb)
	{
		String product = choice(herb).product;
		if (product == null || CLEAN_ONLY.equals(product) || UNF_ONLY.equals(product))
		{
			return null;
		}
		try
		{
			Potion p = Potion.valueOf(product);
			return p.herb == herb ? p : null;
		}
		catch (IllegalArgumentException e)
		{
			return null;
		}
	}

	public boolean cleanOnly(Herb herb)
	{
		return CLEAN_ONLY.equals(choice(herb).product);
	}

	public boolean upgradeOn(Upgrade u)
	{
		return upgrades.contains(u.name());
	}

	public boolean grindOn(Grindable g)
	{
		return grinds.contains(g.name());
	}

	public SweepSettings copy()
	{
		SweepSettings s = new SweepSettings();
		for (Map.Entry<String, HerbChoice> e : herbs.entrySet())
		{
			HerbChoice c = e.getValue();
			if (c != null)
			{
				s.herbs.put(e.getKey(), new HerbChoice(c.enabled, c.product));
			}
		}
		s.upgrades = new ArrayList<>(upgrades);
		s.grinds = new ArrayList<>(grinds);
		s.degrime = degrime;
		s.goggles = goggles;
		s.amulet = amulet;
		s.pouch = pouch;
		s.order = order;
		s.logoutWhenDone = logoutWhenDone;
		s.fastBanking = fastBanking;
		return s;
	}

	/** Gson leaves missing collections null when reading an old or hand-edited value. */
	public SweepSettings normalised()
	{
		if (herbs == null)
		{
			herbs = new LinkedHashMap<>();
		}
		if (upgrades == null)
		{
			upgrades = new ArrayList<>();
		}
		if (grinds == null)
		{
			grinds = new ArrayList<>();
		}
		if (order == null)
		{
			order = ORDER_LOW_FIRST;
		}
		return this;
	}
}
