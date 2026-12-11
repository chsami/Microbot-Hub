package net.runelite.client.plugins.microbot.automixology.data;

/** What to take out of the bank to refine into paste. */
public enum PasteSource
{
	HERBS("Clean herbs only"),
	UNF("Unfinished potions only"),
	HERBS_THEN_UNF("Herbs, then unf potions"),
	UNF_THEN_HERBS("Unf potions, then herbs");

	private final String label;

	PasteSource(String label)
	{
		this.label = label;
	}

	/** Item ids to look for in the bank, in the order to try them. */
	public int[] itemIds(Herb herb)
	{
		switch (this)
		{
			case HERBS:
				return new int[]{herb.cleanId()};
			case UNF:
				return new int[]{herb.unfId()};
			case UNF_THEN_HERBS:
				return new int[]{herb.unfId(), herb.cleanId()};
			case HERBS_THEN_UNF:
			default:
				return new int[]{herb.cleanId(), herb.unfId()};
		}
	}

	/** "Guam leaf or Guam potion (unf)" for messages. */
	public String describe(Herb herb)
	{
		switch (this)
		{
			case HERBS:
				return herb.cleanName();
			case UNF:
				return herb.unfName();
			default:
				return herb.cleanName() + " or " + herb.unfName();
		}
	}

	@Override
	public String toString()
	{
		return label;
	}
}
