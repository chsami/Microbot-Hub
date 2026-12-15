package net.runelite.client.plugins.microbot.automixology.data;

/** Config dropdown: herbs that make lye paste. */
public enum LyeHerb
{
	RANARR(Herb.RANARR),
	TOADFLAX(Herb.TOADFLAX),
	AVANTOE(Herb.AVANTOE),
	KWUARM(Herb.KWUARM),
	SNAPDRAGON(Herb.SNAPDRAGON);

	private final Herb herb;

	LyeHerb(Herb herb)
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
