package net.runelite.client.plugins.microbot.graardor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;

/**
 * What the player brought, and so what the bot can do with it: which gear it swaps to for the
 * minions, which specials and spells heal, what makes food. Built from the chosen Inventory Setup
 * (or, without one, from what's worn and carried at start) plus the spellbook and Magic level;
 * runes are checked live when a spell is about to be cast.
 */
final class Loadout
{
	/** One item as the setup / bag / worn slot has it. */
	static final class Item
	{
		final String name;
		final boolean weapon;
		final boolean equipable;
		final int magicAtk;
		final int rangedAtk;

		Item(String name, boolean weapon, boolean equipable, int magicAtk, int rangedAtk)
		{
			this.name = name;
			this.weapon = weapon;
			this.equipable = equipable;
			this.magicAtk = magicAtk;
			this.rangedAtk = rangedAtk;
		}
	}

	/** Gear worn for the Graardor cycle (the setup's equipment, or what's worn at start). */
	final Set<String> rangeGear = new LinkedHashSet<>();
	/** Magic weapon + magic-bonus pieces from the bag, swapped on for blood spells on the minions. */
	final List<String> mageSwap = new ArrayList<>();
	String magicWeapon;
	/** Best blood spell for the book and level (null = none); AoE = burst / barrage (worth clumping). */
	Rs2CombatSpells bloodSpell;
	boolean bloodAoe;
	/** Special attacks that heal. */
	String healSpecWeapon;
	boolean blowpipe;
	/** Food makers / slot savers / extra damage. */
	boolean b2pTab, b2pSpell, alchSpell;
	MagicAction thrall;
	boolean bloodFury;
	String source = "";

	static final int SPELLBOOK_STANDARD = 0, SPELLBOOK_ANCIENT = 1, SPELLBOOK_LUNAR = 2, SPELLBOOK_ARCEUUS = 3;

	static Loadout build(List<Item> worn, List<Item> bag, int spellbook, int magicLevel, String source)
	{
		Loadout l = new Loadout();
		l.source = source;
		for (Item w : worn)
		{
			l.rangeGear.add(w.name);
			l.bloodFury |= lower(w.name).startsWith("amulet of blood fury");
		}
		Item magicWeapon = null;
		for (Item b : bag)
		{
			String n = lower(b.name);
			if (n.contains("blowpipe"))
			{
				l.blowpipe = true;
				l.healSpecWeapon = b.name;
			}
			else if (n.startsWith("saradomin godsword") && l.healSpecWeapon == null)
			{
				l.healSpecWeapon = b.name;
			}
			if (n.startsWith("bones to peaches"))
			{
				l.b2pTab = true;
			}
			if (b.weapon && b.magicAtk > 0 && b.rangedAtk <= 0 && !n.contains("blowpipe") && (magicWeapon == null || b.magicAtk > magicWeapon.magicAtk))
			{
				magicWeapon = b;
			}
		}
		if (magicWeapon != null)
		{
			l.magicWeapon = magicWeapon.name;
			l.mageSwap.add(magicWeapon.name);
			for (Item b : bag)
			{
				String n = lower(b.name);
				if (b.equipable && !b.weapon && b.magicAtk > Math.max(0, b.rangedAtk) && !n.contains("book") && !n.contains("tome"))
				{
					l.mageSwap.add(b.name); // e.g. Imbued Saradomin cape
				}
			}
		}
		boolean bookOfDead = false;
		for (Item i : worn)
		{
			bookOfDead |= lower(i.name).startsWith("book of the dead");
		}
		for (Item i : bag)
		{
			bookOfDead |= lower(i.name).startsWith("book of the dead");
		}
		switch (spellbook)
		{
			case SPELLBOOK_ANCIENT:
				if (magicWeapon != null)
				{
					if (magicLevel >= 92)
					{
						l.bloodSpell = Rs2CombatSpells.BLOOD_BARRAGE;
						l.bloodAoe = true;
					}
					else if (magicLevel >= 80)
					{
						l.bloodSpell = Rs2CombatSpells.BLOOD_BLITZ;
					}
					else if (magicLevel >= 68)
					{
						l.bloodSpell = Rs2CombatSpells.BLOOD_BURST;
						l.bloodAoe = true;
					}
					else if (magicLevel >= 56)
					{
						l.bloodSpell = Rs2CombatSpells.BLOOD_RUSH;
					}
				}
				break;
			case SPELLBOOK_STANDARD:
				l.b2pSpell = magicLevel >= 60;
				l.alchSpell = magicLevel >= 55;
				break;
			case SPELLBOOK_ARCEUUS:
				if (bookOfDead)
				{
					l.thrall = magicLevel >= 76 ? MagicAction.RESURRECT_GREATER_GHOST
						: magicLevel >= 57 ? MagicAction.RESURRECT_SUPERIOR_GHOST
						: magicLevel >= 38 ? MagicAction.RESURRECT_LESSER_GHOST : null;
				}
				break;
			default:
		}
		return l;
	}

	boolean b2p()
	{
		return b2pTab || b2pSpell;
	}

	/** Required level of the blood spell. */
	int bloodLevel()
	{
		if (bloodSpell == null)
		{
			return 999;
		}
		switch (bloodSpell)
		{
			case BLOOD_BARRAGE:
				return 92;
			case BLOOD_BLITZ:
				return 80;
			case BLOOD_BURST:
				return 68;
			default:
				return 56;
		}
	}

	/** One line for the log / popup. */
	String describe()
	{
		List<String> minions = new ArrayList<>();
		if (bloodSpell != null)
		{
			minions.add(pretty(bloodSpell.name()) + " with " + magicWeapon + (bloodAoe ? " (clumped)" : ""));
		}
		if (healSpecWeapon != null)
		{
			minions.add(healSpecWeapon + " special to heal");
		}
		minions.add("the main weapon");
		List<String> extra = new ArrayList<>();
		if (b2p())
		{
			extra.add("Bones to Peaches (" + (b2pTab ? "tabs" : "spell") + ") when out of food");
		}
		if (alchSpell)
		{
			extra.add("High Alchemy on loot when the bag fills");
		}
		if (thrall != null)
		{
			extra.add(pretty(thrall.name()) + " during kills");
		}
		if (bloodFury)
		{
			extra.add("blood fury (passive)");
		}
		return "minions: " + String.join(" / ", minions) + (extra.isEmpty() ? "" : "; also " + String.join(", ", extra)) + " [" + source + "]";
	}

	private static String pretty(String enumName)
	{
		String s = enumName.toLowerCase(Locale.ROOT).replace('_', ' ');
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private static String lower(String s)
	{
		return s == null ? "" : s.toLowerCase(Locale.ROOT);
	}
}
