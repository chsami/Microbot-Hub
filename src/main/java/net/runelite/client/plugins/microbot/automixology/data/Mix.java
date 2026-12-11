package net.runelite.client.plugins.microbot.automixology.data;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.runelite.api.gameval.ItemID;

import static net.runelite.client.plugins.microbot.automixology.data.Paste.AGA;
import static net.runelite.client.plugins.microbot.automixology.data.Paste.LYE;
import static net.runelite.client.plugins.microbot.automixology.data.Paste.MOX;

/**
 * The ten mixes, in the game's order: an order's type varbit and a station's potion varbit hold
 * {@code ordinal() + 1}. The unfinished item comes out of the mixing vessel; a station turns it into
 * the finished item (the same finished item whichever station processed it).
 */
public enum Mix
{
	MAMMOTH_MIGHT_MIX("Mammoth-might mix", ItemID.MM_POTION_MMM_UNFINISHED, ItemID.MM_POTION_MMM_FINISHED, MOX, MOX, MOX),
	MYSTIC_MANA_AMALGAM("Mystic mana amalgam", ItemID.MM_POTION_MMA_UNFINISHED, ItemID.MM_POTION_MMA_FINISHED, MOX, MOX, AGA),
	MARLEYS_MOONLIGHT("Marley's moonlight", ItemID.MM_POTION_MML_UNFINISHED, ItemID.MM_POTION_MML_FINISHED, MOX, MOX, LYE),
	ALCO_AUGMENTATOR("Alco-augmentator", ItemID.MM_POTION_AAA_UNFINISHED, ItemID.MM_POTION_AAA_FINISHED, AGA, AGA, AGA),
	AZURE_AURA_MIX("Azure aura mix", ItemID.MM_POTION_AAM_UNFINISHED, ItemID.MM_POTION_AAM_FINISHED, AGA, AGA, MOX),
	AQUALUX_AMALGAM("Aqualux amalgam", ItemID.MM_POTION_AAL_UNFINISHED, ItemID.MM_POTION_AAL_FINISHED, AGA, LYE, AGA),
	LIPLACK_LIQUOR("Liplack liquor", ItemID.MM_POTION_LLL_UNFINISHED, ItemID.MM_POTION_LLL_FINISHED, LYE, LYE, LYE),
	MEGALITE_LIQUID("Megalite liquid", ItemID.MM_POTION_LLM_UNFINISHED, ItemID.MM_POTION_LLM_FINISHED, MOX, LYE, LYE),
	ANTI_LEECH_LOTION("Anti-leech lotion", ItemID.MM_POTION_LLA_UNFINISHED, ItemID.MM_POTION_LLA_FINISHED, AGA, LYE, LYE),
	MIXALOT("Mixalot", ItemID.MM_POTION_MAL_UNFINISHED, ItemID.MM_POTION_MAL_FINISHED, MOX, AGA, LYE);

	private static final Mix[] VALUES = values();

	private final String displayName;
	private final int unfinishedId;
	private final int finishedId;
	private final List<Paste> recipe;

	Mix(String displayName, int unfinishedId, int finishedId, Paste... recipe)
	{
		this.displayName = displayName;
		this.unfinishedId = unfinishedId;
		this.finishedId = finishedId;
		this.recipe = Collections.unmodifiableList(Arrays.asList(recipe));
	}

	public String displayName()
	{
		return displayName;
	}

	public int unfinishedId()
	{
		return unfinishedId;
	}

	public int finishedId()
	{
		return finishedId;
	}

	/** The three pastes, in lever order. */
	public List<Paste> recipe()
	{
		return recipe;
	}

	/** e.g. "ALA". */
	public String code()
	{
		StringBuilder sb = new StringBuilder(3);
		for (Paste p : recipe)
		{
			sb.append(p.letter());
		}
		return sb.toString();
	}

	/** An order type / station potion varbit value (1-10) to a mix; null for 0 or unknown values. */
	public static Mix fromVarbit(int value)
	{
		int i = value - 1;
		return i >= 0 && i < VALUES.length ? VALUES[i] : null;
	}

	public static Mix fromUnfinishedId(int itemId)
	{
		for (Mix m : VALUES)
		{
			if (m.unfinishedId == itemId)
			{
				return m;
			}
		}
		return null;
	}

	public static Mix fromFinishedId(int itemId)
	{
		for (Mix m : VALUES)
		{
			if (m.finishedId == itemId)
			{
				return m;
			}
		}
		return null;
	}
}
