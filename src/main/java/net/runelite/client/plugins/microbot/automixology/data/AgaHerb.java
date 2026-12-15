package net.runelite.client.plugins.microbot.automixology.data;

/** Config dropdown: herbs that make aga paste. */
public enum AgaHerb
{
	IRIT(Herb.IRIT),
	HUASCA(Herb.HUASCA),
	CADANTINE(Herb.CADANTINE),
	LANTADYME(Herb.LANTADYME),
	DWARF_WEED(Herb.DWARF_WEED),
	TORSTOL(Herb.TORSTOL);

	private final Herb herb;

	AgaHerb(Herb herb)
	{
		this.herb = herb;
	}

	public Herb herb()
	{
		return herb;
	}

	@Override
	public String toString()
	{
		return herb.cleanName();
	}
}
