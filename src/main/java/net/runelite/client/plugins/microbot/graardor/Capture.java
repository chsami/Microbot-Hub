package net.runelite.client.plugins.microbot.graardor;

import java.util.ArrayList;
import java.util.List;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InventoryID;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStats;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;

/**
 * Builds one {@link Snap} per game tick. Event handlers (client thread) only note facts here;
 * {@link #build} runs at GameTick, reads the rest of the client and clears the per-tick notes.
 */
public final class Capture
{
	/**
	 * Our animations that are never a shot: eat/drink 829 and the block animations seen in the
	 * 0.1.0 log (424 with a bow, 415 with a staff, 430). Shots are the LEARNED attack animations.
	 */
	private static final java.util.Set<Integer> NEVER_SHOT = new java.util.HashSet<>(java.util.Arrays.asList(829, 424, 415, 430, 1156, 388, 420));
	/**
	 * Graardor's attacks, confirmed in the 0.1.1 log (12 attacks over 9 kills, all after a desync):
	 * 7018 = melee punch (the hit lands the same tick), 7021 = ranged slam. Not attacks: 7019 = block
	 * (every one of our arrows), 7020 = death.
	 */
	private static final java.util.Set<Integer> G_ATTACK = new java.util.HashSet<>(java.util.Arrays.asList(7018, 7021));
	/**
	 * Attack animations that count as a shot. Seeded with 426 (bow of faerdhinen, confirmed in the log;
	 * crystal / twisted bow / shortbows use it too) and 1167 (powered staves). Any other animation
	 * is learned once it repeats exactly 4 ticks apart three times in a row.
	 */
	private final java.util.Set<Integer> attackAnims = new java.util.HashSet<>(java.util.Arrays.asList(426, 1167));
	/** anim -> {last tick seen, 4-tick repeats in a row} */
	private final java.util.Map<Integer, int[]> candidates = new java.util.HashMap<>();

	private final Client client;
	private final ItemManager itemManager;
	/** Fill Snap.others outside kill count too (wolves on trips). */
	volatile boolean scanOthers;

	// per-tick notes from events
	private boolean myAnimStarted;
	private int myAnimId = -1;
	private boolean gAnimStarted;
	private int gAnimId = -1;
	private final List<Integer> hits = new ArrayList<>();
	private final List<String> clicks = new ArrayList<>();

	private int lastGAttackTick = -1000;
	private boolean gWasAlive;
	/** Minion attack animations (0.1.1-0.2.1 logs): Strongstack 6154, Grimspike 7073, Steelwill 7071. */
	static final int STRONG_ATK = 6154, GRIM_ATK = 7073, STEEL_ATK = 7071;
	private final java.util.Map<String, Integer> minionAtk = new java.util.HashMap<>();
	private final java.util.Map<String, Integer> minionPeriod = new java.util.HashMap<>();
	private final java.util.Set<String> minionAtkPending = new java.util.HashSet<>();
	private int gDeathTick = -1;
	private WorldPoint gDeathTile;
	private int weaponCheckTick = -100;
	private int cachedWeaponId = -2;
	private int cachedSpeed = -1;
	private boolean cachedOk;
	private boolean cachedRanged;
	private boolean cachedMagic;
	private String cachedNote = "";

	/** Kill count mode: monster names to list (lower case); empty = off. */
	volatile java.util.Set<String> kcNames = java.util.Collections.emptySet();
	/** Practice target, set by the driver (NPC index; -1 none). */
	volatile int practiceTarget = -1;
	/** Ms until which MenuOptionClicked events are ours (the bot just sent a click). */
	volatile long botClickUntilMs;

	Capture(Client client, ItemManager itemManager)
	{
		this.client = client;
		this.itemManager = itemManager;
	}

	// ------------------------------------------------------------------ events (client thread)

	void onAnimation(Actor a)
	{
		Player me = client.getLocalPlayer();
		if (a == me && me != null)
		{
			int anim = a.getAnimation();
			if (anim != -1 && !NEVER_SHOT.contains(anim) && a.getInteracting() instanceof NPC)
			{
				myAnimStarted = true;
				myAnimId = anim;
			}
		}
		else if (a instanceof NPC && Room.isMinion(((NPC) a).getName()))
		{
			int anim = a.getAnimation();
			if (anim == STRONG_ATK || anim == GRIM_ATK || anim == STEEL_ATK)
			{
				minionAtkPending.add(((NPC) a).getName());
			}
		}
		else if (a instanceof NPC && Room.GRAARDOR.equals(((NPC) a).getName()))
		{
			int anim = a.getAnimation();
			if (G_ATTACK.contains(anim) && me != null && a.getInteracting() == me)
			{
				gAnimStarted = true;
				gAnimId = anim;
			}
		}
	}

	void onHitsplat(Actor a, int amount)
	{
		if (a == client.getLocalPlayer())
		{
			hits.add(amount);
		}
	}

	void onMenuClick(String option, String target)
	{
		if (System.currentTimeMillis() < botClickUntilMs)
		{
			return;
		}
		clicks.add(option + " " + net.runelite.client.util.Text.removeTags(target == null ? "" : target));
	}

	// ------------------------------------------------------------------ GameTick (client thread)

	Snap build()
	{
		Snap s = new Snap();
		s.tick = client.getTickCount();
		s.tickStartMs = System.currentTimeMillis();
		try
		{
			Player me = client.getLocalPlayer();
			if (me == null || client.getTopLevelWorldView() == null)
			{
				return s;
			}
			s.meRaw = me.getWorldLocation();
			s.me = Room.template(client, s.meRaw);
			s.inRoom = Room.inRoom(s.me);
			s.myAnim = me.getAnimation();
			if (myAnimStarted)
			{
				s.shotAnim = myAnimId;
				s.shot = attackAnims.contains(myAnimId) || learn(myAnimId, s.tick, s);
			}
			Actor it = me.getInteracting();
			if (it instanceof NPC)
			{
				s.interactingIndex = ((NPC) it).getIndex();
				s.interactingName = it.getName();
			}
			s.hp = client.getBoostedSkillLevel(Skill.HITPOINTS);
			s.maxHp = client.getRealSkillLevel(Skill.HITPOINTS);
			s.prayer = client.getBoostedSkillLevel(Skill.PRAYER);
			s.maxPrayer = client.getRealSkillLevel(Skill.PRAYER);
			s.protMelee = Rs2Prayer.isPrayerActive(Rs2PrayerEnum.PROTECT_MELEE);
			s.protRange = Rs2Prayer.isPrayerActive(Rs2PrayerEnum.PROTECT_RANGE);
			s.protMagic = Rs2Prayer.isPrayerActive(Rs2PrayerEnum.PROTECT_MAGIC);
			for (String name : minionAtkPending)
			{
				Integer prev = minionAtk.get(name);
				if (prev != null)
				{
					int gap = s.tick - prev;
					if (gap >= 3 && gap <= 8)
					{
						minionPeriod.put(name, gap);
					}
				}
				minionAtk.put(name, s.tick);
			}
			s.minionAtk.putAll(minionAtk);
			s.minionPeriod.putAll(minionPeriod);
			s.hitsOnMe.addAll(hits);
			s.userClicks.addAll(clicks);

			WorldArea mine = me.getWorldArea();
			for (NPC n : client.getTopLevelWorldView().npcs())
			{
				if (n == null || n.getName() == null)
				{
					continue;
				}
				if (Room.GRAARDOR.equals(n.getName()))
				{
					s.gAlive = !n.isDead() && n.getHealthRatio() != 0;
					s.gIndex = n.getIndex();
					s.gTile = Room.template(client, n.getWorldLocation());
					s.gAnim = n.getAnimation();
					s.gTargetsMe = n.getInteracting() == me;
					s.gHpRatio = n.getHealthRatio();
					WorldArea its = n.getWorldArea();
					if (mine != null && its != null)
					{
						s.gInReach = mine.isInMeleeDistance(its);
						s.gDist = mine.distanceTo(its);
					}
				}
				else if (Room.isMinion(n.getName()) && !n.isDead() && n.getHealthRatio() != 0)
				{
					WorldPoint w = Room.template(client, n.getWorldLocation());
					Snap.Npc m = new Snap.Npc();
					m.name = n.getName();
					m.index = n.getIndex();
					m.tile = w;
					m.size = n.getComposition() == null ? 1 : Math.max(1, n.getComposition().getSize());
					m.anim = n.getAnimation();
					m.targetsMe = n.getInteracting() == me;
					m.hpRatio = n.getHealthRatio();
					m.hpScale = n.getHealthScale();
					s.minionNpcs.add(m);
					s.minions.add(n.getName().replace("Sergeant ", "") + "@" + w.getX() + "," + w.getY()
						+ " a" + n.getAnimation() + (n.getInteracting() == me ? " tgtMe" : ""));
				}
				else if ((!kcNames.isEmpty() || scanOthers) && !kcNames.contains(n.getName().toLowerCase()) && !n.isDead()
					&& me != null && n.getWorldLocation().distanceTo2D(me.getWorldLocation()) <= 16)
				{
					Snap.Npc o = new Snap.Npc();
					o.name = n.getName();
					o.index = n.getIndex();
					o.tile = Room.template(client, n.getWorldLocation());
					o.size = n.getComposition() == null ? 1 : Math.max(1, n.getComposition().getSize());
					o.targetsMe = n.getInteracting() == me;
					s.others.add(o);
				}
				if (!kcNames.isEmpty() && kcNames.contains(n.getName().toLowerCase()) && !n.isDead() && n.getHealthRatio() != 0)
				{
					Snap.Npc k = new Snap.Npc();
					k.name = n.getName();
					k.index = n.getIndex();
					k.tile = Room.template(client, n.getWorldLocation());
					k.anim = n.getAnimation();
					k.targetsMe = n.getInteracting() == me;
					k.busy = n.getInteracting() instanceof Player && n.getInteracting() != me;
					k.hpRatio = n.getHealthRatio();
					s.kcNpcs.add(k);
				}
				if (n.getIndex() == practiceTarget)
				{
					s.targetIndex = n.getIndex();
					s.targetAlive = !n.isDead() && n.getHealthRatio() != 0;
				}
			}
			if (gAnimStarted && s.gAlive)
			{
				s.gAttacked = true;
				s.gAttackAnim = gAnimId;
				lastGAttackTick = s.tick;
			}
			s.ticksSinceGAttack = s.tick - lastGAttackTick;
			if (gWasAlive && !s.gAlive)
			{
				gDeathTick = s.tick;
				gDeathTile = s.gTile;
			}
			if (s.gIndex >= 0 || !s.inRoom)
			{
				gWasAlive = s.gAlive;
			}
			s.gDeathTick = gDeathTick;
			s.gDeathTile = gDeathTile;
			s.outsideDoor = !s.inRoom && Room.outsideDoor(s.me);
			s.rangedBoost = client.getBoostedSkillLevel(Skill.RANGED) - client.getRealSkillLevel(Skill.RANGED);
			s.magicLevel = client.getBoostedSkillLevel(Skill.MAGIC);
			s.magicBase = client.getRealSkillLevel(Skill.MAGIC);
			s.spellbook = client.getVarbitValue(net.runelite.api.gameval.VarbitID.SPELLBOOK);
			s.specEnergy = client.getVarpValue(VarPlayerID.SA_ENERGY) / 10;
			s.bandosKc = client.getVarbitValue(net.runelite.api.gameval.VarbitID.GODWARS_COUNTER_BANDOS);
			readWorn(s);
			if (s.inRoom)
			{
				readGround(s, me);
			}
			if (s.inRoom)
			{
				for (Player p : client.getTopLevelWorldView().players())
				{
					if (p != null && p != me && Room.inRoom(Room.template(client, p.getWorldLocation())))
					{
						s.otherPlayers++;
					}
				}
			}
			readInventory(s);
			readWeapon(s);
			s.offense = cachedRanged ? Rs2Prayer.getBestRangePrayer() : cachedMagic ? Rs2Prayer.getBestMagePrayer() : null;
			s.offenseOn = s.offense != null && Rs2Prayer.isPrayerActive(s.offense);
			s.quickOn = Rs2Prayer.isQuickPrayerEnabled();
			s.runOn = net.runelite.client.plugins.microbot.util.player.Rs2Player.isRunEnabled();
			s.runEnergy = client.getEnergy() / 100;
			s.quickSet = Rs2Prayer.isQuickPrayerSet(Rs2PrayerEnum.PROTECT_RANGE) && s.offense != null && Rs2Prayer.isQuickPrayerSet(s.offense);
		}
		finally
		{
			myAnimStarted = false;
			myAnimId = -1;
			gAnimStarted = false;
			gAnimId = -1;
			minionAtkPending.clear();
			hits.clear();
			clicks.clear();
		}
		return s;
	}

	private static boolean hasAction(String[] actions, String a)
	{
		if (actions != null)
		{
			for (String x : actions)
			{
				if (a.equalsIgnoreCase(x))
				{
					return true;
				}
			}
		}
		return false;
	}

	private void readWorn(Snap s)
	{
		ItemContainer worn = client.getItemContainer(InventoryID.WORN);
		if (worn == null)
		{
			return;
		}
		for (Item it : worn.getItems())
		{
			if (it != null && it.getId() > 0)
			{
				String n = client.getItemDefinition(it.getId()).getName();
				if (n != null)
				{
					s.worn.add(n);
				}
			}
		}
	}

	/** Ground items within 12 tiles of us. */
	private void readGround(Snap s, Player me)
	{
		net.runelite.api.Scene scene = client.getTopLevelWorldView().getScene();
		net.runelite.api.Tile[][][] tiles = scene == null ? null : scene.getTiles();
		net.runelite.api.coords.LocalPoint c = me.getLocalLocation();
		if (tiles == null || c == null)
		{
			return;
		}
		int plane = client.getTopLevelWorldView().getPlane();
		for (int x = c.getSceneX() - 12; x <= c.getSceneX() + 12; x++)
		{
			for (int y = c.getSceneY() - 12; y <= c.getSceneY() + 12; y++)
			{
				if (x < 0 || y < 0 || x >= tiles[plane].length || y >= tiles[plane][x].length || tiles[plane][x][y] == null)
				{
					continue;
				}
				java.util.List<net.runelite.api.TileItem> items = tiles[plane][x][y].getGroundItems();
				if (items == null || items.isEmpty())
				{
					continue;
				}
				WorldPoint at = Room.template(client, tiles[plane][x][y].getWorldLocation());
				for (net.runelite.api.TileItem ti : items)
				{
					net.runelite.api.ItemComposition comp = client.getItemDefinition(ti.getId());
					Snap.Ground g = new Snap.Ground();
					g.id = ti.getId();
					g.qty = ti.getQuantity();
					g.name = comp.getName();
					int priceId = comp.getNote() != -1 ? comp.getLinkedNoteId() : ti.getId();
					g.value = g.id == 995 ? g.qty : itemManager.getItemPrice(priceId) * (long) g.qty;
					g.food = hasAction(comp.getInventoryActions(), "Eat");
					g.stackable = comp.isStackable() || comp.getNote() != -1;
					g.tile = at;
					s.ground.add(g);
				}
			}
		}
	}

	/** Learn an attack animation: true once it has repeated 4 ticks apart three times in a row. */
	private boolean learn(int anim, int tick, Snap s)
	{
		int[] c = candidates.computeIfAbsent(anim, k -> new int[]{-100, 0});
		c[1] = tick - c[0] == 4 ? c[1] + 1 : 0;
		c[0] = tick;
		if (c[1] >= 2)
		{
			attackAnims.add(anim);
			s.learnedAnim = anim;
			return true;
		}
		return false;
	}

	private void readInventory(Snap s)
	{
		ItemContainer inv = client.getItemContainer(InventoryID.INV);
		if (inv == null)
		{
			return;
		}
		Item[] items = inv.getItems();
		java.util.Arrays.fill(s.invId, -1);
		s.freeSlots = 28;
		for (int i = 0; i < items.length && i < 28; i++)
		{
			Item item = items[i];
			if (item == null || item.getId() <= 0)
			{
				continue;
			}
			s.freeSlots--;
			net.runelite.api.ItemComposition comp = client.getItemDefinition(item.getId());
			String name = comp.getName();
			if (name == null)
			{
				continue;
			}
			s.invId[i] = item.getId();
			s.invName[i] = name;
			s.invStack[i] = comp.isStackable();
			s.invFood[i] = hasAction(comp.getInventoryActions(), "Eat");
			int priceId = comp.getNote() != -1 ? comp.getLinkedNoteId() : item.getId();
			s.invValue[i] = item.getId() == 995 ? item.getQuantity() : itemManager.getItemPrice(priceId) * (long) item.getQuantity();
			if (hasAction(comp.getInventoryActions(), "Eat"))
			{
				s.foods++;
				if (s.foodSlot < 0)
				{
					s.foodSlot = i;
					s.foodId = item.getId();
				}
			}
			if (s.staminaSlot < 0 && (name.startsWith("Stamina potion(") || name.startsWith("Super energy(") || name.startsWith("Energy potion(")))
			{
				s.staminaSlot = i;
				s.staminaId = item.getId();
			}
			boolean moth = name.equals("Moonlight moth");
			if (s.prayerPotSlot < 0 && (name.startsWith("Prayer potion(") || name.startsWith("Moonlight moth mix") || moth))
			{
				s.prayerPotSlot = i;
				s.prayerPotId = item.getId();
				s.prayerPotAction = moth ? "Release" : "Drink";
			}
			if (s.superSlot < 0 && (name.startsWith("Super restore(") || name.startsWith("Blighted super restore(") || name.startsWith("Sanfew serum(")))
			{
				s.superSlot = i;
				s.superId = item.getId();
			}
			if (s.rangePotSlot < 0 && (name.startsWith("Ranging potion(") || name.startsWith("Divine ranging potion(")
				|| name.startsWith("Bastion potion(") || name.startsWith("Divine bastion potion(") || name.startsWith("Super ranging (")))
			{
				s.rangePotSlot = i;
				s.rangePotId = item.getId();
			}
			if (name.startsWith("Saradomin brew("))
			{
				s.brews++;
				if (s.brewSlot < 0)
				{
					s.brewSlot = i;
					s.brewId = item.getId();
				}
			}
			else if (name.startsWith("Super restore(") || name.startsWith("Prayer potion(") || name.startsWith("Blighted super restore(")
				|| name.startsWith("Sanfew serum(") || name.startsWith("Moonlight moth mix") || moth)
			{
				s.restores++;
				if (s.restoreSlot < 0)
				{
					s.restoreSlot = i;
					s.restoreId = item.getId();
				}
			}
		}
	}

	/** Effective speed = base speed, minus 1 on Rapid for ranged weapons. Re-read every 10 ticks. */
	private int cachedStyle = -1;
	private boolean cachedFixable;

	private void readWeapon(Snap s)
	{
		ItemContainer worn = client.getItemContainer(InventoryID.WORN);
		Item w = worn == null ? null : worn.getItem(EquipmentInventorySlot.WEAPON.getSlotIdx());
		int id = w == null ? -1 : w.getId();
		int styleNow = client.getVarpValue(VarPlayerID.COM_MODE);
		if (id != cachedWeaponId || s.tick - weaponCheckTick >= 10 || styleNow != cachedStyle)
		{
			cachedStyle = styleNow;
			weaponCheckTick = s.tick;
			cachedWeaponId = id;
			ItemStats st = id <= 0 ? null : itemManager.getItemStats(id);
			if (st == null || st.getEquipment() == null)
			{
				cachedSpeed = -1;
				cachedOk = false;
				cachedRanged = false;
				cachedMagic = false;
				cachedNote = id <= 0 ? "no weapon" : "no stats for weapon " + id;
				cachedFixable = false;
			}
			else
			{
				boolean ranged = st.getEquipment().getArange() > 0;
				boolean magic = st.getEquipment().getAmagic() > 0;
				int style = client.getVarpValue(VarPlayerID.COM_MODE);
				int speed = st.getEquipment().getAspeed();
				if (ranged && style == 1)
				{
					speed -= 1; // Rapid
				}
				cachedFixable = ranged && style != 1 && speed == 5;
				cachedSpeed = speed;
				cachedRanged = ranged;
				cachedMagic = magic && !ranged;
				cachedOk = (ranged || magic) && speed == 4;
				cachedNote = !(ranged || magic) ? "melee weapon: not supported"
					: speed != 4 ? speed + "-tick (" + (ranged ? "Rapid needed?" : "not a 4-tick staff") + ")" : "4-tick OK";
			}
		}
		s.weaponId = id;
		s.weaponSpeed = cachedSpeed;
		s.weaponOk = cachedOk;
		s.styleFixable = cachedFixable;
		s.weaponNote = cachedNote;
	}

	// ---- loadout (client thread)

	private Loadout.Item item(int id, String name)
	{
		ItemStats st = id <= 0 ? null : itemManager.getItemStats(id);
		net.runelite.client.game.ItemEquipmentStats eq = st == null ? null : st.getEquipment();
		return new Loadout.Item(name, eq != null && eq.getSlot() == EquipmentInventorySlot.WEAPON.getSlotIdx(),
			st != null && st.isEquipable(), eq == null ? 0 : eq.getAmagic(), eq == null ? 0 : eq.getArange());
	}

	/** From the Inventory Setup if one is chosen, else from what's worn and carried now. */
	Loadout readLoadout(net.runelite.client.plugins.microbot.inventorysetups.InventorySetup setup)
	{
		java.util.List<Loadout.Item> worn = new java.util.ArrayList<>();
		java.util.List<Loadout.Item> bag = new java.util.ArrayList<>();
		int book;
		String source;
		if (setup != null)
		{
			for (net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsItem it : setup.getEquipment())
			{
				if (it != null && it.getId() > 0)
				{
					worn.add(item(it.getId(), it.getName()));
				}
			}
			for (net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsItem it : setup.getInventory())
			{
				if (it != null && it.getId() > 0)
				{
					bag.add(item(it.getId(), it.getName()));
				}
			}
			book = setup.getSpellBook();
			source = "inventory setup \"" + setup.getName() + "\"";
		}
		else
		{
			ItemContainer eq = client.getItemContainer(InventoryID.WORN);
			for (Item it : eq == null ? new Item[0] : eq.getItems())
			{
				if (it.getId() > 0)
				{
					worn.add(item(it.getId(), itemManager.getItemComposition(it.getId()).getName()));
				}
			}
			ItemContainer inv = client.getItemContainer(InventoryID.INV);
			for (Item it : inv == null ? new Item[0] : inv.getItems())
			{
				if (it.getId() > 0)
				{
					bag.add(item(it.getId(), itemManager.getItemComposition(it.getId()).getName()));
				}
			}
			book = -1;
			source = "what you had at start";
		}
		int live = client.getVarbitValue(net.runelite.api.gameval.VarbitID.SPELLBOOK);
		if (book < 0 || book > 3)
		{
			book = live;
		}
		return Loadout.build(worn, bag, book, client.getRealSkillLevel(Skill.MAGIC), source);
	}
}
