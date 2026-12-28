package net.runelite.client.plugins.microbot.automixology.data;

import java.util.Locale;
import net.runelite.api.gameval.ItemID;

/** Herbs used to make each paste. Grimy herbs must be cleaned before refining. */
public enum Herb
{
	GUAM("Guam leaf", "Guam potion (unf)", Paste.MOX, ItemID.GUAM_LEAF, ItemID.UNIDENTIFIED_GUAM, ItemID.GUAMVIAL, 3),
	MARRENTILL("Marrentill", "Marrentill potion (unf)", Paste.MOX, ItemID.MARENTILL, ItemID.UNIDENTIFIED_MARENTILL, ItemID.MARRENTILLVIAL, 5),
	TARROMIN("Tarromin", "Tarromin potion (unf)", Paste.MOX, ItemID.TARROMIN, ItemID.UNIDENTIFIED_TARROMIN, ItemID.TARROMINVIAL, 11),
	HARRALANDER("Harralander", "Harralander potion (unf)", Paste.MOX, ItemID.HARRALANDER, ItemID.UNIDENTIFIED_HARRALANDER, ItemID.HARRALANDERVIAL, 20),

	RANARR("Ranarr weed", "Ranarr potion (unf)", Paste.LYE, ItemID.RANARR_WEED, ItemID.UNIDENTIFIED_RANARR, ItemID.RANARRVIAL, 25),
	TOADFLAX("Toadflax", "Toadflax potion (unf)", Paste.LYE, ItemID.TOADFLAX, ItemID.UNIDENTIFIED_TOADFLAX, ItemID.TOADFLAXVIAL, 30),
	AVANTOE("Avantoe", "Avantoe potion (unf)", Paste.LYE, ItemID.AVANTOE, ItemID.UNIDENTIFIED_AVANTOE, ItemID.AVANTOEVIAL, 48),
	KWUARM("Kwuarm", "Kwuarm potion (unf)", Paste.LYE, ItemID.KWUARM, ItemID.UNIDENTIFIED_KWUARM, ItemID.KWUARMVIAL, 54),
	SNAPDRAGON("Snapdragon", "Snapdragon potion (unf)", Paste.LYE, ItemID.SNAPDRAGON, ItemID.UNIDENTIFIED_SNAPDRAGON, ItemID.SNAPDRAGONVIAL, 59),

	IRIT("Irit leaf", "Irit potion (unf)", Paste.AGA, ItemID.IRIT_LEAF, ItemID.UNIDENTIFIED_IRIT, ItemID.IRITVIAL, 40),
	HUASCA("Huasca", "Huasca potion (unf)", Paste.AGA, ItemID.HUASCA, ItemID.UNIDENTIFIED_HUASCA, ItemID.HUASCAVIAL, 58),
	CADANTINE("Cadantine", "Cadantine potion (unf)", Paste.AGA, ItemID.CADANTINE, ItemID.UNIDENTIFIED_CADANTINE, ItemID.CADANTINEVIAL, 65),
	LANTADYME("Lantadyme", "Lantadyme potion (unf)", Paste.AGA, ItemID.LANTADYME, ItemID.UNIDENTIFIED_LANTADYME, ItemID.LANTADYMEVIAL, 67),
	DWARF_WEED("Dwarf weed", "Dwarf weed potion (unf)", Paste.AGA, ItemID.DWARF_WEED, ItemID.UNIDENTIFIED_DWARF_WEED, ItemID.DWARFWEEDVIAL, 70),
	TORSTOL("Torstol", "Torstol potion (unf)", Paste.AGA, ItemID.TORSTOL, ItemID.UNIDENTIFIED_TORSTOL, ItemID.TORSTOLVIAL, 75);

	private final String cleanName;
	private final String unfName;
	private final Paste paste;
	private final int cleanId;
	private final int grimyId;
	private final int unfId;
	private final int cleanLevel;

	Herb(String cleanName, String unfName, Paste paste, int cleanId, int grimyId, int unfId, int cleanLevel)
	{
		this.cleanName = cleanName;
		this.unfName = unfName;
		this.paste = paste;
		this.cleanId = cleanId;
		this.grimyId = grimyId;
		this.unfId = unfId;
		this.cleanLevel = cleanLevel;
	}

	public String cleanName()
	{
		return cleanName;
	}

	public String grimyName()
	{
		return "grimy " + cleanName.toLowerCase(Locale.ROOT);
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

	public int grimyId()
	{
		return grimyId;
	}

	public int cleanLevel()
	{
		return cleanLevel;
	}

	/** Display name for one of this herb's bank items. */
	public String itemName(int id)
	{
		if (id == grimyId)
		{
			return grimyName();
		}
		return id == unfId ? unfName : cleanName;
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
