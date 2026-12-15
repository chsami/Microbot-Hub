package net.runelite.client.plugins.microbot.herbsweep.data;

import net.runelite.api.gameval.ItemID;

/**
 * Every herb (and Sailing coral) that makes an unfinished potion with a vial of water.
 * Levels from the wiki Herblore page (cleaning / unfinished potion). Corals have no grimy form.
 */
public enum Herb
{
	GUAM("Guam leaf", ItemID.UNIDENTIFIED_GUAM, ItemID.GUAM_LEAF, ItemID.GUAMVIAL, 3, 3),
	MARRENTILL("Marrentill", ItemID.UNIDENTIFIED_MARENTILL, ItemID.MARENTILL, ItemID.MARRENTILLVIAL, 5, 5),
	TARROMIN("Tarromin", ItemID.UNIDENTIFIED_TARROMIN, ItemID.TARROMIN, ItemID.TARROMINVIAL, 11, 12),
	HARRALANDER("Harralander", ItemID.UNIDENTIFIED_HARRALANDER, ItemID.HARRALANDER, ItemID.HARRALANDERVIAL, 20, 22),
	RANARR("Ranarr weed", ItemID.UNIDENTIFIED_RANARR, ItemID.RANARR_WEED, ItemID.RANARRVIAL, 25, 30),
	TOADFLAX("Toadflax", ItemID.UNIDENTIFIED_TOADFLAX, ItemID.TOADFLAX, ItemID.TOADFLAXVIAL, 30, 34),
	IRIT("Irit leaf", ItemID.UNIDENTIFIED_IRIT, ItemID.IRIT_LEAF, ItemID.IRITVIAL, 40, 45),
	AVANTOE("Avantoe", ItemID.UNIDENTIFIED_AVANTOE, ItemID.AVANTOE, ItemID.AVANTOEVIAL, 48, 50),
	KWUARM("Kwuarm", ItemID.UNIDENTIFIED_KWUARM, ItemID.KWUARM, ItemID.KWUARMVIAL, 54, 55),
	ELKHORN("Elkhorn coral", -1, ItemID.CORAL_ELKHORN, ItemID.ELKHORNVIAL, 0, 56),
	HUASCA("Huasca", ItemID.UNIDENTIFIED_HUASCA, ItemID.HUASCA, ItemID.HUASCAVIAL, 58, 58),
	SNAPDRAGON("Snapdragon", ItemID.UNIDENTIFIED_SNAPDRAGON, ItemID.SNAPDRAGON, ItemID.SNAPDRAGONVIAL, 59, 63),
	PILLAR("Pillar coral", -1, ItemID.CORAL_PILLAR, ItemID.PILLARVIAL, 0, 62),
	CADANTINE("Cadantine", ItemID.UNIDENTIFIED_CADANTINE, ItemID.CADANTINE, ItemID.CADANTINEVIAL, 65, 66),
	LANTADYME("Lantadyme", ItemID.UNIDENTIFIED_LANTADYME, ItemID.LANTADYME, ItemID.LANTADYMEVIAL, 67, 69),
	DWARF_WEED("Dwarf weed", ItemID.UNIDENTIFIED_DWARF_WEED, ItemID.DWARF_WEED, ItemID.DWARFWEEDVIAL, 70, 72),
	TORSTOL("Torstol", ItemID.UNIDENTIFIED_TORSTOL, ItemID.TORSTOL, ItemID.TORSTOLVIAL, 75, 78),
	UMBRAL("Umbral coral", -1, ItemID.CORAL_UMBRAL, ItemID.UMBRALVIAL, 0, 89);

	public final String displayName;
	/** Grimy item id, or -1 for corals (nothing to clean). */
	public final int grimyId;
	public final int cleanId;
	/** Unfinished potion made with a vial of water. */
	public final int unfId;
	public final int cleanLevel;
	public final int unfLevel;

	Herb(String displayName, int grimyId, int cleanId, int unfId, int cleanLevel, int unfLevel)
	{
		this.displayName = displayName;
		this.grimyId = grimyId;
		this.cleanId = cleanId;
		this.unfId = unfId;
		this.cleanLevel = cleanLevel;
		this.unfLevel = unfLevel;
	}

	public boolean hasGrimy()
	{
		return grimyId > 0;
	}
}
