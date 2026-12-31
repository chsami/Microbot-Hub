package net.runelite.client.plugins.microbot.automixology.data;

import java.util.Arrays;
import java.util.stream.Collectors;

/** What to take out of the bank to refine into paste. */
public enum PasteSource
{
	HERBS("Herbs"),
	UNF("Unfinished potions only"),
	HERBS_THEN_UNF("Herbs, then unf potions"),
	UNF_THEN_HERBS("Unf potions, then herbs");

	private final String label;

	PasteSource(String label)
	{
		this.label = label;
	}

	/** Item ids to look for in the bank, in the order to try them. */
	public int[] itemIds(Herb herb, boolean includeGrimy)
	{
		int clean = herb.cleanId();
		int grimy = herb.grimyId();
		int unf = herb.unfId();
		switch (this)
		{
			case HERBS:
				return includeGrimy ? new int[]{clean, grimy} : new int[]{clean};
			case UNF:
				return new int[]{unf};
			case UNF_THEN_HERBS:
				return includeGrimy ? new int[]{unf, clean, grimy} : new int[]{unf, clean};
			case HERBS_THEN_UNF:
			default:
				return includeGrimy ? new int[]{clean, grimy, unf} : new int[]{clean, unf};
		}
	}

	/** "Guam leaf or Guam potion (unf)" for messages. */
	public String describe(Herb herb, boolean includeGrimy)
	{
		return Arrays.stream(itemIds(herb, includeGrimy)).mapToObj(herb::itemName).collect(Collectors.joining(" or "));
	}

	@Override
	public String toString()
	{
		return label;
	}
}
