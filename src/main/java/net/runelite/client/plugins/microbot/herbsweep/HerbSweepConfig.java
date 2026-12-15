package net.runelite.client.plugins.microbot.herbsweep;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

/**
 * Almost everything lives in the Herb Sweep side panel; this only holds the overlay switch and
 * the panel's saved setup (hidden, written as JSON by the panel).
 */
@ConfigGroup(HerbSweepConfig.GROUP)
public interface HerbSweepConfig extends Config
{
	String GROUP = "herbsweep";
	String PLAN_KEY = "plan";

	@ConfigItem(
		keyName = "showOverlay",
		name = "Show overlay",
		description = "Show the sweep's progress box in game. Set up the sweep itself in the Herb Sweep side panel (toolbar).",
		position = 0
	)
	default boolean showOverlay()
	{
		return true;
	}

	@ConfigItem(
		keyName = PLAN_KEY,
		name = "Saved setup",
		description = "Written by the Herb Sweep panel.",
		hidden = true
	)
	default String plan()
	{
		return "";
	}
}
