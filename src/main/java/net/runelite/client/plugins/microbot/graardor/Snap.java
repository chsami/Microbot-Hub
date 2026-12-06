package net.runelite.client.plugins.microbot.graardor;

import java.util.ArrayList;
import java.util.List;
import net.runelite.api.coords.WorldPoint;

/** Everything read from the client on one game tick (client thread), then handed to the fight thread. */
public final class Snap
{
	public int tick;
	/** System time at the start of the tick's GameTick handler (the click budget counts from here). */
	public long tickStartMs;

	// ---- us
	/** Our true tile in TEMPLATE coordinates (the lanes' coordinates; see Room). */
	public WorldPoint me;
	/** The same tile as the client reports it (instance coordinates inside the room). */
	public WorldPoint meRaw;
	/** An attack animation learned this tick (-1 none). */
	public int learnedAnim = -1;
	public int myAnim = -1;
	/** A known attack animation of ours started this tick while interacting with an NPC. */
	public boolean shot;
	/** Any animation of ours that started this tick while interacting (blocks/eat excluded), shot or not. */
	public int shotAnim = -1;
	public int interactingIndex = -1;
	public String interactingName;
	public int hp, maxHp, prayer, maxPrayer;
	public boolean protMelee, protRange, protMagic, offenseOn;
	/** Minion name -> tick its last attack animation started (6154 / 7073 / 7071). */
	public final java.util.Map<String, Integer> minionAtk = new java.util.HashMap<>();
	/** Minion name -> learned attack interval in ticks (default 5). */
	public final java.util.Map<String, Integer> minionPeriod = new java.util.HashMap<>();
	/** The offensive prayer for the wielded weapon (best unlocked ranged / magic one), null if none. */
	public net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum offense;
	public final List<Integer> hitsOnMe = new ArrayList<>();

	// ---- Graardor
	public boolean gAlive;
	public int gIndex = -1;
	public WorldPoint gTile;
	public int gAnim = -1;
	/** Graardor started an animation this tick while targeting us. */
	public boolean gAttacked;
	public int gAttackAnim = -1;
	public boolean gTargetsMe;
	public boolean gInReach;
	/** Tiles from our tile to the nearest tile of his footprint. */
	public int gDist = -1;
	public int gHpRatio = -1;
	public int ticksSinceGAttack = 999;

	/** Tick Graardor was first seen dead (-1 unknown) and where (template); the respawn is ~160 ticks later. */
	public int gDeathTick = -1;
	public WorldPoint gDeathTile;

	// ---- the room
	public boolean inRoom;
	/** Standing just outside the Big door (template x 2858-2863 next to it). */
	public boolean outsideDoor;
	/** Live minions, structured. */
	public final List<Npc> minionNpcs = new ArrayList<>();
	/** Bandos kill count (varbit GODWARS_COUNTER_BANDOS). */
	public int bandosKc;
	/** Kill-count targets in the scene (Kill count mode). */
	public final List<Npc> kcNpcs = new ArrayList<>();
	/** Kill count mode: every other NPC within 16 tiles (possible threats). */
	public final List<Npc> others = new ArrayList<>();
	/** Ground items within 12 tiles (template tiles). */
	public final List<Ground> ground = new ArrayList<>();
	public int otherPlayers;
	/** "name@x,y anim tgtMe" per live minion, for the log. */
	public final List<String> minions = new ArrayList<>();

	// ---- practice target (the NPC we're fighting outside the room)
	public boolean targetAlive;
	public int targetIndex = -1;

	// ---- inventory / gear
	/** Inventory item id / name per slot (-1 / null = empty). */
	public final int[] invId = new int[28];
	public final String[] invName = new String[28];
	/** GE value of each bag slot (price x quantity). */
	public final long[] invValue = new long[28];
	public final boolean[] invStack = new boolean[28];
	public final boolean[] invFood = new boolean[28];
	public int freeSlots;
	public int foodSlot = -1, foodId = -1, foods;
	public int rangePotSlot = -1, rangePotId = -1;
	/** Names of the worn items. */
	public final java.util.Set<String> worn = new java.util.HashSet<>();
	public int rangedBoost;
	public int magicLevel;
	/** Prayer-only restore: prayer potion, moonlight moth mix ("Drink") or moonlight moth ("Release"). */
	public int prayerPotSlot = -1, prayerPotId = -1;
	public String prayerPotAction = "Drink";
	/** Spellbook varbit (0 standard, 1 ancient, 2 lunar, 3 arceuus); real Magic level. */
	public int spellbook = -1, magicBase;
	/** Quick prayers = Protect from Missiles + the offensive prayer for this weapon; quick prayers on. */
	public boolean quickSet, quickOn, runOn;
	/** A ranged weapon on a non-Rapid style that would be 4-tick on Rapid (fixable by switching style). */
	public boolean styleFixable;
	/** Run energy 0-100; stamina / energy potion in the bag. */
	public int runEnergy = 100, staminaSlot = -1, staminaId = -1;
	/** Super restore (restores Magic/Ranged too; a prayer potion doesn't). */
	public int superSlot = -1, superId = -1;
	/** Special attack energy, 0-100. */
	public int specEnergy;
	public int brewSlot = -1, brewId = -1, brews;
	public int restoreSlot = -1, restoreId = -1, restores;
	public int weaponId = -1;
	/** Effective attack speed in ticks from the item stats + style (-1 unknown). */
	public int weaponSpeed = -1;
	public boolean weaponOk;
	public String weaponNote = "";

	// ---- what the player clicked this tick (MenuOptionClicked), bot clicks excluded
	public final List<String> userClicks = new ArrayList<>();

	public Npc minion(String name)
	{
		for (Npc n : minionNpcs)
		{
			if (n.name.equals(name))
			{
				return n;
			}
		}
		return null;
	}

	public int slotOf(String name)
	{
		for (int i = 0; i < 28; i++)
		{
			if (name.equalsIgnoreCase(invName[i]))
			{
				return i;
			}
		}
		return -1;
	}

	/** One NPC on one tick (template SW tile + size). */
	public static final class Npc
	{
		public String name;
		public int index;
		public WorldPoint tile;
		public int size = 1;
		public int anim;
		public boolean targetsMe;
		/** Fighting another player. */
		public boolean busy;
		public int hpRatio = -1, hpScale = -1;

		public net.runelite.api.coords.WorldArea area()
		{
			return new net.runelite.api.coords.WorldArea(tile, size, size);
		}
	}

	/** One ground item stack. */
	public static final class Ground
	{
		public int id;
		public int qty;
		public String name;
		public long value;
		public boolean food;
		/** Stacks in the bag (coins, runes, noted items): fits with a full bag if we already hold some. */
		public boolean stackable;
		public WorldPoint tile;
	}

	public boolean holds(int itemId)
	{
		for (int i = 0; invId != null && i < invId.length; i++)
		{
			if (invId[i] == itemId)
			{
				return true;
			}
		}
		return false;
	}

	public int hpPercent()
	{
		return maxHp <= 0 ? 100 : hp * 100 / maxHp;
	}

	public int prayerPercent()
	{
		return maxPrayer <= 0 ? 100 : prayer * 100 / maxPrayer;
	}
}
