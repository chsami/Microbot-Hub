package net.runelite.client.plugins.microbot.automixology.data;

/** Config dropdown: herbs that make mox paste. */
public enum MoxHerb
{
	GUAM(Herb.GUAM),
	MARRENTILL(Herb.MARRENTILL),
	TARROMIN(Herb.TARROMIN),
	HARRALANDER(Herb.HARRALANDER);

	private final Herb herb;

	MoxHerb(Herb herb)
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
