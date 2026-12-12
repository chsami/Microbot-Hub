package net.runelite.client.plugins.microbot.herbsweep.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.api.gameval.ItemID;

/**
 * Potions brewed from a herb's unfinished potion plus one secondary (wiki Herblore table).
 * Most use the herb's vial-of-water unf; antidote+/++ use coconut milk and bastion/battlemage
 * use a vial of blood, so those carry their own vessel and unf.
 */
public enum Potion
{
	ATTACK(Herb.GUAM, "Attack potion", 3, ItemID.EYE_OF_NEWT),
	ANTIPOISON(Herb.MARRENTILL, "Antipoison", 5, ItemID.UNICORN_HORN_DUST),
	STRENGTH(Herb.TARROMIN, "Strength potion", 12, ItemID.LIMPWURT_ROOT),
	RESTORE(Herb.HARRALANDER, "Restore potion", 22, ItemID.RED_SPIDERS_EGGS),
	COMPOST(Herb.HARRALANDER, "Compost potion", 22, ItemID.FOSSIL_VOLCANIC_ASH),
	ENERGY(Herb.HARRALANDER, "Energy potion", 26, ItemID.CHOCOLATE_DUST),
	COMBAT(Herb.HARRALANDER, "Combat potion", 36, ItemID.GROUND_DESERT_GOAT_HORN),
	GOADING(Herb.HARRALANDER, "Goading potion", 54, ItemID.ALDARIUM),
	DEFENCE(Herb.RANARR, "Defence potion", 30, ItemID.WHITE_BERRIES),
	PRAYER(Herb.RANARR, "Prayer potion", 38, ItemID.SNAPE_GRASS),
	AGILITY(Herb.TOADFLAX, "Agility potion", 34, ItemID.TOADS_LEGS),
	ANTIDOTE_PLUS(Herb.TOADFLAX, "Antidote+", 68, ItemID.VIAL_COCONUT_MILK, ItemID.UNFINISHED_ANTIDOTE_, ItemID.YEW_ROOTS),
	SARADOMIN_BREW(Herb.TOADFLAX, "Saradomin brew", 81, ItemID.CRUSHED_BIRD_NEST),
	SUPER_ATTACK(Herb.IRIT, "Super attack", 45, ItemID.EYE_OF_NEWT),
	SUPERANTIPOISON(Herb.IRIT, "Superantipoison", 48, ItemID.UNICORN_HORN_DUST),
	ANTIDOTE_PLUS_PLUS(Herb.IRIT, "Antidote++", 79, ItemID.VIAL_COCONUT_MILK, ItemID.UNFINISHED_ANTIDOTE__, ItemID.MAGIC_ROOTS),
	FISHING(Herb.AVANTOE, "Fishing potion", 50, ItemID.SNAPE_GRASS),
	SUPER_ENERGY(Herb.AVANTOE, "Super energy", 52, ItemID.MORTMYREMUSHROOM),
	HUNTER(Herb.AVANTOE, "Hunter potion", 53, ItemID.HUNTINGBEAST_SABRETEETH_DUST),
	SUPER_STRENGTH(Herb.KWUARM, "Super strength", 55, ItemID.LIMPWURT_ROOT),
	WEAPON_POISON(Herb.KWUARM, "Weapon poison", 60, ItemID.DRAGON_SCALE_DUST),
	HAEMOSTATIC_POULTICE(Herb.ELKHORN, "Haemostatic poultice", 56, ItemID.SQUID_PASTE),
	PRAYER_REGENERATION(Herb.HUASCA, "Prayer regeneration", 58, ItemID.ALDARIUM),
	SUPER_RESTORE(Herb.SNAPDRAGON, "Super restore", 63, ItemID.RED_SPIDERS_EGGS),
	SUPER_FISHING(Herb.PILLAR, "Super fishing potion", 62, ItemID.HADDOCK_EYE),
	SUPER_HUNTER(Herb.PILLAR, "Super hunter potion", 67, ItemID.CRAB_PASTE),
	SUPER_DEFENCE(Herb.CADANTINE, "Super defence", 66, ItemID.WHITE_BERRIES),
	BASTION(Herb.CADANTINE, "Bastion potion", 80, ItemID.VIAL_BLOOD, ItemID.CADANTINE_BLOODVIAL, ItemID.WINE_OF_ZAMORAK),
	BATTLEMAGE(Herb.CADANTINE, "Battlemage potion", 80, ItemID.VIAL_BLOOD, ItemID.CADANTINE_BLOODVIAL, ItemID.CACTUS_POTATO),
	ANTIFIRE(Herb.LANTADYME, "Antifire potion", 69, ItemID.DRAGON_SCALE_DUST),
	MAGIC(Herb.LANTADYME, "Magic potion", 76, ItemID.CACTUS_POTATO),
	RANGING(Herb.DWARF_WEED, "Ranging potion", 72, ItemID.WINE_OF_ZAMORAK),
	ANCIENT_BREW(Herb.DWARF_WEED, "Ancient brew", 85, ItemID.NIHIL_DUST),
	MENAPHITE_REMEDY(Herb.DWARF_WEED, "Menaphite remedy", 88, ItemID.LILY_OF_THE_SANDS),
	ZAMORAK_BREW(Herb.TORSTOL, "Zamorak brew", 78, ItemID.JANGERBERRIES),
	SURGE(Herb.TORSTOL, "Surge potion", 81, ItemID.DEMONIC_TALLOW),
	ARMADYL_BREW(Herb.UMBRAL, "Armadyl brew", 89, ItemID.RAINBOW_CRAB_PASTE);

	public final Herb herb;
	public final String displayName;
	public final int level;
	/** What the clean herb is mixed into: a vial of water unless the recipe says otherwise. */
	public final int vesselId;
	public final int unfId;
	/** Level to make this potion's unf: the herb's for vial-of-water unfs, the potion's otherwise. */
	public final int unfLevel;
	public final int secondaryId;

	Potion(Herb herb, String displayName, int level, int secondaryId)
	{
		this(herb, displayName, level, ItemID.VIAL_WATER, herb.unfId, secondaryId, herb.unfLevel);
	}

	Potion(Herb herb, String displayName, int level, int vesselId, int unfId, int secondaryId)
	{
		this(herb, displayName, level, vesselId, unfId, secondaryId, level);
	}

	Potion(Herb herb, String displayName, int level, int vesselId, int unfId, int secondaryId, int unfLevel)
	{
		this.herb = herb;
		this.displayName = displayName;
		this.level = level;
		this.vesselId = vesselId;
		this.unfId = unfId;
		this.secondaryId = secondaryId;
		this.unfLevel = unfLevel;
	}

	public static List<Potion> forHerb(Herb herb)
	{
		List<Potion> out = new ArrayList<>();
		for (Potion p : values())
		{
			if (p.herb == herb)
			{
				out.add(p);
			}
		}
		out.sort((a, b) -> Integer.compare(a.level, b.level));
		return Collections.unmodifiableList(out);
	}
}
