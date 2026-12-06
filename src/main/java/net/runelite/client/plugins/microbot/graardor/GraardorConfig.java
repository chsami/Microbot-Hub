package net.runelite.client.plugins.microbot.graardor;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigInformation;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Keybind;
import net.runelite.client.config.Range;

@ConfigGroup(GraardorConfig.GROUP)
@ConfigInformation("<html><b>GraarDoor-Altar</b>: General Graardor with the door-altar method (he never gets to attack), "
	+ "plus minions, loot, kill count and restocking.<br><br>"
	+ "<b>You need:</b> God Wars access, a 4-tick ranged or magic weapon worn (bowfa on Rapid etc.), "
	+ "Saradomin brews + prayer restores, F-keys for the Prayer and Inventory tabs.<br>"
	+ "<b>Recommended:</b> quick prayers = Protect from Missiles + your best ranged prayer, a stamina potion, "
	+ "a teleport (Panic teleport), and for the minions Blood Barrage (Ancients) or a blowpipe.<br><br>"
	+ "<b>Use:</b> make an Inventory Setup for the trip and pick it under General, choose a Mode "
	+ "(Killcount & Boss runs the whole loop: kill count, boss, bank, back), then turn the plugin on anywhere. "
	+ "It checks your setup first and tells you what's missing. Turn the plugin off to stop.</html>")
public interface GraardorConfig extends Config
{
	String GROUP = "graardordooraltar";

	/** What the user picks. */
	enum RunMode
	{
		KILLCOUNT("Killcount"),
		BOSS("Boss"),
		KILLCOUNT_AND_BOSS("Killcount & Boss");

		private final String label;

		RunMode(String label)
		{
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	/** Internal engine modes used by the Driver; not a config option. */
	enum Mode
	{
		RECORD, SHADOW, PRACTICE, LIVE, KILLCOUNT
	}

	enum LaneChoice
	{
		WEST, MIDDLE
	}

	enum MouseMode
	{
		NATURAL, INSTANT
	}

	@ConfigSection(name = "General", description = "What the plugin does", position = 0)
	String generalSection = "general";

	@ConfigSection(name = "Kill count", description = "Getting the kill count for the door", position = 1)
	String kcSection = "killcount";

	@ConfigSection(name = "Supplies", description = "Brews, restores, the altar", position = 2)
	String supplySection = "supplies";

	@ConfigSection(name = "Boss", description = "Minions and when to stop", position = 3)
	String bossSection = "boss";

	@ConfigSection(name = "Loot", description = "What to pick up", position = 4)
	String lootSection = "loot";


	@ConfigItem(keyName = "runMode", name = "Mode",
		description = "Killcount: kill the stronghold monsters up to the kill count. Boss: Graardor (start at the Big door or in the room). Killcount & Boss: the kill count, then walk to the Big door and do Graardor.",
		position = 0, section = generalSection)
	default RunMode runMode()
	{
		return RunMode.BOSS;
	}

	@ConfigItem(keyName = "inventorySetup", name = "Inventory setup",
		description = "Your gear + inventory for the trip (Microbot Inventory Setups plugin). The bot works out its weapons, specials and spells from it, and restocks to it at the bank. Empty = whatever you have on when you start.",
		position = 1, section = generalSection)
	default net.runelite.client.plugins.microbot.inventorysetups.InventorySetup inventorySetup()
	{
		return null;
	}

	@ConfigItem(keyName = "showOverlay", name = "Show overlay",
		description = "Show the info panel and the lane markers on screen.",
		position = 2, section = generalSection)
	default boolean showOverlay()
	{
		return true;
	}

	@ConfigItem(keyName = "pauseKey", name = "Pause / resume key",
		description = "Optional: pauses the bot so you can take over, press again to resume from wherever you are. Unset by default; turning the plugin off always stops it.",
		position = 4, section = generalSection)
	default Keybind pauseKey()
	{
		return Keybind.NOT_SET;
	}

	@Range(min = 1, max = 400)
	@ConfigItem(keyName = "kcTarget", name = "Stop at kill count",
		description = "Bandos kill count to get (40 opens the door). Killcount & Boss walks to the door once it's reached.",
		position = 0, section = kcSection)
	default int kcTarget()
	{
		return 40;
	}

	@ConfigItem(keyName = "kcNames", name = "Monsters",
		description = "Names to kill, comma separated.",
		position = 1, section = kcSection)
	default String kcNames()
	{
		return "Goblin";
	}

	@Range(min = 10, max = 95)
	@ConfigItem(keyName = "brewHp", name = "Heal below HP %",
		description = "Heal at or below this. While Graardor is alive: a Saradomin brew (on any tick but a red-X or shooting tick). Once he's dead: hard food from the bag, then off the floor (dropping things to make room, picked up again after), and a brew only when there's no food anywhere.",
		position = 0, section = supplySection)
	default int brewHp()
	{
		return 65;
	}

	@Range(min = 5, max = 90)
	@ConfigItem(keyName = "restorePrayer", name = "Restore below prayer %",
		description = "Sip a super restore / prayer potion in a safe window at or below this.",
		position = 1, section = supplySection)
	default int restorePrayer()
	{
		return 30;
	}

	@Range(min = 0, max = 100)
	@ConfigItem(keyName = "staminaAt", name = "Stamina at run %",
		description = "Between kills, drink a stamina potion (or any energy potion) at or below this run energy. Every leg is a run.",
		position = 3, section = supplySection)
	default int staminaAt()
	{
		return 60;
	}

	@ConfigItem(keyName = "privateInstance", name = "Private instance",
		description = "Enter with the Big door's private option (Hard Combat Achievements, 75-150k coins). Drops stay on the floor for 90 minutes there instead of ~3, so supplies that drop are left on the floor and picked up when you need them, and the valuables are swept up before leaving.",
		position = 0, section = bossSection)
	default boolean privateInstance()
	{
		return false;
	}

	@ConfigItem(keyName = "panicTeleport", name = "Panic teleport",
		description = "Item used to leave whenever the bot stops in the room on its own (out of supplies, low HP with no brews, too many desyncs, kill limit). Its first inventory option is used (Break, Commune, Empty...). Empty = never teleport.",
		position = 4, section = bossSection)
	default String panicTeleport()
	{
		return "Teleport to house";
	}

	@ConfigItem(keyName = "lootValue", name = "Loot worth at least (gp)",
		description = "Pick up stacks worth this much (GE price x quantity).",
		position = 0, section = lootSection)
	default int lootValue()
	{
		return 3000;
	}

	@ConfigItem(keyName = "lootAlways", name = "Always loot",
		description = "Names (or name starts) always picked up, comma separated.",
		position = 1, section = lootSection)
	default String lootAlways()
	{
		return "Coins, Bandos, Godsword shard, Ecumenical key, Clue scroll, Long bone, Curved bone, Pet general graardor";
	}

	@ConfigItem(keyName = "grabValue", name = "Grab at once above (gp)",
		description = "Drops worth this much are picked up straight away, even mid-minions, making room in the bag if needed (eats food, then drops vials, ranging / stamina potions, a spare prayer potion). Only healing comes first. 0 = off.",
		position = 2, section = lootSection)
	default int grabValue()
	{
		return 100000;
	}

	@ConfigItem(keyName = "useQuickPrayers", name = "Use the quick-prayer orb",
		description = "Turn prayers on/off with the quick-prayer orb when your quick prayers are Protect from Missiles + your best ranged prayer.",
		position = 3, hidden = true)
	default boolean useQuickPrayers()
	{
		return true;
	}

	@Range(min = 10, max = 100)
	@ConfigItem(keyName = "altarBelow", name = "Altar below prayer %",
		description = "Use the altar between kills when prayer is at or below this and it's off cooldown.",
		position = 4, hidden = true)
	default int altarBelow()
	{
		return 85;
	}

	@ConfigItem(keyName = "firstLane", name = "First kill lane",
		description = "Lane when Graardor is already up (West = NW corner, the safe one).",
		position = 15, hidden = true)
	default LaneChoice firstLane()
	{
		return LaneChoice.WEST;
	}

	@ConfigItem(keyName = "laterLane", name = "Later kills lane",
		description = "Lane to wait in for the respawn (Middle = shoot on spawn).",
		position = 16, hidden = true)
	default LaneChoice laterLane()
	{
		return LaneChoice.MIDDLE;
	}

	@Range(min = 0, max = 5)
	@ConfigItem(keyName = "maxRecoveries", name = "Recoveries per kill",
		description = "Desyncs in one kill before control is handed to you.",
		position = 14, hidden = true)
	default int maxRecoveries()
	{
		return 2;
	}

	@Range(min = 10, max = 90)
	@ConfigItem(keyName = "handoffHp", name = "Hand off below HP %",
		description = "Below this with no brew left, the bot stops clicking and hands control to you.",
		position = 13, hidden = true)
	default int handoffHp()
	{
		return 35;
	}

	@Range(min = 2, max = 12)
	@ConfigItem(keyName = "enterDistance", name = "Enter when Graardor is",
		description = "Tiles between Graardor and the west lane before going through the door (you entered at 9+).",
		position = 12, hidden = true)
	default int enterDistance()
	{
		return 5;
	}

	@Range(min = 0, max = 20)
	@ConfigItem(keyName = "rangeBoost", name = "Ranging potion below boost",
		description = "Drink a ranging potion before entering and between kills when the Ranged boost is below this.",
		position = 11, hidden = true)
	default int rangeBoost()
	{
		return 5;
	}

	@Range(min = 30, max = 100)
	@ConfigItem(keyName = "restockHp", name = "Restock HP %",
		description = "While waiting for the respawn, eat up to this.",
		position = 9, hidden = true)
	default int restockHp()
	{
		return 85;
	}

	@Range(min = 10, max = 100)
	@ConfigItem(keyName = "restockPrayer", name = "Restock prayer %",
		description = "While waiting for the respawn, sip prayer at or below this.",
		position = 10, hidden = true)
	default int restockPrayer()
	{
		return 60;
	}

	@ConfigItem(keyName = "lootFood", name = "Loot food when hurt",
		description = "Pick up dropped food below 90% HP (and eat it).",
		position = 17, hidden = true)
	default boolean lootFood()
	{
		return true;
	}

	@Range(min = 10, max = 100)
	@ConfigItem(keyName = "blowpipeHp", name = "Heal special below HP %",
		description = "Only use the blowpipe special at or below this HP.",
		position = 5, hidden = true)
	default int blowpipeHp()
	{
		return 70;
	}

	@Range(min = 50, max = 100)
	@ConfigItem(keyName = "bowAtHp", name = "Main weapon on minions at HP %",
		description = "Once the barrage has healed you to this HP %, finish the minions with the ranged weapon (back to the barrage below 80%).",
		position = 6, hidden = true)
	default int bowAtHp()
	{
		return 98;
	}

	@ConfigItem(keyName = "mouse", name = "Mouse",
		description = "Natural: the cursor travels to each target. Instant: menu entries are sent directly.",
		position = 2, hidden = true)
	default MouseMode mouse()
	{
		return MouseMode.NATURAL;
	}

	@Range(min = 0, max = 250)
	@ConfigItem(keyName = "reactionMs", name = "Reaction time (ms)",
		description = "Average wait after a game tick before the first click of that tick (varies per tick). Graardor's cycle uses half of it. 0 = click at once.",
		position = 0, hidden = true)
	default int reactionMs()
	{
		return 140;
	}

	@ConfigItem(keyName = "lazyFlicks", name = "Lazy minion flicks",
		description = "Above 85% HP, now and then don't switch prayer for Strongstack or Steelwill (15 max hits). Never for Grimspike or Graardor.",
		position = 1, hidden = true)
	default boolean lazyFlicks()
	{
		return true;
	}

	@Range(min = 100, max = 600)
	@ConfigItem(keyName = "cameraZoom", name = "Camera zoom",
		description = "Zoom the camera is set to before entering (lower = further out).",
		position = 21, hidden = true)
	default int cameraZoom()
	{
		return 180;
	}

	@ConfigItem(keyName = "altarName", name = "Altar name", description = "Red-X object at the north end.",
		position = 19, hidden = true)
	default String altarName()
	{
		return "Bandos altar";
	}

	@ConfigItem(keyName = "doorName", name = "Door name", description = "Red-X object at the south end (west wall).",
		position = 20, hidden = true)
	default String doorName()
	{
		return "Big door";
	}
}
