package net.runelite.client.plugins.microbot.automixology;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigInformation;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.plugins.microbot.automixology.data.AgaHerb;
import net.runelite.client.plugins.microbot.automixology.data.LyeHerb;
import net.runelite.client.plugins.microbot.automixology.data.MoxHerb;
import net.runelite.client.plugins.microbot.automixology.data.PasteSource;

@ConfigGroup(AutoMixologyConfig.GROUP)
@ConfigInformation("<p>Start in the Mastering Mixology lab (Aldarin) with your herbs or unfinished potions in the bank.</p>"
	+ "<p>Needs 60 Herblore and Children of the Sun. More recipes unlock up to 81.</p>"
	+ "<p>Enable herb cleaning to use grimy herbs when the selected clean herb runs out.</p>")
public interface AutoMixologyConfig extends Config
{
	String GROUP = "automixology";

	@ConfigSection(name = "Paste", description = "What to refine into paste", position = 0)
	String pasteSection = "paste";

	@ConfigSection(name = "Restocking", description = "When to refill the hoppers", position = 1)
	String restockSection = "restock";

	@ConfigSection(name = "Brewing", description = "Stations and digweed", position = 2)
	String brewSection = "brew";

	@ConfigSection(name = "Pacing", description = "Switch between focused (tick-perfect) and relaxed play", position = 3)
	String pacingSection = "pacing";

	// ------------------------------------------------------------------ paste

	@ConfigItem(keyName = "pasteSource", name = "Refine from",
		description = "Herbs, unfinished potions, or either (the first one, then the other when the bank runs out)",
		position = 0, section = pasteSection)
	default PasteSource pasteSource()
	{
		return PasteSource.HERBS_THEN_UNF;
	}

	@ConfigItem(keyName = "cleanGrimyHerbs", name = "Clean the herbs if out of clean herbs",
		description = "When refining from herbs, withdraw and clean the selected grimy herb if its clean form is out of stock",
		position = 1, section = pasteSection)
	default boolean cleanGrimyHerbs()
	{
		return false;
	}

	@ConfigItem(keyName = "moxHerb", name = "Mox herb", description = "Herb (or its unf potion) for mox paste",
		position = 2, section = pasteSection)
	default MoxHerb moxHerb()
	{
		return MoxHerb.HARRALANDER;
	}

	@ConfigItem(keyName = "agaHerb", name = "Aga herb", description = "Herb (or its unf potion) for aga paste",
		position = 3, section = pasteSection)
	default AgaHerb agaHerb()
	{
		return AgaHerb.LANTADYME;
	}

	@ConfigItem(keyName = "lyeHerb", name = "Lye herb", description = "Herb (or its unf potion) for lye paste",
		position = 4, section = pasteSection)
	default LyeHerb lyeHerb()
	{
		return LyeHerb.AVANTOE;
	}

	@ConfigItem(keyName = "quickRefine", name = "Click the refiner every tick",
		description = "Spam-clicks the refiner at 285-310 clicks a minute, same spot, to refine twice as fast",
		position = 5, section = pasteSection)
	default boolean quickRefine()
	{
		return true;
	}

	// ------------------------------------------------------------------ restock

	@Range(min = 100, max = 2000)
	@ConfigItem(keyName = "restockBelow", name = "Restock below",
		description = "Go refining when any hopper paste drops below this",
		position = 0, section = restockSection)
	default int restockBelow()
	{
		return 150;
	}

	@Range(min = 300, max = 3000)
	@ConfigItem(keyName = "restockTo", name = "Restock to",
		description = "Refine each paste up to this (the hopper holds 3000)",
		position = 1, section = restockSection)
	default int restockTo()
	{
		return 2000;
	}

	// ------------------------------------------------------------------ brewing

	@ConfigItem(keyName = "quickAgitator", name = "Agitator bonus clicks",
		description = "Click the agitator on its bonus cue (up to 2 clicks)",
		position = 0, section = brewSection)
	default boolean quickAgitator()
	{
		return true;
	}

	@ConfigItem(keyName = "quickAlembic", name = "Alembic bonus click",
		description = "Click the alembic on its bonus cue",
		position = 1, section = brewSection)
	default boolean quickAlembic()
	{
		return true;
	}

	@ConfigItem(keyName = "quickRetort", name = "Click the retort every tick",
		description = "Spam-clicks the retort at 285-310 clicks a minute, same spot, until the potion is done (faster, bonus XP)",
		position = 2, section = brewSection)
	default boolean quickRetort()
	{
		return true;
	}

	@ConfigItem(keyName = "pickDigweed", name = "Pick digweed",
		description = "Pick digweed when it grows and add it to a potion (double XP and resin for that potion)",
		position = 3, section = brewSection)
	default boolean pickDigweed()
	{
		return true;
	}

	// ------------------------------------------------------------------ pacing

	@ConfigItem(keyName = "pacing", name = "Switch pace",
		description = "Play focused (tick-perfect levers, straight to the vessel, instant reactions) for a while, "
			+ "then relaxed (one lever at a time, short pauses, antiban pauses more often) for a bit, and back. "
			+ "Off: always focused.",
		position = 0, section = pacingSection)
	default boolean pacing()
	{
		return true;
	}

	@Range(min = 1, max = 120)
	@ConfigItem(keyName = "focusedMinMinutes", name = "Focused: min minutes",
		description = "Shortest focused stretch", position = 1, section = pacingSection)
	default int focusedMinMinutes()
	{
		return 8;
	}

	@Range(min = 1, max = 120)
	@ConfigItem(keyName = "focusedMaxMinutes", name = "Focused: max minutes",
		description = "Longest focused stretch", position = 2, section = pacingSection)
	default int focusedMaxMinutes()
	{
		return 25;
	}

	@Range(min = 1, max = 60)
	@ConfigItem(keyName = "relaxedMinMinutes", name = "Relaxed: min minutes",
		description = "Shortest relaxed stretch", position = 3, section = pacingSection)
	default int relaxedMinMinutes()
	{
		return 2;
	}

	@Range(min = 1, max = 60)
	@ConfigItem(keyName = "relaxedMaxMinutes", name = "Relaxed: max minutes",
		description = "Longest relaxed stretch", position = 4, section = pacingSection)
	default int relaxedMaxMinutes()
	{
		return 6;
	}
}
