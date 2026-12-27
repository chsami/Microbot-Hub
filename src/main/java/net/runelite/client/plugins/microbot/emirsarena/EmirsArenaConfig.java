package net.runelite.client.plugins.microbot.emirsarena;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

@ConfigGroup("emirsarena")
public interface EmirsArenaConfig extends Config
{
	/** The game's "Preferred fight location" (PvP Arena -> Options). child = the Select button on interface 759. */
	enum WorldRegion
	{
		USA("USA", 6),
		UK("UK", 7),
		AUSTRALIA("Australia", 8),
		LEAVE_AS_IS("Leave as is", -1);

		final String label;
		final int child;

		WorldRegion(String label, int child)
		{
			this.label = label;
			this.child = child;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	@ConfigItem(
		keyName = "pointsGoal",
		name = "Points goal",
		description = "Stop after gaining this many Arena Reward Points this session. 0 = no goal.",
		position = 0
	)
	@Range(min = 0, max = 15000)
	default int pointsGoal()
	{
		return 200;
	}

	@ConfigItem(
		keyName = "worldRegion",
		name = "Fight region",
		description = "The game's preferred fight location. Checked once per session before the first Find; far regions mean more lag and fewer offers.",
		position = 1
	)
	default WorldRegion worldRegion()
	{
		return WorldRegion.USA;
	}

	@ConfigItem(
		keyName = "waitLimit",
		name = "Wait limit (sec)",
		description = "How long to wait in staging for an opponent before leaving by the steps and signing up again. Each wait varies naturally around this number.",
		position = 2
	)
	@Range(min = 30, max = 300)
	default int waitLimit()
	{
		return 70;
	}

	@ConfigItem(
		keyName = "showOverlay",
		name = "Points overlay",
		description = "Show points gained this session.",
		position = 3
	)
	default boolean showOverlay()
	{
		return true;
	}

	@ConfigItem(
		keyName = "campStrolls",
		name = "Camp strolls",
		description = "While waiting for an offer, every 20-50 seconds take a few steps inside a small area of the camp. Stops while an offer is being handled.",
		position = 4
	)
	default boolean campStrolls()
	{
		return true;
	}

	@ConfigItem(
		keyName = "ringTopUp",
		name = "Rings to keep in bank",
		description = "At the Grand Exchange start, buy rings of dueling and rings of wealth until the bank holds this many of each. Live price plus a small margin, under a hard cap; stops with a reason if coins are short. 0 = never buy.",
		position = 5
	)
	@Range(min = 0, max = 50)
	default int ringTopUp()
	{
		return 10;
	}

	@ConfigItem(
		keyName = "idleFidgets",
		name = "Idle fidgets",
		description = "While waiting for a match, now and then drift the mouse or glance at another tab. Longer waits make it more likely.",
		position = 5
	)
	default boolean idleFidgets()
	{
		return true;
	}

	@ConfigItem(
		keyName = "runLog",
		name = "Run log",
		description = "Write a plain text diary of each session (what the bot expected vs what the game did) to .runelite/emirs-logs. No account or player names.",
		position = 6
	)
	default boolean runLog()
	{
		return true;
	}

	@ConfigItem(
		keyName = "logoutAtGoal",
		name = "Log out at goal",
		description = "When the points goal is reached: leave the groups, ring of wealth to the GE if you started there, then log out.",
		position = 7
	)
	default boolean logoutAtGoal()
	{
		return true;
	}
}
