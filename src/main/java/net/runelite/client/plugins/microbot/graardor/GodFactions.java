package net.runelite.client.plugins.microbot.graardor;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * God Wars Dungeon aggression: a follower of a god leaves you alone while you wear an item of that
 * god. Names here are the stronghold-area monsters; anything not listed counts as unaligned
 * (treated as a threat only once it actually attacks us).
 */
final class GodFactions
{
	enum God
	{
		ARMADYL, BANDOS, SARADOMIN, ZAMORAK
	}

	private GodFactions()
	{
	}

	/** The god an NPC follows, or null if unknown. */
	static God of(String npcName)
	{
		String n = npcName == null ? "" : npcName.toLowerCase(Locale.ROOT);
		if (n.contains("aviansie") || n.contains("kree'arra") || n.contains("wingman") || n.contains("flockleader") || n.contains("flight kilisa"))
		{
			return God.ARMADYL;
		}
		if (n.contains("knight of saradomin") || n.contains("saradomin priest") || n.contains("starlight") || n.contains("growler") || n.contains("bree"))
		{
			return God.SARADOMIN;
		}
		if (n.equals("imp") || n.contains("werewolf") || n.contains("gorak") || n.contains("bloodveld") || n.contains("hellhound")
			|| n.contains("icefiend") || n.contains("pyrefiend") || n.contains("vampire") || n.contains("vampyre"))
		{
			return God.ZAMORAK;
		}
		if (n.contains("goblin") || n.contains("ork") || n.contains("ogre") || n.contains("cyclops") || n.contains("jogre"))
		{
			return God.BANDOS;
		}
		return null;
	}

	/** Gods whose followers leave us alone, from the worn item names. */
	static Set<God> protectedFrom(Collection<String> worn)
	{
		Set<God> out = EnumSet.noneOf(God.class);
		for (String w : worn)
		{
			String n = w == null ? "" : w.toLowerCase(Locale.ROOT);
			if (n.contains("armadyl") || n.contains("honourable blessing") || n.contains("book of law"))
			{
				out.add(God.ARMADYL);
			}
			if (n.contains("bandos") || n.contains("war blessing") || n.contains("book of war"))
			{
				out.add(God.BANDOS);
			}
			if (n.contains("saradomin") || n.contains("holy blessing") || n.contains("holy book") || n.contains("monk's robe")
				|| n.contains("initiate") || n.contains("proselyte") || n.contains("citharede"))
			{
				out.add(God.SARADOMIN);
			}
			if (n.contains("zamorak") || n.contains("unholy") || n.contains("staff of the dead"))
			{
				out.add(God.ZAMORAK);
			}
		}
		return out;
	}
}
