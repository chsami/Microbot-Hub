package net.runelite.client.plugins.microbot.automixology.data;

import net.runelite.api.gameval.ItemID;

/**
 * Herbs the refiner takes, with the paste each makes. The refiner accepts the clean herb or its
 * unfinished potion; grimy herbs are refused, so they are never listed here.
 */
public enum Herb
{
	GUAM("Guam leaf", "Guam potion (unf)", Paste.MOX, ItemID.GUAM_LEAF, ItemID.GUAMVIAL),
	MARRENTILL("Marrentill", "Marrentill potion (unf)", Paste.MOX, ItemID.MARENTILL, ItemID.MARRENTILLVIAL),
	TARROMIN("Tarromin", "Tarromin potion (unf)", Paste.MOX, ItemID.TARROMIN, ItemID.TARROMINVIAL),
	HARRALANDER("Harralander", "Harralander potion (unf)", Paste.MOX, ItemID.HARRALANDER, ItemID.HARRALANDERVIAL),

	RANARR("Ranarr weed", "Ranarr potion (unf)", Paste.LYE, ItemID.RANARR_WEED, ItemID.RANARRVIAL),
	TOADFLAX("Toadflax", "Toadflax potion (unf)", Paste.LYE, ItemID.TOADFLAX, ItemID.TOADFLAXVIAL),
	AVANTOE("Avantoe", "Avantoe potion (unf)", Paste.LYE, ItemID.AVANTOE, ItemID.AVANTOEVIAL),
	KWUARM("Kwuarm", "Kwuarm potion (unf)", Paste.LYE, ItemID.KWUARM, ItemID.KWUARMVIAL),
	SNAPDRAGON("Snapdragon", "Snapdragon potion (unf)", Paste.LYE, ItemID.SNAPDRAGON, ItemID.SNAPDRAGONVIAL),

	IRIT("Irit leaf", "Irit potion (unf)", Paste.AGA, ItemID.IRIT_LEAF, ItemID.IRITVIAL),
	HUASCA("Huasca", "Huasca potion (unf)", Paste.AGA, ItemID.HUASCA, ItemID.HUASCAVIAL),
	CADANTINE("Cadantine", "Cadantine potion (unf)", Paste.AGA, ItemID.CADANTINE, ItemID.CADANTINEVIAL),
	LANTADYME("Lantadyme", "Lantadyme potion (unf)", Paste.AGA, ItemID.LANTADYME, ItemID.LANTADYMEVIAL),
	DWARF_WEED("Dwarf weed", "Dwarf weed potion (unf)", Paste.AGA, ItemID.DWARF_WEED, ItemID.DWARFWEEDVIAL),
	TORSTOL("Torstol", "Torstol potion (unf)", Paste.AGA, ItemID.TORSTOL, ItemID.TORSTOLVIAL);

	private final String cleanName;
	private final String unfName;
	private final Paste paste;
	private final int cleanId;
	private final int unfId;

	Herb(String cleanName, String unfName, Paste paste, int cleanId, int unfId)
	{
		this.cleanName = cleanName;
		this.unfName = unfName;
		this.paste = paste;
		this.cleanId = cleanId;
		this.unfId = unfId;
	}

	public String cleanName()
	{
		return cleanName;
	}

	public String unfName()
	{
		return unfName;
	}

	public Paste paste()
	{
		return paste;
	}

	public int cleanId()
	{
		return cleanId;
	}

	public int unfId()
	{
		return unfId;
	}

	/** True for any clean herb or unfinished potion the refiner takes. */
	public static boolean isRefinable(int itemId)
	{
		for (Herb h : values())
		{
			if (h.cleanId == itemId || h.unfId == itemId)
			{
				return true;
			}
		}
		return false;
	}

	@Override
	public String toString()
	{
		return cleanName;
	}
}
