package net.runelite.client.plugins.microbot.graardor;

import java.util.ArrayList;
import java.util.List;

/**
 * What the boss loop needs before it starts, checked from one tick snapshot. Two lists: things it
 * can't run without (it won't start) and things it runs worse without (it starts and says so).
 * Pure: no clicks, no client calls; {@code hasBarrageRunes} is looked up by the caller.
 */
final class Preflight
{
	final List<String> crucial = new ArrayList<>();
	final List<String> optional = new ArrayList<>();
	/** What the bot will use (shown in the popup). */
	String using;

	static Preflight boss(Snap s, GraardorConfig config, Boolean hasBarrageRunes, Loadout loadout)
	{
		Preflight p = new Preflight();
		if (!s.weaponOk && !s.styleFixable)
		{
			p.crucial.add("A 4-tick ranged or magic weapon, worn, on the right style (Bow of Faerdhinen on Rapid). " + s.weaponNote);
		}
		if (s.brews == 0)
		{
			p.crucial.add("Saradomin brews: they're the only healing during the Graardor cycle.");
		}
		if (s.restores == 0)
		{
			p.crucial.add("Prayer restores: super restores, prayer potions, sanfew serums or moonlight moths.");
		}
		else if (s.superSlot < 0)
		{
			p.optional.add("Super restores (or sanfew serums): without them the brews drain your Ranged and Magic for the rest of the trip.");
		}
		if (s.maxPrayer > 0 && s.maxPrayer < 40)
		{
			p.crucial.add("40 Prayer for Protect from Missiles (you have " + s.maxPrayer + ").");
		}
		// what the loadout gives the minion phase (nothing here is required: the main weapon always works)
		if (loadout != null)
		{
			p.using = loadout.describe();
			if (loadout.bloodSpell != null)
			{
				if (s.spellbook >= 0 && s.spellbook != Loadout.SPELLBOOK_ANCIENT)
				{
					p.optional.add("The Ancient spellbook for " + loadout.bloodSpell + " (your setup has a magic weapon): until then the minions get the main weapon.");
				}
				if (Boolean.FALSE.equals(hasBarrageRunes))
				{
					p.optional.add("Runes for " + loadout.bloodSpell + " (a rune pouch counts): until then the minions get the main weapon.");
				}
				if (!has(s, loadout.magicWeapon) && !s.worn.contains(loadout.magicWeapon))
				{
					p.optional.add(loadout.magicWeapon + " (from your setup) isn't in the bag.");
				}
			}
			else if (s.spellbook == Loadout.SPELLBOOK_ANCIENT && loadout.magicWeapon == null)
			{
				p.optional.add("A magic weapon (staff / wand / spear) for blood spells on the minions: you're on Ancients but have none.");
			}
		}
		String tele = config.panicTeleport().trim();
		if (true && config.inventorySetup() != null && tele.toLowerCase().contains("house"))
		{
			p.optional.add("Bank and repeat with a house teleport: the webwalker can't always walk out of a house to a bank. A teleport that lands near a bank (Varrock / Camelot / dueling ring / royal seed pod) is safer.");
		}
		if (true && config.inventorySetup() == null)
		{
			p.optional.add("An Inventory setup (General): without one it can't restock, so it stops when supplies run out.");
		}
		if (!tele.isEmpty() && !hasPrefix(s, tele))
		{
			p.optional.add("Your panic teleport (" + tele + "): without it, when the bot has to stop in the room you get out yourself.");
		}
		if (s.staminaSlot < 0)
		{
			p.optional.add("A stamina potion (or any energy potion): every leg is a run, and running out mid-kill gets you hit.");
		}
		if (s.rangePotSlot < 0)
		{
			p.optional.add("A ranging potion: faster kills.");
		}
		if (!s.quickSet)
		{
			p.optional.add("Quick prayers set to Protect from Missiles + your best ranged prayer (one click instead of two).");
		}
		return p;
	}

	boolean ok()
	{
		return crucial.isEmpty();
	}

	String message()
	{
		StringBuilder b = new StringBuilder();
		if (using != null)
		{
			b.append("Using: ").append(using).append("\n\n");
		}
		if (!crucial.isEmpty())
		{
			b.append("GraarDoor-Altar won't start. Missing:\n");
			for (String c : crucial)
			{
				b.append("\n  • ").append(c);
			}
		}
		if (!optional.isEmpty())
		{
			b.append(crucial.isEmpty() ? "GraarDoor-Altar is starting, but you're missing:\n" : "\n\nAlso recommended:\n");
			for (String o : optional)
			{
				b.append("\n  • ").append(o);
			}
		}
		return b.toString();
	}

	private static boolean has(Snap s, String name)
	{
		for (String n : s.invName)
		{
			if (n != null && n.equalsIgnoreCase(name))
			{
				return true;
			}
		}
		return false;
	}

	private static boolean hasPrefix(Snap s, String name)
	{
		for (String n : s.invName)
		{
			if (n != null && n.toLowerCase().startsWith(name.toLowerCase()))
			{
				return true;
			}
		}
		return false;
	}

	private static List<String> names(String csv)
	{
		List<String> out = new ArrayList<>();
		for (String x : csv.split(","))
		{
			if (!x.trim().isEmpty())
			{
				out.add(x.trim());
			}
		}
		return out;
	}
}
