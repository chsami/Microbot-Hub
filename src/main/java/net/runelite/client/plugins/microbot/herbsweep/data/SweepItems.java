package net.runelite.client.plugins.microbot.herbsweep.data;

import java.util.Set;
import net.runelite.api.gameval.ItemID;

/** Tools and gear the sweep handles. */
public final class SweepItems
{
	private SweepItems()
	{
	}

	public static final int REAGENT_POUCH = ItemID.MM_SECONDARY_POUCH;
	public static final int REAGENT_POUCH_OPEN = ItemID.MM_SECONDARY_POUCH_OPEN;
	public static final int[] REAGENT_POUCHES = {REAGENT_POUCH_OPEN, REAGENT_POUCH};

	/** Prescription goggles: both variants (the second is the Mixology "focused" look). */
	public static final int[] GOGGLES = {ItemID.MM_ALCHEMIST_HAT, ItemID.MM_ALCHEMIST_HAT_ALT};

	/**
	 * Charged alchemist's amulet: 15% chance of an extra dose (chemistry: 5%), also on upgrades
	 * such as stamina and anti-venom; up to 5,000 charges. At 0 charges it turns into the
	 * uncharged form, which does nothing until recharged with amulets of chemistry.
	 */
	public static final int ALCHEMISTS_AMULET = ItemID.AMULET_OF_CHEMISTRY_IMBUED_CHARGED;
	public static final int ALCHEMISTS_AMULET_UNCHARGED = ItemID.AMULET_OF_CHEMISTRY_IMBUED_UNCHARGED;
	public static final int CHEMISTRY_AMULET = ItemID.AMULET_OF_CHEMISTRY;

	public static final int PESTLE_AND_MORTAR = ItemID.PESTLE_AND_MORTAR;
	public static final int NATURE_RUNE = ItemID.NATURERUNE;
	public static final int EARTH_RUNE = ItemID.EARTHRUNE;
	public static final int[] RUNE_POUCHES = {ItemID.BH_RUNE_POUCH, ItemID.DIVINE_RUNE_POUCH};

	/**
	 * Secondaries the wiki says the reagent pouch refuses: herbs used as secondaries.
	 * Others are tried and learned at runtime (stackables never use the pouch).
	 */
	public static final Set<Integer> POUCH_REFUSES = Set.of(ItemID.TORSTOL, ItemID.TORSTOLVIAL);

	/** Stackability fallback when an item isn't in the bank to ask. */
	public static final Set<Integer> KNOWN_STACKABLE = Set.of(
		ItemID.AMYLASE, ItemID.LAVA_SHARD, ItemID.PRIF_CRYSTAL_SHARD_CRUSHED, ItemID.SNAKEBOSS_SCALE,
		ItemID.NIHIL_DUST, ItemID.FOSSIL_VOLCANIC_ASH, ItemID.MARLIN_SCALES, NATURE_RUNE, EARTH_RUNE);
}
