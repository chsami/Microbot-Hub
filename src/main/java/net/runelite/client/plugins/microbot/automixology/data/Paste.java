package net.runelite.client.plugins.microbot.automixology.data;

import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;

/**
 * The three pastes. Each has a lever that adds it to the mixing vessel, a hopper amount (varbit)
 * and a resin points counter (varp).
 */
public enum Paste
{
	MOX('M', "Mox", ItemID.MM_MOX_PASTE, ObjectID.MM_LAB_SWITCH_MOX, VarbitID.MM_AVAILABLE_MOX, VarPlayerID.MIXOLOGY_MOX_POINTS),
	AGA('A', "Aga", ItemID.MM_AGA_PASTE, ObjectID.MM_LAB_SWITCH_AGA, VarbitID.MM_AVAILABLE_AGA, VarPlayerID.MIXOLOGY_AGA_POINTS),
	LYE('L', "Lye", ItemID.MM_LYE_PASTE, ObjectID.MM_LAB_SWITCH_LYE, VarbitID.MM_AVAILABLE_LYE, VarPlayerID.MIXOLOGY_LYE_POINTS);

	private final char letter;
	private final String displayName;
	private final int itemId;
	private final int leverObjectId;
	private final int hopperVarbit;
	private final int pointsVarp;

	Paste(char letter, String displayName, int itemId, int leverObjectId, int hopperVarbit, int pointsVarp)
	{
		this.letter = letter;
		this.displayName = displayName;
		this.itemId = itemId;
		this.leverObjectId = leverObjectId;
		this.hopperVarbit = hopperVarbit;
		this.pointsVarp = pointsVarp;
	}

	public char letter()
	{
		return letter;
	}

	public String displayName()
	{
		return displayName;
	}

	public int itemId()
	{
		return itemId;
	}

	public int leverObjectId()
	{
		return leverObjectId;
	}

	public int hopperVarbit()
	{
		return hopperVarbit;
	}

	public int pointsVarp()
	{
		return pointsVarp;
	}

	public static Paste fromItemId(int itemId)
	{
		for (Paste p : values())
		{
			if (p.itemId == itemId)
			{
				return p;
			}
		}
		return null;
	}
}
