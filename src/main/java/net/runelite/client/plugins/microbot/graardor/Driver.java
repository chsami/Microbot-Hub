package net.runelite.client.plugins.microbot.graardor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import net.runelite.client.plugins.microbot.graardor.GraardorConfig.Mode;
import net.runelite.client.plugins.microbot.graardor.cycle.CycleController;
import net.runelite.client.plugins.microbot.graardor.cycle.CycleController.Action;
import net.runelite.client.plugins.microbot.graardor.cycle.CycleController.Decision;
import net.runelite.client.plugins.microbot.graardor.cycle.CycleController.Phase;
import net.runelite.client.plugins.microbot.graardor.cycle.Lane;
import net.runelite.client.plugins.microbot.graardor.cycle.Tile;
import net.runelite.client.plugins.microbot.graardor.input.FightInput;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;

/**
 * Runs on its own thread right after each game tick: logs the tick, then (by mode) shadows the
 * player, drives the practice lane, or drives the live Graardor cycle through {@link FightInput}.
 * The cycle logic itself is the pure {@link CycleController}.
 */
public final class Driver
{
	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Driver.class);

	private static final int RECOVER_HIT_TIMEOUT = 15;
	/** Stop starting clicks this far into the tick. */
	private static final int BUDGET_MS = 520;

	private final GraardorConfig config;
	private final net.runelite.api.Client client;
	private final Capture capture;
	private final FightInput input;
	private final TickLog tlog;

	private CycleController ctl;
	private Phase lastPhase = Phase.IDLE;
	private boolean firstKillDone;
	private Lane practiceLane;
	private int practiceTargetIdx = -1;
	private int recoverWaitStart = -1;
	private boolean objectsLogged;

	// requests from the hotkeys (client/AWT thread) -> handled on the fight thread
	private volatile boolean reqToggleControl;
	private volatile boolean reqForceDesync;

	// executor bookkeeping
	private Tile lastWalkTo;
	private int lastWalkTick = -100;
	private Tile prevTile;
	private int drankLeg = -1;
	private final Map<Rs2PrayerEnum, Integer> prayerClickTick = new EnumMap<>(Rs2PrayerEnum.class);

	// shadow stats
	private int predictTick = -1;
	private int shAgree, shLate, shEarly, shUnpredicted, shOffMark;
	// practice / live shot gaps
	private int lastShotTick = -1;
	private final Map<Integer, Integer> gaps = new TreeMap<>();

	// ---- read by the overlay
	public volatile boolean userControl;
	public volatile String status = "";
	public volatile String warn = "";
	public volatile Snap last;
	public volatile Mode mode;

	private final Deque<Snap> queue = new ArrayDeque<>();
	private final AtomicBoolean busy = new AtomicBoolean();
	private ExecutorService thread;

	Driver(GraardorConfig config, net.runelite.api.Client client, Capture capture, FightInput input, TickLog tlog)
	{
		this.config = config;
		this.client = client;
		this.capture = capture;
		this.input = input;
		this.tlog = tlog;
		reset();
	}

	synchronized void reset()
	{
		ctl = new CycleController(config.maxRecoveries(), RECOVER_HIT_TIMEOUT);
		lastPhase = Phase.IDLE;
		firstKillDone = false;
		practiceLane = null;
		practiceTargetIdx = -1;
		capture.practiceTarget = -1;
		userControl = false;
		predictTick = -1;
		shAgree = shLate = shEarly = shUnpredicted = shOffMark = 0;
		lastShotTick = -1;
		gaps.clear();
		objectsLogged = false;
		liveArmed = false;
		kcArmed = false;
		kcAnchor = null;
		kcBlacklist.clear();
		autocastBroken = false;
		barrageFails = 0;
		liveState = LiveState.OUTSIDE;
		kills = 0;
		walkCache.clear();
		status = "";
		warn = "";
	}

	// ------------------------------------------------------------------ threading

	private synchronized ExecutorService thread()
	{
		if (thread == null || thread.isShutdown())
		{
			busy.set(false);
			thread = Executors.newSingleThreadExecutor(r ->
			{
				Thread t = new Thread(r, "graardor-fight");
				t.setDaemon(true);
				return t;
			});
		}
		return thread;
	}

	void shutdown()
	{
		ExecutorService t;
		synchronized (this)
		{
			t = thread;
			thread = null;
		}
		if (t != null)
		{
			t.shutdownNow();
		}
		cancelDoorWalk();
		walker.shutdownNow();
		synchronized (queue)
		{
			queue.clear();
		}
	}

	/** Client thread, every GameTick. */
	void submit(Snap s)
	{
		synchronized (queue)
		{
			queue.add(s);
		}
		if (busy.compareAndSet(false, true))
		{
			thread().execute(this::drain);
		}
	}

	void requestToggleControl()
	{
		reqToggleControl = true;
	}

	void requestForceDesync()
	{
		reqForceDesync = true;
	}

	private void drain()
	{
		try
		{
			while (true)
			{
				Snap s;
				boolean latest;
				synchronized (queue)
				{
					s = queue.poll();
					latest = queue.isEmpty();
				}
				if (s == null)
				{
					return;
				}
				record(s);
				if (latest)
				{
					act(s);
				}
			}
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}
		catch (Exception e)
		{
			log.warn("graardor: fight tick failed", e);
			tlog.line("ERROR", String.valueOf(e));
		}
		finally
		{
			busy.set(false);
			boolean more;
			synchronized (queue)
			{
				more = !queue.isEmpty();
			}
			if (more && busy.compareAndSet(false, true))
			{
				thread().execute(this::drain);
			}
		}
	}

	// ------------------------------------------------------------------ recording

	private void record(Snap s)
	{
		tlog.setTick(s.tick);
		last = s;
		if (s.me == null)
		{
			return;
		}
		boolean practicing = mode == Mode.PRACTICE && practiceLane != null;
		if (!s.inRoom && !practicing && !s.shot)
		{
			return;
		}
		StringBuilder b = new StringBuilder();
		b.append("me ").append(s.me.getX()).append(',').append(s.me.getY()).append(" a").append(s.myAnim)
			.append(" hp ").append(s.hp).append(" pr ").append(s.prayer)
			.append(s.protMelee ? " PM" : "").append(s.protRange ? " PR" : "").append(s.offenseOn ? " OFF" : "");
		if (s.gIndex >= 0)
		{
			b.append(" | G ").append(s.gAlive ? "" : "dead ").append(s.gTile.getX()).append(',').append(s.gTile.getY())
				.append(" a").append(s.gAnim).append(" d").append(s.gDist).append(s.gInReach ? " REACH" : "")
				.append(s.gTargetsMe ? " tgtMe" : "").append(" hp").append(s.gHpRatio);
		}
		if (practicing)
		{
			b.append(" | target ").append(s.targetIndex).append(s.targetAlive ? " alive" : " dead");
		}
		if (!s.minions.isEmpty())
		{
			b.append(" | ").append(String.join("; ", s.minions));
		}
		if (s.otherPlayers > 0)
		{
			b.append(" | players ").append(s.otherPlayers);
		}
		b.append(" | brews ").append(s.brews).append(" restores ").append(s.restores)
			.append(" run ").append(s.runEnergy).append(s.runOn ? "" : " walking");
		tlog.line("TICK", b.toString());
		if (s.learnedAnim >= 0)
		{
			tlog.line("ANIM", "learned attack animation " + s.learnedAnim);
		}
		if (s.shotAnim >= 0 && !s.shot)
		{
			tlog.line("ANIM", "our animation " + s.shotAnim + " (not counted as a shot)");
		}
		if (s.inRoom && !objectsLogged)
		{
			objectsLogged = true; // names/ids/first actions of everything near both lane ends (red-X targets)
			tlog.line("ROOM", "raw " + s.meRaw.getX() + "," + s.meRaw.getY() + " = template " + s.me.getX() + "," + s.me.getY()
				+ (s.meRaw.equals(s.me) ? " (not an instance)" : " (instance)"));
			tlog.line("OBJ", "north: " + input.listObjects(Room.wp(Lane.MIDDLE.northEnd), 12));
			tlog.line("OBJ", "south: " + input.listObjects(Room.wp(Lane.MIDDLE.southEnd), 12));
			tlog.line("WEAPON", s.weaponId + ": " + s.weaponNote);
		}
		if (s.shot)
		{
			int gap = lastShotTick < 0 ? -1 : s.tick - lastShotTick;
			lastShotTick = s.tick;
			if (gap > 0 && gap < 20)
			{
				gaps.merge(gap, 1, Integer::sum);
			}
			tlog.line("SHOT", "anim " + s.shotAnim + " at " + s.me.getX() + "," + s.me.getY() + " gap " + gap
				+ " on " + markName(Room.tile(s.me)) + " target " + s.interactingName);
		}
		if (s.gAttacked)
		{
			tlog.line("GATK", "anim " + s.gAttackAnim + " d" + s.gDist + (s.gInReach ? " REACH" : "") + " me "
				+ s.me.getX() + "," + s.me.getY() + " on " + markName(Room.tile(s.me)));
		}
		for (int h : s.hitsOnMe)
		{
			tlog.line("HIT", h + " (G attack " + s.ticksSinceGAttack + " ticks ago" + (s.protMelee ? ", PM" : "")
				+ (s.protRange ? ", PR" : "") + ")");
		}
		for (String c : s.userClicks)
		{
			tlog.line("CLICK", c, s.tickStartMs);
		}
	}

	private static String markName(Tile t)
	{
		for (Lane l : new Lane[]{Lane.WEST, Lane.MIDDLE})
		{
			if (l.northEnd.equals(t))
			{
				return l.name + " Shoot-Door";
			}
			if (l.southEnd.equals(t))
			{
				return l.name + " Shoot-Altar";
			}
			if (l.northMarks.contains(t))
			{
				return l.name + " A";
			}
			if (l.southMarks.contains(t))
			{
				return l.name + " D";
			}
		}
		return "-";
	}

	// ------------------------------------------------------------------ acting

	private void act(Snap s) throws InterruptedException
	{
		mode = resolveMode(s);
		input.setNatural(config.mouse() == GraardorConfig.MouseMode.NATURAL);
		curTick = s.tick;
		curTickStartMs = s.tickStartMs;
		if (s.me == null)
		{
			return;
		}
		handleRequests(s);
		teleportWatch(s);
		if (s.inRoom)
		{
			trackGround(s);
		}
		if (trip != Trip.NONE && !userControl)
		{
			trip(s);
			prevTile = Room.tile(s.me);
			return;
		}
		switch (mode)
		{
			case RECORD:
				status = s.inRoom ? "Recording" : "Recording (outside the room: only shots are logged)";
				break;
			case SHADOW:
				shadow(s);
				break;
			case PRACTICE:
				practice(s);
				break;
			case LIVE:
				live(s);
				break;
			case KILLCOUNT:
				killCount(s);
				break;
		}
		prevTile = Room.tile(s.me);
	}

	// ---- trips: teleport out, bank to the Inventory Setup, webwalk back to the stronghold

	enum Trip
	{
		NONE, TO_BANK, BANKING, TO_GWD
	}

	volatile Trip trip = Trip.NONE;
	private int tripSince, bankTrips;
	/** The script's scheduled future (Rs2InventorySetup wants one). */
	volatile java.util.concurrent.ScheduledFuture<?> scriptFuture;
	private java.util.concurrent.Future<?> tripJob;
	private volatile String tripResult;

	static final net.runelite.api.coords.WorldPoint STRONGHOLD = new net.runelite.api.coords.WorldPoint(2874, 5329, 2);

	static boolean inGwd(Snap s)
	{
		if (s.inRoom || s.me == null)
		{
			return true;
		}
		int x = s.me.getX(), y = s.me.getY();
		return s.me.getPlane() == 2 && x >= 2820 && x <= 2950 && y >= 5250 && y <= 5380;
	}

	private boolean kcDone(Snap s)
	{
		return s.bandosKc >= config.kcTarget() || s.slotOf("Ecumenical key") >= 0;
	}

	/** Does the bag / gear miss anything from the setup? (no setup: never) */
	private boolean needsBank(Snap s)
	{
		net.runelite.client.plugins.microbot.inventorysetups.InventorySetup setup = config.inventorySetup();
		if (setup == null)
		{
			return false;
		}
		try
		{
			net.runelite.client.plugins.microbot.util.Rs2InventorySetup is = new net.runelite.client.plugins.microbot.util.Rs2InventorySetup(setup, scriptFuture);
			return !is.doesInventoryMatch() || !is.doesEquipmentMatch();
		}
		catch (Exception e)
		{
			return false;
		}
	}

	/** Out of supplies: teleport out and restock, if there's a setup to restock to. */
	private boolean startTrip(Snap s, String why) throws InterruptedException
	{
		if (!true || config.inventorySetup() == null)
		{
			return false;
		}
		tlog.line("TRIP", why + ": teleporting out to bank", s.tickStartMs);
		if (s.inRoom && !panicTeleport(s, why))
		{
			return false; // no way out of the room by ourselves
		}
		setLive(LiveState.STOPPED, s, why + ", restocking");
		trip = Trip.TO_BANK;
		tripSince = s.tick;
		return true;
	}

	private void runJob(String what, java.util.concurrent.Callable<String> job)
	{
		tripResult = null;
		tripJob = walker.submit(() ->
		{
			try
			{
				tripResult = job.call();
			}
			catch (Exception e)
			{
				tripResult = "error: " + e;
			}
		});
	}

	private void trip(Snap s) throws InterruptedException
	{
		wolves(s);
		boolean busy = tripJob != null && !tripJob.isDone();
		if (s.tick - tripSince > 1000)
		{
			endTrip(s, "the " + trip + " step took over 10 minutes");
			return;
		}
		switch (trip)
		{
			case TO_BANK:
				if (s.inRoom)
				{
					status = "Teleporting out";
					return; // the panic teleport is still going (teleportWatch retries it)
				}
				if (busy)
				{
					status = "Walking to a bank";
					return;
				}
				if (tripResult == null)
				{
					tlog.line("TRIP", "walking to the nearest bank (webwalker)", s.tickStartMs);
					runJob("bank", () -> net.runelite.client.plugins.microbot.util.bank.Rs2Bank.walkToBankAndUseBank() ? "ok" : "failed");
					return;
				}
				if ("ok".equals(tripResult) || net.runelite.client.plugins.microbot.util.bank.Rs2Bank.isOpen())
				{
					tripResult = null;
					trip = Trip.BANKING;
					tripSince = s.tick;
					return;
				}
				tlog.line("WARN", "bank walk: " + tripResult + ", trying again", s.tickStartMs);
				tripResult = null;
				return;
			case BANKING:
				if (busy)
				{
					status = "Banking: loading your setup";
					return;
				}
				if (tripResult == null)
				{
					net.runelite.client.plugins.microbot.inventorysetups.InventorySetup setup = config.inventorySetup();
					runJob("setup", () ->
					{
						if (!net.runelite.client.plugins.microbot.util.bank.Rs2Bank.isOpen() && !net.runelite.client.plugins.microbot.util.bank.Rs2Bank.openBank())
						{
							return "bank didn't open";
						}
						net.runelite.client.plugins.microbot.util.bank.Rs2Bank.depositAll();
						net.runelite.client.plugins.microbot.util.Rs2InventorySetup is = new net.runelite.client.plugins.microbot.util.Rs2InventorySetup(setup, scriptFuture);
						boolean eq = is.loadEquipment();
						boolean inv = is.loadInventory();
						boolean ok = is.doesEquipmentMatch() && is.doesInventoryMatch();
						String swapped = hiltSpent ? swapSpentHilt() : null;
						if (swapped != null)
						{
							tripNote = swapped;
						}
						net.runelite.client.plugins.microbot.util.bank.Rs2Bank.closeBank();
						return ok ? "ok" : "setup incomplete (equipment " + eq + ", inventory " + inv + "): out of something in the bank?";
					});
					return;
				}
				if (!"ok".equals(tripResult))
				{
					endTrip(s, "banking: " + tripResult);
					return;
				}
				bankTrips++;
				if (tripNote != null)
				{
					tlog.line("TRIP", tripNote, s.tickStartMs);
					tripNote = null;
				}
				tlog.line("TRIP", "restocked (trip " + bankTrips + "), heading back", s.tickStartMs);
				teleStep = 0;
				teleMethod = null;
				walkFails = 0;
				tripResult = null;
				trip = Trip.TO_GWD;
				tripSince = s.tick;
				return;
			case TO_GWD:
				if (inGwd(s))
				{
					if (busy)
					{
						tripJob.cancel(true);
						net.runelite.client.plugins.microbot.util.walker.Rs2Walker.setTarget(null);
					}
					arrived(s);
					return;
				}
				if (busy)
				{
					status = "Walking to God Wars";
					return;
				}
				if (teleportTowardsGwd(s))
				{
					return; // a teleport is going (or just went)
				}
				if (tripResult != null && !"ok".equals(tripResult) && ++walkFails >= 3)
				{
					endTrip(s, "the webwalker couldn't find a way into God Wars from " + s.me.getX() + "," + s.me.getY() + " (3 tries)");
					return;
				}
				tlog.line("TRIP", "webwalking to the Bandos stronghold from " + s.me.getX() + "," + s.me.getY() + "," + s.me.getPlane(), s.tickStartMs);
				runJob("gwd", () -> net.runelite.client.plugins.microbot.util.walker.Rs2Walker.walkTo(STRONGHOLD, 4) ? "ok" : "failed");
				return;
			default:
		}
	}

	// ---- getting to God Wars: Ghommal's hilt, a Trollheim teleport, a games necklace (Burthorpe), then walk

	static final net.runelite.api.coords.WorldPoint GWD_HOLE = new net.runelite.api.coords.WorldPoint(2916, 3746, 0);
	/** Hilt teleports used up today (hilt 1-2 have 3 a day); static so a plugin restart remembers. */
	private static volatile boolean hiltSpent;
	private int teleStep, teleSentTick = -100, walkFails;
	private net.runelite.api.coords.WorldPoint teleFrom;
	private String teleMethod;

	private volatile String tripNote;

	/**
	 * (Walker thread, bank open.) The hilt is out of teleports for today: bank it and take the next
	 * best way to Trollheim for this session. Preferred: the Trollheim Teleport spell (standard book,
	 * 61 Magic, Eadgar's Ruse) with runes taken from the bank as needed, then a Trollheim tab, then a
	 * games necklace.
	 */
	private String swapSpentHilt()
	{
		net.runelite.client.plugins.microbot.util.bank.Rs2Bank.depositOne("Ghommal's hilt", false); // the worn defender stays
		int book = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
			client.getVarbitValue(net.runelite.api.gameval.VarbitID.SPELLBOOK)).orElse(-1);
		int magic = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
			client.getRealSkillLevel(net.runelite.api.Skill.MAGIC)).orElse(0);
		boolean ruse = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
			net.runelite.client.plugins.microbot.util.player.Rs2Player.getQuestState(net.runelite.api.Quest.EADGARS_RUSE) == net.runelite.api.QuestState.FINISHED).orElse(false);
		net.runelite.client.plugins.microbot.util.magic.Rs2Spells tp = net.runelite.client.plugins.microbot.util.magic.Rs2Spells.TROLLHEIM_TELEPORT;
		if (book == Loadout.SPELLBOOK_STANDARD && magic >= 61 && ruse)
		{
			java.util.Map<net.runelite.client.plugins.microbot.util.magic.Runes, Integer> missing =
				net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
					net.runelite.client.plugins.microbot.util.magic.Rs2Magic.getMissingRunes(tp, 1)).orElse(java.util.Collections.emptyMap());
			boolean all = true;
			for (java.util.Map.Entry<net.runelite.client.plugins.microbot.util.magic.Runes, Integer> e : missing.entrySet())
			{
				all &= net.runelite.client.plugins.microbot.util.bank.Rs2Bank.withdrawX(e.getKey().getItemId(), e.getValue());
			}
			if (all)
			{
				return "hilt out of teleports today: using the Trollheim Teleport spell" + (missing.isEmpty() ? "" : " (took " + missing + " from the bank)");
			}
		}
		if (net.runelite.client.plugins.microbot.util.bank.Rs2Bank.hasBankItem("Trollheim teleport", true)
			&& net.runelite.client.plugins.microbot.util.bank.Rs2Bank.withdrawOne("Trollheim teleport", true))
		{
			return "hilt out of teleports today: took a Trollheim teleport tab";
		}
		if (net.runelite.client.plugins.microbot.util.bank.Rs2Bank.hasBankItem("Games necklace", false)
			&& net.runelite.client.plugins.microbot.util.bank.Rs2Bank.withdrawOne("Games necklace", false))
		{
			return "hilt out of teleports today: took a games necklace (Burthorpe)";
		}
		return "hilt out of teleports today and no Trollheim spell / tab / games necklace in the bank";
	}

	/** True while a teleport is being sent / waited for. False once we're close enough to walk. */
	private boolean teleportTowardsGwd(Snap s) throws InterruptedException
	{
		boolean near = s.me.getPlane() == 0 && s.me.distanceTo2D(GWD_HOLE) <= 80;
		if (teleMethod != null)
		{
			boolean moved = teleFrom != null && s.me.distanceTo2D(teleFrom) > 15;
			if (moved)
			{
				tlog.line("TRIP", teleMethod + ": landed at " + s.me.getX() + "," + s.me.getY(), s.tickStartMs);
				teleMethod = null;
				return false;
			}
			if (s.tick - teleSentTick < 10)
			{
				dialogueFor(teleMethod, s);
				status = "Teleporting (" + teleMethod + ")";
				return true;
			}
			tlog.line("WARN", teleMethod + " didn't move us in 10 ticks" + (teleMethod.startsWith("Ghommal") ? ": out of hilt teleports today?" : ""), s.tickStartMs);
			if (teleMethod.startsWith("Ghommal"))
			{
				hiltSpent = true;
			}
			teleMethod = null;
			teleStep++;
		}
		if (near)
		{
			return false; // walk from here
		}
		// 0 hilt, 1 Trollheim spell, 2 Trollheim tab, 3 games necklace, then give up
		while (teleStep <= 3)
		{
			String sent = tryTeleport(teleStep, s);
			if (sent != null)
			{
				teleMethod = sent;
				teleSentTick = s.tick;
				teleFrom = s.me;
				tlog.line("TRIP", "teleport: " + sent, s.tickStartMs);
				return true;
			}
			teleStep++;
		}
		endTrip(s, "no way to get to God Wars: no Ghommal's hilt teleport left, no Trollheim teleport (tab or spell) and no games necklace."
			+ " Add one to your Inventory setup");
		return true;
	}

	/** Sends teleport {@code step} if we have it; returns its name, or null if we don't. */
	private String tryTeleport(int step, Snap s) throws InterruptedException
	{
		switch (step)
		{
			case 0:
			{
				if (hiltSpent)
				{
					return null;
				}
				for (int i = 0; i < 28; i++)
				{
					if (s.invName[i] != null && s.invName[i].startsWith("Ghommal's"))
					{
						int sl = i, id = s.invId[i];
						return click(() -> input.use(sl, id, "Trollheim")) ? s.invName[i] + " (Trollheim)" : null;
					}
				}
				for (String w : s.worn)
				{
					if (w.startsWith("Ghommal's") && net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment.interact(w, "Trollheim"))
					{
						return w + " (Trollheim, worn)";
					}
				}
				return null;
			}
			case 2:
			{
				int tab = s.slotOf("Trollheim teleport");
				if (tab < 0)
				{
					return null;
				}
				int id = s.invId[tab];
				return click(() -> input.use(tab, id, "Break")) ? "Trollheim teleport tab" : null;
			}
			case 1:
			{
				if (s.spellbook != Loadout.SPELLBOOK_STANDARD || s.magicBase < 61
					|| !runesFor(net.runelite.client.plugins.microbot.util.magic.Rs2Spells.TROLLHEIM_TELEPORT, s))
				{
					return null;
				}
				return net.runelite.client.plugins.microbot.util.magic.Rs2Magic.cast(net.runelite.client.plugins.microbot.util.magic.Rs2Spells.TROLLHEIM_TELEPORT)
					? "Trollheim Teleport spell" : null;
			}
			case 3:
			{
				for (int i = 0; i < 28; i++)
				{
					if (s.invName[i] != null && s.invName[i].startsWith("Games necklace("))
					{
						int sl = i, id = s.invId[i];
						return click(() -> input.use(sl, id, "Rub")) ? "Games necklace (Burthorpe)" : null;
					}
				}
				for (String w : s.worn)
				{
					if (w.startsWith("Games necklace(") && net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment.interact(w, "Burthorpe"))
					{
						return "Games necklace (Burthorpe, worn)";
					}
				}
				return null;
			}
			default:
				return null;
		}
	}

	/** Rubbing a games necklace opens a list: pick Burthorpe. */
	private void dialogueFor(String method, Snap s)
	{
		if (!method.startsWith("Games necklace (Burthorpe)") || s.tick - teleSentTick < 1)
		{
			return;
		}
		try
		{
			net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue.keyPressForDialogueOption("Burthorpe", false);
		}
		catch (Exception e)
		{
			// not open yet
		}
	}

	private void arrived(Snap s) throws InterruptedException
	{
		teleStep = 0;
		teleMethod = null;
		walkFails = 0;
		tlog.line("TRIP", "in God Wars: " + (kcDone(s) ? "kill count done" : "kill count " + s.bandosKc + "/" + config.kcTarget() + " first"), s.tickStartMs);
		trip = Trip.NONE;
		tripResult = null;
		tripPrayer = null;
		toBoss = false;
		kcAnchor = null;
		liveState = LiveState.OUTSIDE;
		liveArmed = true;
		kcArmed = true;
		capture.scanOthers = false;
		mode = resolveMode(s);
		handBack(s);
	}

	private void endTrip(Snap s, String why) throws InterruptedException
	{
		trip = Trip.NONE;
		if (tripJob != null)
		{
			tripJob.cancel(true);
		}
		net.runelite.client.plugins.microbot.util.walker.Rs2Walker.setTarget(null);
		takeOver("trip: " + why);
		alert("GraarDoor-Altar stopped: " + why + ".");
	}

	// ---- wolves on the way up: Protect from Melee while one can reach us, off again once they can't

	/** Send-only prayer toggle (no waiting), only if it isn't already in that state. */
	private static void overhead(Rs2PrayerEnum p, boolean on)
	{
		boolean active = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
			net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer.isPrayerActive(p)).orElse(!on);
		if (active != on)
		{
			net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer.toggle(p);
		}
	}


	private void wolves(Snap s)
	{
		capture.scanOthers = true;
		if (inGwd(s))
		{
			setTripPrayer(null, s, "in God Wars");
			return;
		}
		int wolf = 99, troll = 99;
		boolean trollOnUs = false;
		for (Snap.Npc o : s.others)
		{
			String n = o.name.toLowerCase();
			int d = o.area().distanceTo(s.me);
			if (n.contains("wolf") && !n.contains("were"))
			{
				wolf = Math.min(wolf, d);
			}
			if (n.contains("troll"))
			{
				troll = Math.min(troll, d);
				trollOnUs |= o.targetsMe;
			}
		}
		// wolves bite (within 2 tiles), the trolls below Trollheim throw rocks from range
		Rs2PrayerEnum want = wolf <= 2 ? Rs2PrayerEnum.PROTECT_MELEE
			: (troll <= 10 || trollOnUs) ? Rs2PrayerEnum.PROTECT_RANGE : null;
		if (want != null && s.prayer > 0)
		{
			tripPrayClear = -1;
			setTripPrayer(want, s, want == Rs2PrayerEnum.PROTECT_MELEE ? "wolf " + wolf + " tiles away" : "troll " + troll + " tiles away");
			return;
		}
		if (tripPrayer != null)
		{
			// off once nothing can reach us: no wolf within 5 / troll within 14 for 4 ticks
			boolean clear = tripPrayer == Rs2PrayerEnum.PROTECT_MELEE ? wolf > 5 : troll > 14;
			if (!clear)
			{
				tripPrayClear = -1;
				return;
			}
			tripPrayClear = tripPrayClear < 0 ? s.tick : tripPrayClear;
			if (s.tick - tripPrayClear >= 4)
			{
				setTripPrayer(null, s, "left them behind");
			}
		}
	}

	private Rs2PrayerEnum tripPrayer;
	private int tripPrayClear = -1;

	/** One overhead at a time on trips (send-only toggles). */
	private void setTripPrayer(Rs2PrayerEnum want, Snap s, String why)
	{
		if (want == tripPrayer)
		{
			return;
		}
		if (tripPrayer != null)
		{
			overhead(tripPrayer, false);
		}
		if (want != null)
		{
			overhead(want, true);
		}
		tlog.line("TRIP", (want == null ? "prayer off" : want.name()) + " (" + why + ")", s.tickStartMs);
		tripPrayer = want;
	}


	// ---- user modes: Killcount / Boss / Killcount & Boss -> engine modes

	/** Killcount & Boss: the kill count is done, we're on the boss now. */
	private boolean toBoss;

	private Mode resolveMode(Snap s)
	{
		switch (config.runMode())
		{
			case KILLCOUNT:
				return Mode.KILLCOUNT;
			case BOSS:
				if (bankTrips == 0)
				{
					return Mode.LIVE;
				}
				// after a bank trip the kill count is gone: Boss carries on like Killcount & Boss
			default:
				if (!toBoss && (s.inRoom || (s.outsideDoor && kcDone(s))))
				{
					toBoss = true; // started at the door or in the room: straight to the boss
					liveArmed = liveArmed || userControl;
				}
				return toBoss ? Mode.LIVE : Mode.KILLCOUNT;
		}
	}

	// ---- walking to the Big door (Killcount & Boss, or Boss started elsewhere in the stronghold)

	static final net.runelite.api.coords.WorldPoint DOOR_OUTSIDE = new net.runelite.api.coords.WorldPoint(2860, 5354, 2);
	private final ExecutorService walker = java.util.concurrent.Executors.newSingleThreadExecutor(r ->
	{
		Thread t = new Thread(r, "graardor-walk");
		t.setDaemon(true);
		return t;
	});
	private java.util.concurrent.Future<?> doorWalk;

	private void cancelDoorWalk()
	{
		java.util.concurrent.Future<?> f = doorWalk;
		doorWalk = null;
		if (f != null && !f.isDone())
		{
			f.cancel(true);
			net.runelite.client.plugins.microbot.util.walker.Rs2Walker.setTarget(null);
		}
	}

	/** True while walking to the door (only inside the stronghold: no long trips, no teleports). */
	private boolean walkToDoor(Snap s)
	{
		if (s.me == null || s.me.getPlane() != DOOR_OUTSIDE.getPlane() || s.me.distanceTo2D(DOOR_OUTSIDE) > 80)
		{
			return false;
		}
		if (doorWalk == null || doorWalk.isDone())
		{
			tlog.line("BOT", "walking to the Big door from " + s.me.getX() + "," + s.me.getY(), s.tickStartMs);
			doorWalk = walker.submit(() -> net.runelite.client.plugins.microbot.util.walker.Rs2Walker.walkTo(DOOR_OUTSIDE, 2));
		}
		return true;
	}

	private void handleRequests(Snap s) throws InterruptedException
	{
		if (reqToggleControl)
		{
			reqToggleControl = false;
			teleTries = 0; // your call now
			if (!userControl)
			{
				takeOver("you took over");
			}
			else
			{
				handBack(s);
			}
		}
		if (reqForceDesync)
		{
			reqForceDesync = false;
			if (!userControl && (ctl.phase() == Phase.RUN || ctl.phase() == Phase.FIRED) && ctl.lane() != null)
			{
				Decision d = ctl.resumeWithRecovery(ctl.lane(), obs(s), "forced desync (test)");
				tlog.line("CTRL", "forced desync: " + d);
				recoverWaitStart = -1;
			}
		}
	}

	private void takeOver(String why)
	{
		cancelDoorWalk();
		userControl = true;
		ctl.handOff(why);
		tlog.line("CTRL", "USER CONTROL: " + why);
		status = "Your control: " + why;
	}

	private void handBack(Snap s) throws InterruptedException
	{
		userControl = false;
		boolean bossAhead = mode == Mode.LIVE || config.runMode() == GraardorConfig.RunMode.KILLCOUNT_AND_BOSS;
		if (!inGwd(s) && (mode == Mode.LIVE || mode == Mode.KILLCOUNT))
		{
			// anywhere else: bank first if the bag doesn't match the setup, then walk to the stronghold
			readLoadout(s);
			trip = needsBank(s) ? Trip.TO_BANK : Trip.TO_GWD;
			tripSince = s.tick;
			tlog.line("TRIP", "started outside God Wars: " + trip, s.tickStartMs);
			return;
		}
		if (bossAhead && !s.inRoom && !preflight(s))
		{
			return; // (Killcount & Boss checks the boss supplies before the kill count, so you find out now)
		}
		if (mode == Mode.KILLCOUNT)
		{
			kcAnchor = null;
			tlog.line("KC", "started at kill count " + s.bandosKc);
			return;
		}
		if (mode == Mode.LIVE)
		{
			tlog.line("CTRL", "Live started / resumed");
			liveStart(s);
			return;
		}
		ctl = new CycleController(config.maxRecoveries(), RECOVER_HIT_TIMEOUT);
		lastPhase = Phase.IDLE;
		recoverWaitStart = -1;
		Lane lane = mode == Mode.PRACTICE ? practiceLane : nearestLane(s);
		boolean fightOn = mode == Mode.PRACTICE ? s.targetAlive : s.gAlive;
		if (lane != null && fightOn)
		{
			Decision d = ctl.resumeWithRecovery(lane, obs(s), "handed back");
			tlog.line("CTRL", "handed back mid-fight: " + d);
			execute(d, s);
		}
		else
		{
			tlog.line("CTRL", "handed back");
		}
	}

	private static Lane nearestLane(Snap s)
	{
		return Math.abs(s.me.getX() - Lane.WEST.x) <= Math.abs(s.me.getX() - Lane.MIDDLE.x) ? Lane.WEST : Lane.MIDDLE;
	}

	private CycleController.Obs obs(Snap s)
	{
		CycleController.Obs o = new CycleController.Obs();
		o.tick = s.tick;
		o.trueTile = Room.tile(s.me);
		o.shotStarted = s.shot;
		if (mode == Mode.PRACTICE)
		{
			o.graardorAlive = s.targetAlive;
			// no Graardor to wait for: count the recovery "hit" as landed after 2 ticks on the end tile
			o.graardorHitLanded = ctl.phase() == Phase.RECOVER_WAIT && recoverWaitStart >= 0 && s.tick - recoverWaitStart >= 2;
		}
		else
		{
			o.graardorAlive = s.gAlive;
			o.graardorAttacked = s.gAttacked;
			// NOT s.gInReach: the 0.1.0 log shows him next to us (d1) on every third shot of a clean
			// cycle without attacking. Reach is logged, only a real attack animation counts.
			o.graardorInReach = false;
			// his punch lands the same tick as its animation (0.1.1/0.2.0 logs); a minion's hitsplat
			// within 3 ticks used to count too and made the recovery red-X 2 ticks late
			o.graardorHitLanded = s.gAttacked;
		}
		return o;
	}

	// ---- SHADOW: the player plays, we predict

	private void shadow(Snap s)
	{
		if (!s.inRoom)
		{
			status = "Shadow: waiting for the room";
			return;
		}
		Tile at = Room.tile(s.me);
		if (s.shot)
		{
			Lane lane = Lane.WEST.dirOfShot(at) != null ? Lane.WEST : Lane.MIDDLE.dirOfShot(at) != null ? Lane.MIDDLE : null;
			if (predictTick >= 0)
			{
				int delta = s.tick - (predictTick + 1);
				if (delta == 0)
				{
					shAgree++;
				}
				else if (delta > 0)
				{
					shLate++;
				}
				else
				{
					shEarly++;
				}
				tlog.line("SHADOW", "your shot vs predicted: " + (delta == 0 ? "same tick" : (delta > 0 ? "+" : "") + delta + " ticks"));
			}
			else if (lane != null)
			{
				shUnpredicted++;
			}
			predictTick = -1;
			if (lane == null)
			{
				shOffMark++;
				tlog.line("SHADOW", "shot off the marks at " + at);
			}
			else
			{
				Decision d = ctl.syncOnShot(lane, at, s.tick);
				tlog.line("SHADOW", "synced on " + markName(at) + ", bot would now: " + d);
			}
		}
		else if (ctl.phase() == Phase.RUN || ctl.phase() == Phase.FIRED)
		{
			Phase before = ctl.phase();
			Decision d = ctl.onTick(obs(s));
			if (d.action == Action.ATTACK)
			{
				predictTick = s.tick;
				tlog.line("SHADOW", "bot would ATTACK now (" + d.note + ")");
			}
			if (ctl.phase() != Phase.RUN && ctl.phase() != Phase.FIRED)
			{
				tlog.line("SHADOW", "out of the predicted cycle: " + ctl.lastDesync() + " (waits for your next shot on a mark)");
				ctl.handOff("shadow: waiting for your next shot");
			}
			else if (before == Phase.FIRED && d.action != Action.NONE)
			{
				tlog.line("SHADOW", "bot would now: " + d);
			}
		}
		int n = shAgree + shLate + shEarly;
		status = "Shadow: same tick " + shAgree + "/" + n + " (late " + shLate + ", early " + shEarly + "), unpredicted "
			+ shUnpredicted + ", off-mark " + shOffMark;
	}

	// ---- PRACTICE: kill-count mobs, a lane laid where the player stands

	private void practice(Snap s) throws InterruptedException
	{
		if (userControl)
		{
			return;
		}
		boolean newTarget = s.interactingIndex >= 0 && s.interactingIndex != practiceTargetIdx;
		if (practiceLane == null)
		{
			if (!newTarget)
			{
				status = "Practice: stand at the SOUTH end of 16 tiles of open floor running north, then attack a monster";
				return;
			}
			practiceLane = Lane.at("Practice", Room.tile(s.me));
			tlog.line("CTRL", "practice lane laid: south end " + practiceLane.southEnd + ", north end " + practiceLane.northEnd);
		}
		if (newTarget && (ctl.phase() == Phase.IDLE || ctl.phase() == Phase.DONE || ctl.phase() == Phase.HANDOFF))
		{
			practiceTargetIdx = s.interactingIndex;
			capture.practiceTarget = practiceTargetIdx;
			ctl = new CycleController(config.maxRecoveries(), RECOVER_HIT_TIMEOUT);
			ctl.start(practiceLane, practiceLane.southEnd);
			lastPhase = Phase.IDLE;
			tlog.line("CTRL", "practice: new target " + s.interactingName + " #" + practiceTargetIdx);
			return; // its alive flag is read from the next tick on
		}
		if (ctl.phase() == Phase.IDLE || ctl.phase() == Phase.DONE)
		{
			status = "Practice: attack the next monster (gaps " + gaps + ")";
			return;
		}
		runCycle(s, true);
		status = "Practice: " + ctl.phase() + ", shots " + ctl.shots() + ", gaps " + gaps;
	}

	// ---- LIVE: outside -> cycle -> minions -> loot -> restock -> cycle ...

	public enum LiveState
	{
		OUTSIDE, CYCLE, MINIONS, LOOT, RESTOCK, STOPPED
	}

	/** Ticks from Graardor's first dead tick to his respawn (0.1.1 log: 159-161, 9 kills). */
	static final int RESPAWN_TICKS = 160;

	public volatile LiveState liveState = LiveState.OUTSIDE;
	private boolean liveArmed;
	private int stateSince;
	private final java.util.Set<String> rangeGear = new java.util.LinkedHashSet<>();
	private int doorClickTick = -100, doorTries;
	private int lastEatTick = -100, lastDrinkTick = -100, lastPotTick = -100, lastEquipTick = -100, lastAttackTick = -100;
	private int lootStart = -1, lastTakeTick = -100, lootSeen = -2;
	private final java.util.Map<String, Integer> lootTries = new java.util.HashMap<>();
	private String lastTakeKey = "";
	private int clumpSince = -1;
	private int bpPhase, bpSince, bpEnergy, bpRetryAt = -1;
	private int kills;

	private void setLive(LiveState st, Snap s, String why)
	{
		if (st != liveState)
		{
			tlog.line("LIVE", liveState + " -> " + st + (why.isEmpty() ? "" : ": " + why), s.tickStartMs);
		}
		liveState = st;
		stateSince = s.tick;
	}

	/** Ctrl+Shift+T while the bot is paused, in LIVE: work out where we are and carry on from there. */
	private void liveStart(Snap s) throws InterruptedException
	{
		readLoadout(s);
		if (config.inventorySetup() != null && !loadout.rangeGear.isEmpty())
		{
			rangeGear.clear();
			rangeGear.addAll(loadout.rangeGear);
			tlog.line("LIVE", "range gear (setup) = " + rangeGear);
		}
		else if (s.weaponOk)
		{
			rangeGear.clear();
			rangeGear.addAll(s.worn);
			tlog.line("LIVE", "range gear = " + rangeGear);
		}
		ctl = new CycleController(config.maxRecoveries(), RECOVER_HIT_TIMEOUT);
		lastPhase = Phase.IDLE;
		doorTries = 0;
		if (s.inRoom)
		{
			if (s.gAlive)
			{
				setLive(LiveState.CYCLE, s, "started in the room, Graardor up");
				boolean atDoor = s.me.getX() == Lane.WEST.x && s.me.getY() <= Lane.WEST.southEnd.y + 2;
				if (atDoor)
				{
					ctl.start(Lane.WEST, Lane.WEST.northEnd);
				}
				else
				{
					Decision d = ctl.resumeWithRecovery(nearestLane(s), obs(s), "started mid-kill");
					execute(d, s);
				}
			}
			else if (!s.minionNpcs.isEmpty())
			{
				setLive(LiveState.MINIONS, s, "started with minions up");
			}
			else
			{
				lootStart = s.tick;
				setLive(LiveState.LOOT, s, "started between kills");
			}
		}
		else
		{
			setLive(LiveState.OUTSIDE, s, s.outsideDoor ? "outside the Big door" : "not at the door yet");
		}
	}

	private void live(Snap s) throws InterruptedException
	{
		if (!liveArmed)
		{
			liveArmed = true;
			tlog.line("LIVE", "started (plugin turned on)");
			handBack(s); // starts straight away: setup check, then the loop from wherever we are
			if (userControl || trip != Trip.NONE)
			{
				return;
			}
		}
		if (userControl)
		{
			status = "Live: PAUSED (" + liveState + ")" + (config.pauseKey().getKeyCode() != 0 ? ", press the pause key to resume" : ", turn the plugin off and on to restart");
			return;
		}
		if (!s.inRoom && liveState != LiveState.OUTSIDE && liveState != LiveState.STOPPED)
		{
			takeOver("left the room");
			setLive(LiveState.OUTSIDE, s, "left the room");
			return;
		}
		switch (liveState)
		{
			case OUTSIDE:
				outside(s);
				break;
			case CYCLE:
				cycle(s);
				break;
			case MINIONS:
				minions(s);
				break;
			case LOOT:
				loot(s);
				break;
			case RESTOCK:
				restock(s);
				break;
			default:
				status = "Live: stopped (" + ctl.lastDesync() + ")";
		}
	}

	private static int laneDistance(Snap s)
	{
		if (s.gTile == null)
		{
			return 99;
		}
		net.runelite.api.coords.WorldArea g = new net.runelite.api.coords.WorldArea(s.gTile, 4, 4);
		return g.distanceTo(new net.runelite.api.coords.WorldArea(Lane.WEST.x, Lane.WEST.southEnd.y, 1, 16, Lane.PLANE));
	}

	private void outside(Snap s) throws InterruptedException
	{
		if (s.inRoom)
		{
			entered(s);
			return;
		}
		if (!s.outsideDoor)
		{
			status = walkToDoor(s) ? "Walking to the Big door" : "Go to the Big door (outside, west side) and press start";
			return;
		}
		cancelDoorWalk();
		if (doorDialogue(s))
		{
			return;
		}
		if (setCamera(s))
		{
			return; // facing west, zoomed out: door and altar both easy to click
		}
		if (fixStyle(s))
		{
			return;
		}
		if (!s.weaponOk)
		{
			status = "Live: weapon " + s.weaponNote;
			return;
		}
		String out = outOfSupplies(s);
		if (out != null)
		{
			if (!startTrip(s, out))
			{
				stop(s, out);
			}
			return;
		}
		boolean empty = s.gIndex < 0 && s.minionNpcs.isEmpty();
		int d = laneDistance(s);
		boolean far = s.gAlive && d >= config.enterDistance();
		if (!empty && !far)
		{
			status = "Live: waiting at the door, Graardor " + (s.gAlive ? d + " tiles from the west lane" : "dead, minions up");
			return;
		}
		if (ensureRun(s))
		{
			return;
		}
		if (s.rangedBoost < config.rangeBoost() && s.rangePotSlot >= 0 && s.tick - lastPotTick > 3)
		{
			lastPotTick = s.tick;
			boolean ok = click(() -> input.drink(s.rangePotSlot, s.rangePotId));
			tlog.line("BOT", "pre-pot ranging (boost " + s.rangedBoost + ") " + (ok ? "sent" : "FAILED"), s.tickStartMs);
			return;
		}
		if (!empty && (!s.protRange || s.offense != null && !s.offenseOn))
		{
			prayUp(s);
			status = "Live: prayers on, entering next tick";
			return;
		}
		if (s.tick - doorClickTick > 6)
		{
			if (++doorTries > 3)
			{
				stop(s, "couldn't open the Big door 3 times");
				return;
			}
			doorClickTick = s.tick;
			react();
			capture.botClickUntilMs = System.currentTimeMillis() + 700;
			boolean priv = config.privateInstance();
			String sent = input.objectAction(config.doorName(), Room.DOOR, 4, priv ? "private" : null);
			if (sent == null && priv && input.hasObject(config.doorName(), Room.DOOR, 4))
			{
				stop(s, "the Big door has no private option (private instances need the Hard Combat Achievements)");
				return;
			}
			tlog.line("BOT", "enter" + (priv ? " (private)" : "") + ": " + (sent == null ? "door not found / off screen" : sent) + " (Graardor " + (empty ? "absent" : d + " tiles from the lane") + ")", s.tickStartMs);
		}
		status = "Live: entering";
	}

	private void entered(Snap s) throws InterruptedException
	{
		doorTries = 0;
		ctl = new CycleController(config.maxRecoveries(), RECOVER_HIT_TIMEOUT);
		lastPhase = Phase.IDLE;
		if (s.gAlive)
		{
			Lane lane = config.firstLane() == GraardorConfig.LaneChoice.WEST ? Lane.WEST : Lane.MIDDLE;
			Tile start = lane == Lane.WEST ? Lane.WEST.northEnd : Lane.MIDDLE.southEnd;
			ctl.start(lane, start);
			setLive(LiveState.CYCLE, s, "entered, first kill from " + markName(start));
			runCycle(s, false);
		}
		else if (!s.minionNpcs.isEmpty())
		{
			setLive(LiveState.MINIONS, s, "entered, minions up");
		}
		else
		{
			setLive(LiveState.RESTOCK, s, "entered, waiting for the spawn");
		}
	}

	private void cycle(Snap s) throws InterruptedException
	{
		Phase cp = ctl.phase();
		if (!s.weaponOk && s.styleFixable && (cp == Phase.IDLE || cp == Phase.APPROACH || cp == Phase.WAIT_SPAWN) && fixStyle(s))
		{
			return;
		}
		if (!s.weaponOk && (cp == Phase.IDLE || cp == Phase.APPROACH || cp == Phase.WAIT_SPAWN))
		{
			equip(rangeGear, s);
			status = "Live: " + s.weaponNote + ", putting the ranged gear on before the kill";
			return;
		}
		if (ctl.phase() == Phase.IDLE)
		{
			if (!s.gAlive)
			{
				setLive(LiveState.RESTOCK, s, "no Graardor");
				return;
			}
			Lane lane = config.laterLane() == GraardorConfig.LaneChoice.WEST ? Lane.WEST : Lane.MIDDLE;
			ctl.start(lane, lane == Lane.WEST ? Lane.WEST.northEnd : Lane.MIDDLE.southEnd);
		}
		runCycle(s, false);
		if (ctl.phase() == Phase.DONE)
		{
			kills++;
			clumpSince = -1;
			bpPhase = 0;
			bpRetryAt = -1;
			bowMinions = false;
			rushBow = false;
			grabTries.clear();
			autocastBroken = false; // a fresh check every kill
			barrageFails = 0;
			offTickTries = 0;
			offTickCheckAt = -1;
			setLive(LiveState.MINIONS, s, "Graardor dead (kill " + kills + " this session)");
			minionStartTick = s.tick;
			minionStartHp = -1;
			minionStartPrayer = s.prayer;
			altarDeferLogged = false;
			return;
		}
		if (s.hpPercent() < config.handoffHp() && s.brewSlot < 0 && !userControl)
		{
			takeOver("HP " + s.hpPercent() + "% and no brews");
			panicTeleport(s, "HP " + s.hpPercent() + "% and no brews");
		}
	}

	// ---- minions: Steelwill first with the ranged weapon, then clump Grimspike + Strongstack and barrage

	private void minions(Snap s) throws InterruptedException
	{
		Snap.Npc steel = s.minion(Room.STEELWILL);
		Snap.Npc grim = s.minion(Room.GRIMSPIKE);
		Snap.Npc strong = s.minion(Room.STRONGSTACK);
		if (steel == null && grim == null && strong == null)
		{
			lootStart = s.tick;
			setLive(LiveState.LOOT, s, "minions dead");
			return;
		}
		if (heal(s, config.brewHp()))
		{
			return;
		}
		minionPrayer(s);
		if (grabValuable(s))
		{
			return; // a big drop beats the minions; only healing (above) comes first
		}
		if (s.hpPercent() > 50 && ensureRun(s))
		{
			return;
		}
		if (s.hpPercent() > 50 && thrall(s))
		{
			return;
		}
		if (s.offense != null)
		{
			prayerOn(s.offense, s.offenseOn, s);
		}
		if (steel != null)
		{
			if (blowpipe(s, steel))
			{
				return;
			}
			if (equip(rangeGear, s))
			{
				return;
			}
			attack(steel, s);
			status = "Live: minions, Steelwill first";
			return;
		}
		if (s.shotAnim > 0 && loadout.magicWeapon != null && s.worn.contains(loadout.magicWeapon))
		{
			barrageSeenTick = s.tick;
			barrageFails = 0;
		}
		// healed up off the barrage: finish them with the ranged weapon (back to barrage below 80%)
		if (!bowMinions && s.hpPercent() >= config.bowAtHp())
		{
			bowMinions = true;
			tlog.line("BOT", "minions: healed to " + s.hpPercent() + "%, ranged weapon from here", s.tickStartMs);
		}
		// failsafe: too much minion HP left for the barrage before Graardor is back: the bow is faster
		int spawnSoon = spawnIn(s);
		int left = minionHpLeft(s);
		if (!rushBow && spawnSoon >= 0 && spawnSoon <= RUSH_TICKS && left > RUSH_HP)
		{
			rushBow = true;
			bowMinions = true;
			tlog.line("BOT", "minions: " + left + " HP left with Graardor back in " + spawnSoon + " ticks: ranged weapon", s.tickStartMs);
		}
		else if (bowMinions && !rushBow && s.hpPercent() < 80)
		{
			bowMinions = false;
			tlog.line("BOT", "minions: down to " + s.hpPercent() + "%, back to the barrage", s.tickStartMs);
		}
		if (bowMinions)
		{
			if (equip(rangeGear, s))
			{
				return;
			}
			if (grim != null && strong != null && grim.area().distanceTo(strong.area()) <= 1 && offTick(s, grim, strong))
			{
				return;
			}
			Snap.Npc tgt = grim != null && s.interactingIndex == grim.index ? grim
				: strong != null && s.interactingIndex == strong.index ? strong : grim != null ? grim : strong;
			attack(tgt, s);
			status = "Live: minions with the ranged weapon (healed)";
			return;
		}
		if (!barrageUsable(s))
		{
			Snap.Npc tgt = grim != null ? grim : strong;
			if (blowpipe(s, tgt))
			{
				return; // a heal special (blowpipe / SGS) when hurt
			}
			if (equip(rangeGear, s))
			{
				return;
			}
			attack(tgt, s);
			status = "Live: minions with the ranged weapon (" + noBarrageWhy + ")";
			return;
		}
		if (equip(mageGear(), s))
		{
			return;
		}
		if (!loadout.bloodAoe)
		{
			// blitz / rush hit one target: no clumping, Grimspike (the big hitter) first
			Snap.Npc tgt = grim != null && s.interactingIndex == grim.index ? grim
				: strong != null && s.interactingIndex == strong.index ? strong : grim != null ? grim : strong;
			attack(tgt, s);
			status = "Live: " + loadout.bloodSpell + " on " + tgt.name;
			return;
		}
		if (grim != null && strong != null)
		{
			boolean clumped = grim.area().distanceTo(strong.area()) <= 1;
			if (clumpSince < 0)
			{
				clumpSince = s.tick;
			}
			if (clumped && offTick(s, grim, strong))
			{
				return; // stepped to split their attack ticks; re-attack next tick
			}
			if (clumped || s.tick - clumpSince > 14)
			{
				// keep whichever of the two we're already on (no re-click when the clump wobbles)
				Snap.Npc tgt = s.interactingIndex == grim.index ? grim : s.interactingIndex == strong.index ? strong : clumped ? grim : strong;
				attack(tgt, s);
				status = "Live: barrage " + (clumped ? "(clumped)" : "(no clump, one at a time)");
				return;
			}
			Tile spot = clumpTile(s, grim, strong);
			if (spot != null && !spot.equals(Room.tile(s.me)))
			{
				walkDebounced(spot, s);
			}
			status = "Live: clumping at " + spot;
			return;
		}
		attack(grim != null ? grim : strong, s);
		status = "Live: barrage the last minion";
	}

	/**
	 * A tile to stand on so Strongstack (melee) walks into a tile next to Grimspike (ranged, he stays
	 * put): a free tile at most 2 from Grimspike whose neighbour nearest to Strongstack touches
	 * Grimspike. 0.1.1 log: standing diagonal to Grimspike on the far side from Strongstack.
	 */
	private Tile clumpTile(Snap s, Snap.Npc grim, Snap.Npc strong)
	{
		net.runelite.api.coords.WorldArea g = grim.area();
		Tile me = Room.tile(s.me);
		Tile best = null;
		int bestCost = Integer.MAX_VALUE;
		for (int dx = -2; dx <= grim.size + 1; dx++)
		{
			for (int dy = -2; dy <= grim.size + 1; dy++)
			{
				net.runelite.api.coords.WorldPoint t = new net.runelite.api.coords.WorldPoint(grim.tile.getX() + dx, grim.tile.getY() + dy, grim.tile.getPlane());
				if (g.distanceTo(t) < 1 || g.distanceTo(t) > 2 || !walkable(t))
				{
					continue;
				}
				// where Strongstack ends up: our free cardinal neighbour nearest to him
				net.runelite.api.coords.WorldPoint arrive = null;
				int ad = Integer.MAX_VALUE;
				for (int[] n : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
				{
					net.runelite.api.coords.WorldPoint q = t.dx(n[0]).dy(n[1]);
					if (g.distanceTo(q) == 0 || !walkable(q))
					{
						continue;
					}
					int d = q.distanceTo(strong.tile);
					if (d < ad)
					{
						ad = d;
						arrive = q;
					}
				}
				if (arrive == null || g.distanceTo(arrive) > 1)
				{
					continue;
				}
				// walking distance, plus 2 for a tile two away from Grimspike (next to him clumps more reliably)
				int cost = Math.max(Math.abs(me.x - t.getX()), Math.abs(me.y - t.getY())) + (g.distanceTo(t) == 2 ? 2 : 0);
				if (cost < bestCost)
				{
					bestCost = cost;
					best = Room.tile(t);
				}
			}
		}
		return best;
	}

	// ---- KILL COUNT: goblins around where start was pressed, until the target

	private boolean kcArmed;
	private net.runelite.api.coords.WorldPoint kcAnchor;
	private int kcTargetIdx = -1, kcAttackTick = -100, kcLastShot = -100, kcLastKc = -1;
	private final java.util.Map<Integer, Integer> kcBlacklist = new java.util.HashMap<>();

	// ---- kill count: keep away from monsters of gods we're not wearing an item of

	/** Tiles to keep between us (and our target) and anything that would attack us. Aviansies shoot from range. */
	static final int KEEP_AWAY = 9;
	/** Names that have attacked us this session (unaligned ones too). */
	private final java.util.Set<String> learnedThreats = new java.util.HashSet<>();
	private java.util.Set<GodFactions.God> protectedGods = java.util.EnumSet.noneOf(GodFactions.God.class);
	private String threatSeen = "";

	private java.util.List<Snap.Npc> kcThreats(Snap s)
	{
		java.util.Set<GodFactions.God> prot = GodFactions.protectedFrom(s.worn);
		if (!prot.equals(protectedGods))
		{
			protectedGods = prot;
			java.util.EnumSet<GodFactions.God> open = java.util.EnumSet.allOf(GodFactions.God.class);
			open.removeAll(prot);
			tlog.line("CHECK", "god items worn: " + prot + "; keeping " + KEEP_AWAY + " tiles from " + open + " followers", s.tickStartMs);
		}
		java.util.List<Snap.Npc> out = new java.util.ArrayList<>();
		for (Snap.Npc o : s.others)
		{
			GodFactions.God g = GodFactions.of(o.name);
			if (o.targetsMe)
			{
				learnedThreats.add(o.name);
			}
			if (o.targetsMe || learnedThreats.contains(o.name) || (g != null && !prot.contains(g)))
			{
				out.add(o);
			}
		}
		String names = threatNames(out);
		if (!names.equals(threatSeen))
		{
			threatSeen = names;
			if (!out.isEmpty())
			{
				StringBuilder b = new StringBuilder();
				for (Snap.Npc o : out)
				{
					b.append(o.name).append('@').append(o.tile.getX()).append(',').append(o.tile.getY())
						.append(" d").append(o.area().distanceTo(s.me)).append(o.targetsMe ? " ON ME" : "").append("; ");
				}
				tlog.line("AVOID", "threats: " + b, s.tickStartMs);
			}
		}
		return out;
	}

	private static String threatNames(java.util.List<Snap.Npc> threats)
	{
		java.util.TreeSet<String> n = new java.util.TreeSet<>();
		for (Snap.Npc o : threats)
		{
			n.add(o.name);
		}
		return String.join(", ", n);
	}

	private static boolean nearThreat(net.runelite.api.coords.WorldPoint p, java.util.List<Snap.Npc> threats, int within)
	{
		for (Snap.Npc o : threats)
		{
			if (o.area().distanceTo(p) <= within)
			{
				return true;
			}
		}
		return false;
	}

	private static int threatDist(net.runelite.api.coords.WorldPoint p, java.util.List<Snap.Npc> threats)
	{
		int d = Integer.MAX_VALUE;
		for (Snap.Npc o : threats)
		{
			d = Math.min(d, o.area().distanceTo(p));
		}
		return d;
	}

	private int fightBackIdx = -1, fightBackTick = -100;

	/** Kills whatever non-target is attacking us (nearest first). True while doing that. */
	private boolean kcFightBack(Snap s, java.util.List<Snap.Npc> threats) throws InterruptedException
	{
		Snap.Npc on = null;
		for (Snap.Npc o : threats)
		{
			if (o.targetsMe && (on == null || o.index == fightBackIdx
				|| (on.index != fightBackIdx && o.area().distanceTo(s.me) < on.area().distanceTo(s.me))))
			{
				on = o;
			}
		}
		if (on == null)
		{
			fightBackIdx = -1;
			return false;
		}
		boolean fighting = s.interactingIndex == on.index;
		if (on.index != fightBackIdx)
		{
			fightBackIdx = on.index;
			tlog.line("AVOID", on.name + " #" + on.index + " is attacking us from " + on.area().distanceTo(s.me) + " tiles: killing it first", s.tickStartMs);
		}
		if (!fighting && s.tick - fightBackTick >= 4)
		{
			fightBackTick = s.tick;
			kcTargetIdx = -1;
			Snap.Npc t = on;
			click(() -> input.attack(t.index));
		}
		status = "Kill count: " + on.name + " is attacking us, killing it first";
		return true;
	}

	private final java.util.Map<net.runelite.api.coords.WorldPoint, Boolean> standCache = new java.util.HashMap<>();

	/** Too close to a threat (or one is on us): walk to the nearest tile out of its reach, toward the start spot. */
	// ---- kill count movement: one owner for every step, only ever onto safe tiles
	// (0.6.7: the sweep walked toward a spot near an aviansie, the retreat walked away, the attack
	// walked toward a far goblin: three goals taking turns = running back and forth)

	/** Attack range we plan with (bow 10, staff 10; one tile spare). */
	static final int KC_RANGE = 9;
	private net.runelite.api.coords.WorldPoint kcGoal;
	private int kcGoalTick = -100;
	private String kcGoalWhy;

	/** Inside a threat's reach: must leave. (One tile tighter than "safe", so we don't flip-flop on the edge.) */
	private static boolean danger(net.runelite.api.coords.WorldPoint p, java.util.List<Snap.Npc> threats)
	{
		return !threats.isEmpty() && threatDist(p, threats) <= KEEP_AWAY - 1;
	}

	/** Far enough from every threat to stand on. */
	private static boolean safe(net.runelite.api.coords.WorldPoint p, java.util.List<Snap.Npc> threats)
	{
		return threats.isEmpty() || threatDist(p, threats) >= KEEP_AWAY + 1;
	}

	private void knowStandable(net.runelite.api.coords.WorldPoint centre, int r)
	{
		java.util.List<net.runelite.api.coords.WorldPoint> unknown = new java.util.ArrayList<>();
		for (int dx = -r; dx <= r; dx++)
		{
			for (int dy = -r; dy <= r; dy++)
			{
				net.runelite.api.coords.WorldPoint t = centre.dx(dx).dy(dy);
				if (!standCache.containsKey(t))
				{
					unknown.add(t);
				}
			}
		}
		if (!unknown.isEmpty())
		{
			standCache.putAll(net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
			{
				java.util.Map<net.runelite.api.coords.WorldPoint, Boolean> m = new java.util.HashMap<>();
				for (net.runelite.api.coords.WorldPoint t : unknown)
				{
					m.put(t, Room.standable(client, t));
				}
				return m;
			}).orElse(java.util.Collections.emptyMap()));
		}
	}

	/**
	 * The safe standable tile within {@code r} of {@code centre} (and within {@code range} of
	 * {@code target} if given) that's closest to us. Null if there's none.
	 */
	private net.runelite.api.coords.WorldPoint safeTile(Snap s, net.runelite.api.coords.WorldPoint centre, int r,
		net.runelite.api.coords.WorldPoint target, int range, java.util.List<Snap.Npc> threats)
	{
		knowStandable(centre, r);
		net.runelite.api.coords.WorldPoint best = null;
		int bestD = Integer.MAX_VALUE;
		for (int dx = -r; dx <= r; dx++)
		{
			for (int dy = -r; dy <= r; dy++)
			{
				net.runelite.api.coords.WorldPoint t = centre.dx(dx).dy(dy);
				if (!standCache.getOrDefault(t, false) || !safe(t, threats) || (target != null && t.distanceTo(target) > range))
				{
					continue;
				}
				int d = t.distanceTo(s.me);
				if (d < bestD)
				{
					bestD = d;
					best = t;
				}
			}
		}
		return best;
	}

	/** Start walking to a goal (the only place KC movement is issued). */
	private void goTo(Snap s, net.runelite.api.coords.WorldPoint to, String why) throws InterruptedException
	{
		if (!to.equals(kcGoal))
		{
			tlog.line("KC", "move to " + to.getX() + "," + to.getY() + ": " + why, s.tickStartMs);
		}
		kcGoal = to;
		kcGoalTick = s.tick;
		kcGoalWhy = why;
		walkDebounced(Room.tile(to), s);
	}

	/**
	 * Movement first: if we're inside a threat's reach, leave for the nearest safe tile; if we're
	 * walking to a goal that's still safe, keep walking and do nothing else. True if this tick is
	 * spent moving.
	 */
	private boolean kcMove(Snap s, java.util.List<Snap.Npc> threats) throws InterruptedException
	{
		if (danger(s.me, threats))
		{
			if (kcGoal != null && safe(kcGoal, threats) && s.tick - kcGoalTick < 10)
			{
				walkDebounced(Room.tile(kcGoal), s); // already leaving
				return true;
			}
			net.runelite.api.coords.WorldPoint to = safeTile(s, s.me, 12, null, 0, threats);
			if (to == null && kcAnchor != null)
			{
				to = safeTile(s, kcAnchor, 10, null, 0, threats);
			}
			if (to == null)
			{
				status = "Kill count: no safe tile near " + threatNames(threats);
				return false;
			}
			kcTargetIdx = -1;
			goTo(s, to, "too close to " + threatNames(threats) + " (" + threatDist(s.me, threats) + " tiles)");
			status = "Kill count: stepping away from " + threatNames(threats);
			return true;
		}
		if (kcGoal != null)
		{
			boolean arrived = s.me.distanceTo(kcGoal) <= 1;
			if (arrived || !safe(kcGoal, threats) || s.tick - kcGoalTick > 20)
			{
				kcGoal = null; // there, or it stopped being a good idea
				return false;
			}
			walkDebounced(Room.tile(kcGoal), s);
			status = "Kill count: walking (" + kcGoalWhy + ")";
			return true;
		}
		return false;
	}

	/**
	 * Shoot it from where we stand if it's in range; otherwise walk to a safe tile in range of it
	 * first (never let the attack click walk us into an aviansie's reach). False if there's no
	 * safe tile to shoot it from.
	 */
	private boolean engage(Snap s, Snap.Npc n, java.util.List<Snap.Npc> threats) throws InterruptedException
	{
		if (n.area().distanceTo(s.me) <= KC_RANGE)
		{
			if (s.interactingIndex != n.index && s.tick - kcClickTick >= 4)
			{
				kcClickTick = s.tick;
				kcAttackTick = s.tick;
				boolean ok = click(() -> input.attack(n.index));
				tlog.line("KC", "attack " + n.name + " #" + n.index + " at " + n.tile + (ok ? " sent" : " FAILED"), s.tickStartMs);
			}
			status = "Kill count " + s.bandosKc + "/" + config.kcTarget() + ": fighting " + n.name;
			return true;
		}
		net.runelite.api.coords.WorldPoint spot = safeTile(s, n.tile, KC_RANGE - 1, n.tile, KC_RANGE - 1, threats);
		if (spot == null)
		{
			return false;
		}
		goTo(s, spot, "in range of " + n.name + " #" + n.index);
		return true;
	}

	private int kcClickTick = -100;


	// ---- the sweep: the stronghold's goblin spots, visited in turn when the one we're at runs dry

	/** {centre, where to stand}: east camp, west side, south-west pens (from 334 kills in the logs). */
	static final net.runelite.api.coords.WorldPoint[][] SWEEP = {
		{new net.runelite.api.coords.WorldPoint(2878, 5327, 2), new net.runelite.api.coords.WorldPoint(2874, 5329, 2)},
		{new net.runelite.api.coords.WorldPoint(2857, 5328, 2), new net.runelite.api.coords.WorldPoint(2860, 5328, 2)},
		{new net.runelite.api.coords.WorldPoint(2862, 5311, 2), new net.runelite.api.coords.WorldPoint(2866, 5314, 2)},
	};
	static final int SWEEP_RADIUS = 8;
	private int sweepIdx, sweepIdleSince = -1;

	static boolean inSweepArea(net.runelite.api.coords.WorldPoint p)
	{
		for (net.runelite.api.coords.WorldPoint[] a : SWEEP)
		{
			if (a[0].distanceTo(p) <= SWEEP_RADIUS)
			{
				return true;
			}
		}
		return false;
	}

	static int nearestArea(net.runelite.api.coords.WorldPoint p)
	{
		int best = 0;
		for (int i = 1; i < SWEEP.length; i++)
		{
			if (SWEEP[i][0].distanceTo2D(p) < SWEEP[best][0].distanceTo2D(p))
			{
				best = i;
			}
		}
		return best;
	}

	/** Nothing to hit: go to (or wait a little at) the current spot, then move on to the next. */
	private void sweepOn(Snap s, java.util.List<Snap.Npc> threats) throws InterruptedException
	{
		net.runelite.api.coords.WorldPoint stand = SWEEP[sweepIdx][1];
		if (s.me.distanceTo2D(stand) > 3)
		{
			net.runelite.api.coords.WorldPoint to = safe(stand, threats) ? stand : safeTile(s, stand, 6, null, 0, threats);
			if (to == null)
			{
				// that spot's under a threat: try the next one, and if every spot is, wait where we are (we're safe)
				int tried = 0;
				while (tried++ < SWEEP.length && to == null)
				{
					sweepIdx = (sweepIdx + 1) % SWEEP.length;
					stand = SWEEP[sweepIdx][1];
					to = safe(stand, threats) ? stand : safeTile(s, stand, 6, null, 0, threats);
				}
				if (to == null)
				{
					if (s.tick - sweepWaitLog >= 20)
					{
						sweepWaitLog = s.tick;
						tlog.line("KC", "sweep: every spot is near " + threatNames(threats) + ", waiting here", s.tickStartMs);
					}
					status = "Kill count " + s.bandosKc + "/" + config.kcTarget() + ": waiting for " + threatNames(threats) + " to move off";
					return;
				}
				kcAnchor = SWEEP[sweepIdx][0];
			}
			goTo(s, to, "sweep spot " + (sweepIdx + 1));
			status = "Kill count " + s.bandosKc + "/" + config.kcTarget() + ": sweeping to spot " + (sweepIdx + 1) + "/" + SWEEP.length;
			return;
		}
		if (sweepIdleSince < 0)
		{
			sweepIdleSince = s.tick;
		}
		if (s.tick - sweepIdleSince >= 8)
		{
			sweepIdx = (sweepIdx + 1) % SWEEP.length;
			kcAnchor = SWEEP[sweepIdx][0];
			sweepIdleSince = -1;
			tlog.line("KC", "sweep: nothing at this spot, on to spot " + (sweepIdx + 1), s.tickStartMs);
		}
		status = "Kill count " + s.bandosKc + "/" + config.kcTarget() + ": waiting for goblins at spot " + (sweepIdx + 1);
	}

	private int sweepWaitLog = -100;


	private void killCount(Snap s) throws InterruptedException
	{
		java.util.Set<String> names = new java.util.HashSet<>();
		for (String x : config.kcNames().split(","))
		{
			if (!x.trim().isEmpty())
			{
				names.add(x.trim().toLowerCase());
			}
		}
		capture.kcNames = names;
		if (!kcArmed)
		{
			kcArmed = true;
			tlog.line("KC", "started (plugin turned on)");
			handBack(s); // starts straight away
			if (trip != Trip.NONE)
			{
				return; // outside God Wars: the trip takes it from here
			}
		}
		if (s.bandosKc != kcLastKc)
		{
			if (kcLastKc >= 0)
			{
				tlog.line("KC", "kill count " + s.bandosKc + "/" + config.kcTarget());
			}
			kcLastKc = s.bandosKc;
		}
		if (userControl)
		{
			status = "Kill count " + s.bandosKc + "/" + config.kcTarget() + ": PAUSED";
			return;
		}
		if (kcDone(s))
		{
			if (config.runMode() == GraardorConfig.RunMode.KILLCOUNT_AND_BOSS || bankTrips > 0)
			{
				toBoss = true;
				liveArmed = true; // no second start press: straight on to the door
				tlog.line("KC", "kill count " + s.bandosKc + " reached: on to Graardor", s.tickStartMs);
				liveStart(s);
				return;
			}
			takeOver("kill count " + s.bandosKc + " reached");
			return;
		}
		if (kcAnchor == null)
		{
			sweepIdx = nearestArea(s.me);
			kcAnchor = SWEEP[sweepIdx][0];
		}
		if (heal(s, config.brewHp()))
		{
			return;
		}
		if (s.shot)
		{
			kcLastShot = s.tick;
		}
		java.util.List<Snap.Npc> threats = kcThreats(s);
		if (kcFightBack(s, threats))
		{
			return; // something's already attacking us: running doesn't help (aviansies fly), killing it does
		}
		if (kcMove(s, threats))
		{
			return; // stepping out of reach of a threat, or still walking to a safe spot
		}
		Snap.Npc current = null;
		for (Snap.Npc n : s.kcNpcs)
		{
			if (n.index == kcTargetIdx)
			{
				current = n;
			}
		}
		if (current != null && !current.busy)
		{
			if (nearThreat(current.tile, threats, KEEP_AWAY - 2))
			{
				kcBlacklist.put(current.index, s.tick + 30);
				tlog.line("AVOID", current.name + " #" + current.index + " is next to " + threatNames(threats) + ": leaving it", s.tickStartMs);
				kcTargetIdx = -1;
				return;
			}
			boolean stalled = s.tick - kcAttackTick > 12 && kcLastShot < kcAttackTick;
			if (stalled)
			{
				kcBlacklist.put(current.index, s.tick + 60);
				tlog.line("KC", "no shot on " + current.name + " #" + current.index + " in 12 ticks: skipping it", s.tickStartMs);
				kcTargetIdx = -1;
			}
			else if (engage(s, current, threats))
			{
				return;
			}
		}
		Snap.Npc pick = null;
		int best = Integer.MAX_VALUE;
		for (Snap.Npc n : s.kcNpcs)
		{
			Integer until = kcBlacklist.get(n.index);
			if (n.busy || (until != null && until > s.tick) || !(inSweepArea(n.tile) || n.tile.distanceTo2D(s.me) <= 6 || n.targetsMe)
				|| (!n.targetsMe && nearThreat(n.tile, threats, KEEP_AWAY)))
			{
				continue;
			}
			int d = n.tile.distanceTo(s.me) - (n.targetsMe ? 100 : 0); // anything already on us first
			if (d < best)
			{
				best = d;
				pick = n;
			}
		}
		if (pick == null)
		{
			sweepOn(s, threats);
			return;
		}
		sweepIdleSince = -1;
		kcTargetIdx = pick.index;
		kcAttackTick = s.tick;
		if (!engage(s, pick, threats))
		{
			kcBlacklist.put(pick.index, s.tick + 30); // nowhere safe to shoot it from
			kcTargetIdx = -1;
		}
	}

	// ---- minion prayers: protect from whoever attacks next, split Grimspike/Strongstack if on the same tick

	private static final int GRIM_MAX = 21, STEEL_MAX = 15, STRONG_MAX = 15;
	private int offTickTries, lastOffTickStep = -100, offTickCheckAt = -1, lazyRollTick = -1;

	/** Next attack tick of a minion at or after {@code from}, -1 if unknown (no attack seen in 20 ticks). */
	private static int nextAttack(Snap s, String name, int from)
	{
		Integer last = s.minionAtk.get(name);
		if (last == null || s.tick - last > 20)
		{
			return -1;
		}
		int period = s.minionPeriod.getOrDefault(name, 5);
		int t = last + period;
		while (t < from)
		{
			t += period;
		}
		return t;
	}

	/**
	 * A prayer clicked during tick T is up on tick T+1, the tick an NPC's attack is checked against it.
	 * So: whoever attacks on T+1 decides the protection now; two at once -> the bigger max hit
	 * (Grimspike 21 > Steelwill / Strongstack 15). Nobody attacks next tick -> keep what's up.
	 */
	private void minionPrayer(Snap s) throws InterruptedException
	{
		int t1 = s.tick + 1;
		Rs2PrayerEnum want = null;
		int best = -1;
		String who = "";
		for (Snap.Npc m : s.minionNpcs)
		{
			int max;
			Rs2PrayerEnum p;
			switch (m.name)
			{
				case Room.GRIMSPIKE:
					max = GRIM_MAX;
					p = Rs2PrayerEnum.PROTECT_RANGE;
					break;
				case Room.STEELWILL:
					max = STEEL_MAX;
					p = Rs2PrayerEnum.PROTECT_MAGIC;
					break;
				default:
					max = STRONG_MAX;
					p = Rs2PrayerEnum.PROTECT_MELEE;
			}
			if (nextAttack(s, m.name, t1) == t1 && max > best)
			{
				best = max;
				want = p;
				who = m.name.replace("Sergeant ", "");
			}
		}
		if (want == null)
		{
			if (!s.protRange && !s.protMelee && !s.protMagic)
			{
				// nothing predicted (no attack seen yet): the biggest hitter alive
				want = s.minion(Room.GRIMSPIKE) != null ? Rs2PrayerEnum.PROTECT_RANGE
					: s.minion(Room.STEELWILL) != null ? Rs2PrayerEnum.PROTECT_MAGIC : Rs2PrayerEnum.PROTECT_MELEE;
				who = "default";
			}
			else
			{
				return;
			}
		}
		boolean active = want == Rs2PrayerEnum.PROTECT_RANGE ? s.protRange : want == Rs2PrayerEnum.PROTECT_MAGIC ? s.protMagic : s.protMelee;
		// a person doesn't nail every flick: above 85% HP, now and then let a 15-max hit through
		// (Strongstack / Steelwill only, one roll per attack, never with no protection up at all)
		if (!active && best <= STRONG_MAX && config.lazyFlicks() && s.hpPercent() >= 85
			&& (s.protRange || s.protMelee || s.protMagic) && lazyRollTick != t1)
		{
			lazyRollTick = t1;
			if (rnd.nextDouble() < 0.2)
			{
				tlog.line("PRAY", "lazy: no flick for " + who + " on t" + t1 + " (HP " + s.hpPercent() + "%)", s.tickStartMs);
				return;
			}
		}
		if (!active)
		{
			tlog.line("PRAY", want + " for " + who + " attacking on t" + t1, s.tickStartMs);
			prayerOn(want, false, s);
		}
	}

	/**
	 * Grimspike and Strongstack attacking on the same tick can't both be protected. Grimspike stays
	 * put; Strongstack has to stand next to us. NPCs move and attack in the same tick, so a 1-tile step
	 * changes nothing: we run 2 tiles on the tick before his attack (clicked 2 ticks before, a click
	 * lands next tick), so on his attack tick he's 2 steps away, walks 1 and attacks a tick late.
	 * His new spot must still touch Grimspike for the barrage. Up to 3 tries a kill, each checked
	 * against his next attacks (logged as OFFTICK).
	 */
	private boolean offTick(Snap s, Snap.Npc grim, Snap.Npc strong) throws InterruptedException
	{
		int ng = nextAttack(s, Room.GRIMSPIKE, s.tick + 1);
		int ns = nextAttack(s, Room.STRONGSTACK, s.tick + 1);
		if (ng < 0 || ns < 0)
		{
			return false;
		}
		int pg = s.minionPeriod.getOrDefault(Room.GRIMSPIKE, 5);
		boolean onTick = Math.floorMod(ng - ns, pg) == 0;
		if (offTickCheckAt >= 0 && s.tick >= offTickCheckAt)
		{
			tlog.line("OFFTICK", onTick ? "still on the same tick (try " + offTickTries + ")" : "split: Grimspike next t" + ng + ", Strongstack t" + ns, s.tickStartMs);
			offTickCheckAt = -1;
		}
		if (!onTick || offTickTries >= 3 || s.tick - lastOffTickStep < 12 || ns - s.tick != 2)
		{
			return false;
		}
		if (!s.runOn)
		{
			if (offTickTries == 0)
			{
				offTickTries = 3;
				tlog.line("OFFTICK", "run is off: a 2-tile step takes 2 ticks, not trying", s.tickStartMs);
			}
			return false;
		}
		Tile me = Room.tile(s.me);
		net.runelite.api.coords.WorldArea g = grim.area();
		net.runelite.api.coords.WorldArea st = strong.area();
		Tile step = null;
		int bestCost = Integer.MAX_VALUE;
		for (int dx = -2; dx <= 2; dx++)
		{
			for (int dy = -2; dy <= 2; dy++)
			{
				if (Math.max(Math.abs(dx), Math.abs(dy)) != 2)
				{
					continue; // exactly 2 tiles: one tick of running
				}
				net.runelite.api.coords.WorldPoint t = new net.runelite.api.coords.WorldPoint(me.x + dx, me.y + dy, me.plane);
				net.runelite.api.coords.WorldPoint mid = new net.runelite.api.coords.WorldPoint(me.x + Integer.signum(dx), me.y + Integer.signum(dy), me.plane);
				if (g.distanceTo(t) < 1 || g.distanceTo(t) > 3 || st.distanceTo(t) == 0 || g.distanceTo(mid) == 0
					|| st.distanceTo(mid) == 0 || !walkable(t) || !walkable(mid))
				{
					continue;
				}
				// where Strongstack has to go: our free cardinal neighbour nearest him
				net.runelite.api.coords.WorldPoint arrive = null;
				int ad = Integer.MAX_VALUE;
				for (int[] n : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
				{
					net.runelite.api.coords.WorldPoint q = t.dx(n[0]).dy(n[1]);
					if (g.distanceTo(q) == 0 || !walkable(q))
					{
						continue;
					}
					int dd = st.distanceTo(q);
					if (dd < ad)
					{
						ad = dd;
						arrive = q;
					}
				}
				// he needs 2+ steps (so he can't walk and hit on his tick), and ends up touching Grimspike
				if (arrive == null || ad < 2 || g.distanceTo(arrive) > 1)
				{
					continue;
				}
				int cost = ad * 10 + g.distanceTo(t); // as few extra steps for him as will do, close to Grimspike
				if (cost < bestCost)
				{
					bestCost = cost;
					step = Room.tile(t);
				}
			}
		}
		if (step == null)
		{
			tlog.line("OFFTICK", "on the same tick (Grimspike t" + ng + ", Strongstack t" + ns + ") but no 2-tile step keeps the clump", s.tickStartMs);
			lastOffTickStep = s.tick; // look again in 12 ticks
			return false;
		}
		offTickTries++;
		lastOffTickStep = s.tick;
		offTickCheckAt = s.tick + 8;
		Tile to = step;
		boolean ok = click(() -> input.walk(Room.wp(to)));
		lastWalkTo = to;
		lastWalkTick = s.tick;
		lastAttackTick = -100; // re-attack as soon as we arrive
		tlog.line("OFFTICK", "on the same tick (Grimspike t" + ng + ", Strongstack t" + ns + "): run 2 tiles to " + to + " on t" + (s.tick + 1) + (ok ? " sent" : " FAILED"), s.tickStartMs);
		return true;
	}

	private final java.util.Map<net.runelite.api.coords.WorldPoint, Boolean> walkCache = new java.util.HashMap<>();

	private boolean walkable(net.runelite.api.coords.WorldPoint t)
	{
		return walkCache.computeIfAbsent(t, k -> net.runelite.client.plugins.microbot.Microbot.getClientThread()
			.runOnClientThreadOptional(() -> Room.walkable(client, k)).orElse(false));
	}

	private boolean blowpipe(Snap s, Snap.Npc steel) throws InterruptedException
	{
		String specWeapon = loadout.healSpecWeapon;
		if (specWeapon == null)
		{
			return false;
		}
		int bp = s.slotOf(specWeapon);
		boolean wielding = s.worn.contains(specWeapon);
		if (bpPhase == 0)
		{
			if ((bp < 0 && !wielding) || s.specEnergy < 50 || s.hpPercent() > config.blowpipeHp() || s.tick < bpRetryAt)
			{
				return false;
			}
			bpPhase = 1;
			bpSince = s.tick;
			bpEnergy = s.specEnergy;
		}
		// a special shows as spec energy going down (5061 is every blowpipe shot, not just the
		// special: 0.4.x took a plain shot for the special and swapped bowfa <-> blowpipe forever)
		if (bpPhase == 2 && s.specEnergy <= bpEnergy - 25)
		{
			if (s.specEnergy >= 50 && s.hpPercent() <= config.blowpipeHp())
			{
				tlog.line("BOT", "blowpipe special landed, another one (" + s.specEnergy + "%)", s.tickStartMs);
				bpPhase = 1; // stay on the blowpipe: no swap between specials
				bpSince = s.tick;
				bpEnergy = s.specEnergy;
			}
			else
			{
				tlog.line("BOT", "blowpipe special landed, back to the ranged weapon", s.tickStartMs);
				bpPhase = 0;
				return false;
			}
		}
		else if (s.tick - bpSince > 12)
		{
			tlog.line("BOT", "blowpipe special gave up (no energy used in 12 ticks): not again this kill", s.tickStartMs);
			bpPhase = 0;
			bpRetryAt = s.tick + 200;
			return false;
		}
		if (!wielding)
		{
			if (s.tick - lastEquipTick >= 2)
			{
				lastEquipTick = s.tick;
				click(() -> input.wear(bp, s.invId[bp]));
			}
			return true;
		}
		if (bpPhase == 1)
		{
			bpPhase = 2;
			boolean on = input.specOn();
			tlog.line("BOT", "blowpipe special " + (on ? "on" : "toggle FAILED"));
			lastAttackTick = -100;
		}
		attack(steel, s);
		return true;
	}

	private int minionShotTick = -100;
	private boolean bowMinions, rushBow;
	/** 20 seconds; the minions' combined HP above which the barrage is too slow by then. */
	static final int RUSH_TICKS = 33, RUSH_HP = 62;

	/** Combined HP of the minions still up, from their health bars (full if no bar shown yet). */
	static int minionHpLeft(Snap s)
	{
		int total = 0;
		for (Snap.Npc m : s.minionNpcs)
		{
			int max = m.name.contains("Grimspike") ? 146 : m.name.contains("Strongstack") ? 128 : 127;
			total += m.hpRatio < 0 || m.hpScale <= 0 ? max : (int) Math.ceil(max * (double) m.hpRatio / m.hpScale);
		}
		return total;
	}
	private int barrageSeenTick = -100, barrageClickTick = -100, barrageFails;
	private boolean autocastBroken;
	private String noBarrageWhy = "";

	/**
	 * Blood Barrage needs 92 Magic (brews drain it) and the weapon set to autocast it (0.2.0 log: the
	 * spear poked instead and the bot kept clicking for ~30 s). Restores Magic with a super restore
	 * when it can; otherwise, or after two attacks without a cast, the minions get the ranged weapon.
	 */
	private boolean barrageUsable(Snap s) throws InterruptedException
	{
		if (autocastBroken)
		{
			noBarrageWhy = "the barrage weapon isn't autocasting";
			return false;
		}
		if (loadout.bloodSpell == null || !true)
		{
			noBarrageWhy = loadout.magicWeapon == null ? "no magic weapon in the setup" : "no blood spell on this spellbook / level";
			return false;
		}
		if (mageGear().stream().noneMatch(n -> s.slotOf(n) >= 0 || s.worn.contains(n)))
		{
			noBarrageWhy = loadout.magicWeapon + " not in the bag";
			return false;
		}
		if (!runesFor(loadout.bloodSpell, s))
		{
			noBarrageWhy = "no runes for " + loadout.bloodSpell;
			return false;
		}
		if (s.magicLevel < loadout.bloodLevel())
		{
			// 3:1 brew:restore: only restore once 3 brews are owed (or prayer needs a sip anyway);
			// until then the ranged weapon does the minions
			boolean due = brewsSinceRestore >= BREWS_PER_RESTORE || (s.prayerPercent() <= 70 && !prayerLastsToAltar(s));
			if (s.superSlot >= 0 && due)
			{
				if (s.tick - lastDrinkTick >= DRINK_GAP && s.tick - lastEatTick >= 2)
				{
					sipSuper(s, "Magic " + s.magicLevel + " for barrage");
				}
				noBarrageWhy = "restoring Magic";
				return true; // keep the barrage plan; the restore lands next tick
			}
			noBarrageWhy = "Magic " + s.magicLevel + " < " + loadout.bloodLevel()
				+ (s.superSlot < 0 ? " and no super restore" : ", only " + brewsSinceRestore + " brews since the last restore");
			return false;
		}
		boolean magicWorn = loadout.magicWeapon != null && s.worn.contains(loadout.magicWeapon);
		if (magicWorn && !ensureAutocast(s))
		{
			noBarrageWhy = "setting autocast";
			return true; // keep the plan; the autocast is being set
		}
		boolean onMinion = false;
		for (Snap.Npc m : s.minionNpcs)
		{
			onMinion |= m.index == s.interactingIndex;
		}
		if (magicWorn && barrageClickTick > barrageSeenTick && (!onMinion || !Room.tile(s.me).equals(prevTile)))
		{
			barrageClickTick = s.tick; // walking to the clump / not on a minion: not a silent attack (0.3.1 false alarm)
		}
		else if (magicWorn && barrageClickTick > barrageSeenTick && s.tick - barrageClickTick >= 6)
		{
			barrageClickTick = s.tick; // count each silent attack once
			if (++barrageFails >= 2)
			{
				autocastBroken = true;
				tlog.line("WARN", "two attacks with " + loadout.magicWeapon + " and no " + loadout.bloodSpell + " cast: set it to autocast", s.tickStartMs);
				noBarrageWhy = "the barrage weapon isn't autocasting";
				return false;
			}
		}
		return true;
	}

	private void attack(Snap.Npc n, Snap s) throws InterruptedException
	{
		if (n == null)
		{
			return;
		}
		// one click per target: auto-retaliate-style combat keeps going on its own, and every extra
		// click drags the mouse away from the prayer tab (0.3.0). Re-click only if we're not on it
		// (switched target, stepped) or nothing has come out of the weapon for 12 ticks.
		boolean onIt = s.interactingIndex == n.index;
		if (s.shot || s.shotAnim > 0)
		{
			minionShotTick = s.tick; // 0.3.1 log: barrage casts (10092) weren't counted -> a re-click every 13 ticks
		}
		boolean stalled = onIt && s.tick - Math.max(lastAttackTick, minionShotTick) > 12;
		if ((onIt && !stalled) || s.tick - lastAttackTick < 3)
		{
			return;
		}
		lastAttackTick = s.tick;
		if (mageGear().stream().anyMatch(s.worn::contains) && barrageClickTick <= barrageSeenTick)
		{
			barrageClickTick = s.tick;
		}
		boolean ok = click(() -> input.attack(n.index));
		tlog.line("BOT", "attack " + n.name + (ok ? " sent" : " FAILED"), s.tickStartMs);
	}

	private java.util.List<String> mageGear()
	{
		return loadout.mageSwap;
	}

	private int autocastTick = -100;

	/** The magic weapon is on: is it autocasting the blood spell? If not, set it (blocks ~1 s, once). */
	private boolean ensureAutocast(Snap s)
	{
		net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells cur = net.runelite.client.plugins.microbot.Microbot.getClientThread()
			.runOnClientThreadOptional(net.runelite.client.plugins.microbot.util.magic.Rs2Magic::getCurrentAutoCastSpell).orElse(null);
		if (cur == loadout.bloodSpell)
		{
			return true;
		}
		if (s.tick - autocastTick < 15)
		{
			return true; // tried just now; the silent-attack check catches a failure
		}
		autocastTick = s.tick;
		boolean ok = false;
		try
		{
			ok = net.runelite.client.plugins.microbot.util.combat.Rs2Combat.setAutoCastSpell(loadout.bloodSpell, false);
		}
		catch (Exception e)
		{
			tlog.line("WARN", "autocast: " + e, s.tickStartMs);
		}
		tlog.line("BOT", "autocast " + loadout.bloodSpell + " on " + loadout.magicWeapon + (ok ? " set" : " FAILED"), s.tickStartMs);
		return false;
	}

	// ---- loadout: what the setup / bag gives us to work with

	Loadout loadout = Loadout.build(java.util.Collections.emptyList(), java.util.Collections.emptyList(), -1, 0, "none yet");

	void readLoadout(Snap s)
	{
		net.runelite.client.plugins.microbot.inventorysetups.InventorySetup setup = config.inventorySetup();
		Loadout l = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() -> capture.readLoadout(setup)).orElse(null);
		if (l != null)
		{
			loadout = l;
			tlog.line("LOADOUT", l.describe(), s == null ? 0 : s.tickStartMs);
		}
	}

	/** Runes for a spell, checked at most every 20 ticks (true if unknown). */
	private final java.util.Map<Object, int[]> runeCache = new java.util.HashMap<>();

	private boolean runesFor(Object spell, Snap s)
	{
		int[] c = runeCache.get(spell);
		if (c != null && s.tick - c[0] < 20)
		{
			return c[1] == 1;
		}
		boolean ok;
		try
		{
			ok = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
				spell instanceof net.runelite.client.plugins.microbot.util.magic.Spell
					? net.runelite.client.plugins.microbot.util.magic.Rs2Magic.hasRequiredRunes((net.runelite.client.plugins.microbot.util.magic.Spell) spell)
					: net.runelite.client.plugins.microbot.util.magic.Rs2Magic.quickCanCast((net.runelite.client.plugins.skillcalculator.skills.MagicAction) spell)).orElse(true);
		}
		catch (Exception e)
		{
			ok = true;
		}
		runeCache.put(spell, new int[]{s.tick, ok ? 1 : 0});
		return ok;
	}

	/** Put on any of these items that are in the bag. True if a click went out (or one is pending). */
	private boolean equip(java.util.Collection<String> names, Snap s) throws InterruptedException
	{
		if (s.tick - lastEquipTick < 2)
		{
			return false;
		}
		boolean any = false;
		for (String n : names)
		{
			int slot = s.slotOf(n);
			if (slot >= 0 && !s.worn.contains(n))
			{
				any = true;
				click(() -> input.wear(slot, s.invId[slot]));
				tlog.line("BOT", "wear " + n, s.tickStartMs);
			}
		}
		if (any)
		{
			lastEquipTick = s.tick;
		}
		return any;
	}

	/** Eat at or below {@code eatAt}%, brew/restore by the supply settings. True if something was clicked. */
	private boolean heal(Snap s, int eatAt) throws InterruptedException
	{
		if (s.tick - lastDrinkTick < DRINK_GAP || s.tick - lastEatTick < 2)
		{
			return false; // one consumable at a time (0.2.1: a ranging potion right after a restore didn't take)
		}
		// Graardor dead (or kill count): hard food first, from the bag, then off the floor; a brew only
		// when there's no food anywhere and HP is at or below the brew %. Never hard food while
		// Graardor is alive (it delays the attack and breaks the cycle).
		boolean bossUp = s.gAlive;
		int eatBelow = Math.max(eatAt, config.brewHp());
		if (!bossUp && s.hpPercent() <= eatBelow && s.foodSlot >= 0 && s.tick - lastEatTick >= 3)
		{
			lastEatTick = s.tick;
			boolean ok = click(() -> input.eat(s.foodSlot, s.foodId));
			tlog.line("BOT", "eat " + s.invName[s.foodSlot] + " at " + s.hpPercent() + "% " + (ok ? "sent" : "FAILED"), s.tickStartMs);
			return true;
		}
		Snap.Ground floorFood = bossUp || mode != Mode.LIVE || s.foodSlot >= 0 ? null : floorFood(s);
		if (floorFood != null && s.hpPercent() <= eatBelow
			&& (liveState != LiveState.MINIONS || s.hpPercent() <= config.brewHp()) && s.tick - lastTakeTick >= 3)
		{
			// (during the minions only when it's that or a brew: the walk breaks the clump)
			if (s.freeSlots <= 0)
			{
				if (makeRoomForFood(s, floorFood))
				{
					return true;
				}
				floorFood = null; // nothing we may put down: brew instead
			}
		}
		if (floorFood != null && s.freeSlots > 0 && s.hpPercent() <= eatBelow
			&& (liveState != LiveState.MINIONS || s.hpPercent() <= config.brewHp()) && s.tick - lastTakeTick >= 3)
		{
			lastTakeTick = s.tick;
			lootTries.merge("food@" + floorFood.id + "@" + floorFood.tile, 1, Integer::sum);
			Snap.Ground f = floorFood;
			boolean ok = click(() -> input.take(f.id, f.name, f.tile));
			tlog.line("BOT", "no food in the bag: take " + f.name + " off the floor at " + s.hpPercent() + "% " + (ok ? "sent" : "FAILED"), s.tickStartMs);
			return true;
		}
		// no food anywhere, but bones and Bones to Peaches: make some
		if (!bossUp && s.foodSlot < 0 && floorFood == null && s.hpPercent() <= eatBelow && b2pReady(s) && castB2P(s))
		{
			return true;
		}
		boolean foodLeft = s.foodSlot >= 0 || floorFood != null || (!bossUp && b2pReady(s));
		if (s.hpPercent() <= config.brewHp() && s.brewSlot >= 0 && (bossUp || !foodLeft))
		{
			sipBrew(s, liveState.name().toLowerCase());
			return true;
		}
		if (s.prayerPercent() <= config.restorePrayer() && !prayerLastsToAltar(s) && sipPrayer(s, liveState.name().toLowerCase()))
		{
			return true;
		}
		if (brewsSinceRestore >= BREWS_PER_RESTORE && s.superSlot >= 0)
		{
			sipSuper(s, brewsSinceRestore + " brews since the last restore");
			return true;
		}
		return false;
	}

	// ---- attack style: a ranged weapon that's 5-tick on its current style goes to Rapid (4-tick)

	private int styleTick = -100;

	/** True if it clicked Rapid this tick (the weapon check catches up next tick). */
	private boolean fixStyle(Snap s)
	{
		if (!s.styleFixable || s.tick - styleTick < 5)
		{
			return false;
		}
		styleTick = s.tick;
		boolean ok = false;
		try
		{
			net.runelite.client.plugins.microbot.util.tabs.Rs2Tab.switchToCombatOptionsTab();
			ok = net.runelite.client.plugins.microbot.util.combat.Rs2Combat.setAttackStyle(net.runelite.api.widgets.WidgetInfo.COMBAT_STYLE_TWO);
		}
		catch (Exception e)
		{
			tlog.line("WARN", "attack style: " + e, s.tickStartMs);
		}
		tlog.line("BOT", "attack style -> Rapid (" + s.weaponNote + ")" + (ok ? " sent" : " FAILED"), s.tickStartMs);
		status = "Switching to Rapid (4-tick)";
		return true;
	}

	// ---- camera: facing west, zoomed out, looking down (door top-left, altar right, lanes across the screen)

	/** Client yaw units (0-2047): 0 north, 512 west, 1024 south, 1536 east. */
	static final int YAW_WEST = 512;
	private int cameraTick = -100;

	/** Sets the camera before entering; true if it moved it this tick (the smooth turn blocks the fight thread briefly, outside only). */
	private boolean setCamera(Snap s)
	{
		if (!true || s.tick - cameraTick < 5)
		{
			return false;
		}
		int yaw = net.runelite.client.plugins.microbot.util.camera.Rs2Camera.getYaw();
		int zoom = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(
			net.runelite.client.plugins.microbot.util.camera.Rs2Camera::getZoom).orElse(0);
		int pitch = net.runelite.client.plugins.microbot.util.camera.Rs2Camera.getPitch();
		int dyaw = Math.abs(((yaw - YAW_WEST) % 2048 + 3072) % 2048 - 1024);
		boolean yawOk = dyaw <= 96, zoomOk = zoom > 0 && zoom <= config.cameraZoom() + 15, pitchOk = pitch >= 330;
		if (yawOk && zoomOk && pitchOk)
		{
			return false;
		}
		cameraTick = s.tick;
		tlog.line("BOT", "camera: yaw " + yaw + " -> " + YAW_WEST + ", zoom " + zoom + " -> " + config.cameraZoom() + ", pitch " + pitch + " -> 360", s.tickStartMs);
		if (!zoomOk)
		{
			net.runelite.client.plugins.microbot.util.camera.Rs2Camera.setZoom(config.cameraZoom());
		}
		if (!pitchOk)
		{
			net.runelite.client.plugins.microbot.util.camera.Rs2Camera.setPitch(360);
		}
		if (!yawOk)
		{
			net.runelite.client.plugins.microbot.util.camera.Rs2Camera.setYaw(YAW_WEST);
		}
		status = "Setting the camera (west, zoomed out)";
		return true;
	}

	// ---- the private-instance door dialogue

	private int dialogueTick = -100;

	/** Answers the door's dialogue (payment / confirm) after a private click; logs what it saw. */
	private boolean doorDialogue(Snap s)
	{
		if (!config.privateInstance() || s.tick - doorClickTick > 20 || s.tick - dialogueTick < 2)
		{
			return false;
		}
		try
		{
			java.util.List<String> opts = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
			{
				java.util.List<String> o = new java.util.ArrayList<>();
				if (net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue.hasSelectAnOption())
				{
					for (net.runelite.api.widgets.Widget w : net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue.getDialogueOptions())
					{
						o.add(w.getText());
					}
				}
				return o;
			}).orElse(java.util.Collections.emptyList());
			if (!opts.isEmpty())
			{
				dialogueTick = s.tick;
				tlog.line("DIALOG", "options: " + opts, s.tickStartMs);
				for (String want : new String[]{"yes", "pay", "create", "start", "private", "enter"})
				{
					for (String o : opts)
					{
						if (o != null && o.toLowerCase().contains(want))
						{
							boolean ok = net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue.keyPressForDialogueOption(o, true);
							tlog.line("BOT", "door dialogue: " + o + (ok ? " sent" : " FAILED"), s.tickStartMs);
							return true;
						}
					}
				}
				stop(s, "didn't recognise the door's dialogue " + opts + ": pick it yourself");
				return true;
			}
			boolean cont = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(
				net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue::hasContinue).orElse(false);
			if (cont)
			{
				dialogueTick = s.tick;
				String text = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(
					net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue::getDialogueText).orElse("");
				tlog.line("DIALOG", "text: " + text, s.tickStartMs);
				if (text != null && (text.toLowerCase().contains("don't have") || text.toLowerCase().contains("not enough")
					|| text.toLowerCase().contains("need to")))
				{
					stop(s, "the door says: " + text);
					return true;
				}
				net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue.clickContinue();
				return true;
			}
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}
		catch (Exception e)
		{
			tlog.line("WARN", "door dialogue: " + e, s.tickStartMs);
		}
		return false;
	}

	// ---- private instance: drops last ~90 minutes, so supplies can stay on the floor until needed

	static final long PRIVATE_DESPAWN_MS = 90 * 60_000L, PUBLIC_DESPAWN_MS = 3 * 60_000L;
	private final java.util.Map<String, Long> groundSeen = new java.util.HashMap<>();

	/** A consumable we'd rather keep on the floor in a private instance. */
	static boolean isSupply(Snap.Ground g)
	{
		String n = g.name == null ? "" : g.name;
		return g.food || n.startsWith("Saradomin brew(") || n.startsWith("Super restore(") || n.startsWith("Prayer potion(")
			|| n.startsWith("Sanfew serum(") || n.startsWith("Moonlight moth") || n.startsWith("Ranging potion(")
			|| n.startsWith("Stamina potion(") || n.startsWith("Super energy(") || n.startsWith("Energy potion(");
	}

	private static String kind(String name)
	{
		return name == null ? "" : name.replaceAll("\\(\\d\\)$", "").trim();
	}

	/** Remembers when each floor item was first seen (to know how long it has left). */
	private void trackGround(Snap s)
	{
		java.util.Set<String> now = new java.util.HashSet<>();
		long t = System.currentTimeMillis();
		for (Snap.Ground g : s.ground)
		{
			String k = g.id + "@" + g.tile;
			now.add(k);
			groundSeen.putIfAbsent(k, t);
		}
		groundSeen.keySet().retainAll(now);
	}

	/** Minutes before this item vanishes (private 90, public ~3, from when we first saw it). */
	private double minutesLeft(Snap.Ground g)
	{
		long seen = groundSeen.getOrDefault(g.id + "@" + g.tile, System.currentTimeMillis());
		long life = config.privateInstance() ? PRIVATE_DESPAWN_MS : PUBLIC_DESPAWN_MS;
		return (seen + life - System.currentTimeMillis()) / 60_000.0;
	}

	/** Do we need this supply off the floor now? (fewer than 2 of its kind in the bag, or it's about to vanish) */
	private boolean needFromFloor(Snap s, Snap.Ground g)
	{
		if (minutesLeft(g) < 5)
		{
			return true;
		}
		String k = kind(g.name);
		int have = 0;
		for (String n : s.invName)
		{
			if (n != null && kind(n).equals(k))
			{
				have++;
			}
		}
		if (g.food)
		{
			return s.foodSlot < 0;
		}
		return have < 2;
	}

	/** Private instance, between kills: pick up a floor supply we've run low on. */
	private boolean pickStash(Snap s) throws InterruptedException
	{
		if (!config.privateInstance() || s.tick - lastTakeTick < 3)
		{
			return false;
		}
		Snap.Ground best = null;
		for (Snap.Ground g : s.ground)
		{
			int r = rank(g.name, g.food);
			Integer dropped = droppedForRoom.get(g.name);
			boolean justDropped = dropped != null && s.tick - dropped < 200 && s.freeSlots < 3;
			// 0.5.0: dropped the ranging potion for a super restore, took the ranging potion back, ...
			if (isSupply(g) && !g.food && !justDropped && needFromFloor(s, g) && g.tile.distanceTo2D(s.me) <= 12
				&& lootTries.getOrDefault("stash@" + g.id + "@" + g.tile, 0) < 3 && (r >= 4 || s.freeSlots >= 2)
				&& (best == null || r > rank(best.name, best.food)))
			{
				best = g;
			}
		}
		if (best == null)
		{
			return false;
		}
		if (s.freeSlots <= 0)
		{
			return makeRoom(s, best);
		}
		Snap.Ground g = best;
		lastTakeTick = s.tick;
		lootTries.merge("stash@" + g.id + "@" + g.tile, 1, Integer::sum);
		boolean ok = click(() -> input.take(g.id, g.name, g.tile));
		tlog.line("BOT", "from the floor stash: take " + g.name + (ok ? " sent" : " FAILED"), s.tickStartMs);
		status = "Taking " + g.name + " from the floor";
		return true;
	}

	/** True if a floor supply would cover what we're out of (private instance). */
	private boolean stashCovers(Snap s)
	{
		if (!config.privateInstance())
		{
			return false;
		}
		for (Snap.Ground g : s.ground)
		{
			if (isSupply(g) && !g.food && g.tile.distanceTo2D(s.me) <= 12)
			{
				return true;
			}
		}
		return false;
	}

	// ---- before leaving on purpose (out of supplies / kill limit): sweep the valuables up first

	private int sweepStart = -1;

	/** True while sweeping; false once there's nothing more worth taking (or no time). */
	private boolean sweep(Snap s, int spawnIn) throws InterruptedException
	{
		if (sweepStart < 0)
		{
			sweepStart = s.tick;
		}
		if (s.tick - sweepStart > 60 || (spawnIn >= 0 && spawnIn < 8))
		{
			return false; // out of time: leave with what we have
		}
		if (s.tick - lastTakeTick < 3 || s.tick - lastEatTick < 2)
		{
			return true; // the last pick-up is still going
		}
		Snap.Ground best = null;
		for (Snap.Ground g : s.ground)
		{
			if (g.value >= config.lootValue() && g.tile.distanceTo2D(s.me) <= 12 && lootTries.getOrDefault("sweep@" + g.id + "@" + g.tile, 0) < 3
				&& (best == null || g.value > best.value))
			{
				best = g;
			}
		}
		if (best == null)
		{
			return false;
		}
		boolean fits = s.freeSlots > 0 || (best.stackable && s.holds(best.id));
		if (!fits)
		{
			lootTries.merge("sweep@" + best.id + "@" + best.tile, 1, Integer::sum);
			return makeRoom(s, best) || sweep(s, spawnIn);
		}
		Snap.Ground g = best;
		lastTakeTick = s.tick;
		lootTries.merge("sweep@" + g.id + "@" + g.tile, 1, Integer::sum);
		boolean ok = click(() -> input.take(g.id, g.name, g.tile));
		tlog.line("BOT", "before leaving: take " + g.name + " (" + g.value + " gp)" + (ok ? " sent" : " FAILED"), s.tickStartMs);
		status = "Sweeping up the loot before leaving";
		return true;
	}

	// ---- big drops: picked up straight away (minions or not), making room if the bag is full

	private final java.util.Map<String, Integer> grabTries = new java.util.HashMap<>();
	private int grabTick = -100;

	/** True if this tick went into a big drop (making room or taking it). */
	private boolean grabValuable(Snap s) throws InterruptedException
	{
		int min = config.grabValue();
		if (min <= 0 || s.tick - grabTick < 3 || s.tick - lastEatTick < 2 || s.tick - lastDrinkTick < 2)
		{
			return false;
		}
		Snap.Ground best = null;
		for (Snap.Ground g : s.ground)
		{
			if (g.value >= min && g.tile.distanceTo2D(s.me) <= 12 && grabTries.getOrDefault(g.id + "@" + g.tile, 0) < 4
				&& (best == null || g.value > best.value))
			{
				best = g;
			}
		}
		if (best == null)
		{
			return false;
		}
		Snap.Ground g = best;
		boolean fits = s.freeSlots > 0 || (g.stackable && s.holds(g.id));
		grabTick = s.tick;
		if (!fits)
		{
			if (makeRoom(s, g))
			{
				return true;
			}
			grabTries.merge(g.id + "@" + g.tile, 1, Integer::sum);
			tlog.line("WARN", "big drop " + g.name + " (" + g.value + " gp) but nothing in the bag I'm allowed to drop or eat", s.tickStartMs);
			return false;
		}
		grabTries.merge(g.id + "@" + g.tile, 1, Integer::sum);
		boolean ok = click(() -> input.take(g.id, g.name, g.tile));
		lastAttackTick = -100; // picking it up stops the attack: re-attack after
		tlog.line("BOT", "big drop: take " + g.name + " x" + g.qty + " (" + g.value + " gp) " + (ok ? "sent" : "FAILED"), s.tickStartMs);
		status = "Grabbing " + g.name;
		return true;
	}

	/**
	 * One slot for a big drop: eat food first, then drop (least useful first) empty vials / jars,
	 * a ranging potion, a stamina / energy potion, a spare prayer potion. Never brews, super
	 * restores, the barrage gear or the panic teleport.
	 */
	/** How much a supply matters (higher = keep). 0 = not a supply. */
	static int rank(String name, boolean food)
	{
		String n = name == null ? "" : name;
		if (n.startsWith("Saradomin brew("))
		{
			return 6;
		}
		if (n.startsWith("Super restore(") || n.startsWith("Sanfew serum(") || n.startsWith("Blighted super restore("))
		{
			return 5;
		}
		if (n.startsWith("Prayer potion(") || n.startsWith("Moonlight moth"))
		{
			return 4;
		}
		if (food)
		{
			return 3;
		}
		if (n.startsWith("Stamina potion(") || n.startsWith("Super energy(") || n.startsWith("Energy potion("))
		{
			return 2;
		}
		if (n.startsWith("Ranging potion(") || n.startsWith("Divine ranging potion(") || n.startsWith("Bastion potion(") || n.startsWith("Divine bastion potion("))
		{
			return 1;
		}
		return 0;
	}

	/** Never dropped to make room: gear we swap to, the teleport, runes, coins, the pouch. */
	private boolean keep(Snap s, int slot)
	{
		String n = s.invName[slot];
		if (n == null)
		{
			return true;
		}
		String low = n.toLowerCase();
		String tele = config.panicTeleport().trim().toLowerCase();
		return rangeGear.contains(n) || mageGear().contains(n) || n.equals("Toxic blowpipe") || n.equals(loadout.healSpecWeapon) || n.equals("Rune pouch")
			|| low.startsWith("book of the dead") || low.startsWith("bones to peaches")
			|| n.equals("Coins") || low.endsWith(" rune") || (!tele.isEmpty() && low.startsWith(tele));
	}

	private int lastRoomTick = -100;
	private final java.util.Map<String, Integer> droppedForRoom = new java.util.HashMap<>();

	/**
	 * One slot for {@code forItem}: never gives up anything worth more to us than it. Supplies go
	 * by rank (brew > super restore > prayer > food > stamina > ranging); valuable drops outrank all
	 * supplies but the brews and super restores. In a private instance (drops last 90 minutes) it may
	 * also put down the cheapest piece of loot, which the sweep picks up again before leaving.
	 */
	private boolean makeRoom(Snap s, Snap.Ground forItem) throws InterruptedException
	{
		if (s.tick - lastRoomTick < 3)
		{
			return true; // the last drop / eat is still going through
		}
		int forRank = isSupply(forItem) ? rank(forItem.name, forItem.food) : 5;
		if (s.foodSlot >= 0 && 3 < forRank && s.tick - lastEatTick >= 3)
		{
			lastEatTick = s.tick;
			lastRoomTick = s.tick;
			String food = s.invName[s.foodSlot];
			boolean ok = click(() -> input.eat(s.foodSlot, s.foodId));
			tlog.line("BOT", "making room for " + forItem.name + ": eat " + food + (ok ? " sent" : " FAILED"), s.tickStartMs);
			return true;
		}
		int slot = -1;
		for (String junk : new String[]{"Vial", "Butterfly jar", "Jug", "Bowl", "Pie dish"})
		{
			slot = slot >= 0 ? slot : s.slotOf(junk);
		}
		// the least important supply below the item's rank (a prayer potion only with 3+ restores)
		for (int r = 1; slot < 0 && r < forRank; r++)
		{
			for (int i = 0; i < 28 && slot < 0; i++)
			{
				if (s.invName[i] != null && !keep(s, i) && rank(s.invName[i], s.invFood[i]) == r && !(r == 4 && s.restores < 3))
				{
					slot = i;
				}
			}
		}
		// private instance: the cheapest non-supply loot worth less than the item
		if (slot < 0 && config.privateInstance())
		{
			long cheapest = Long.MAX_VALUE;
			for (int i = 0; i < 28; i++)
			{
				if (s.invName[i] != null && !keep(s, i) && rank(s.invName[i], false) == 0 && !s.invStack[i]
					&& s.invValue[i] < Math.max(forItem.value, 1) && s.invValue[i] < cheapest && !s.invFood[i])
				{
					cheapest = s.invValue[i];
					slot = i;
				}
			}
		}
		if (slot < 0)
		{
			return false;
		}
		int sl = slot, id = s.invId[slot];
		String name = s.invName[slot];
		lastRoomTick = s.tick;
		droppedForRoom.put(name, s.tick);
		if (!config.privateInstance() && rank(name, s.invFood[sl]) > 0)
		{
			toPickUp.put(id, s.tick);
		}
		boolean ok = click(() -> input.use(sl, id, "Drop"));
		tlog.line("BOT", "making room for " + forItem.name + " (" + forItem.value + " gp): drop " + name + (ok ? " sent" : " FAILED"), s.tickStartMs);
		return true;
	}

	/**
	 * A slot for food off the floor when healing: anything but the brews, super restores and the
	 * gear/teleport/runes may go down (least useful first), and comes back up once we've eaten
	 * (in a private instance the stash / sweep does that).
	 */
	private boolean makeRoomForFood(Snap s, Snap.Ground food) throws InterruptedException
	{
		if (s.tick - lastRoomTick < 3)
		{
			return true;
		}
		int slot = -1;
		for (String junk : new String[]{"Vial", "Butterfly jar", "Jug", "Bowl", "Pie dish"})
		{
			slot = slot >= 0 ? slot : s.slotOf(junk);
		}
		for (int r : new int[]{1, 2})
		{
			for (int i = 0; i < 28 && slot < 0; i++)
			{
				if (s.invName[i] != null && !keep(s, i) && rank(s.invName[i], s.invFood[i]) == r)
				{
					slot = i;
				}
			}
		}
		if (slot < 0)
		{
			long cheapest = Long.MAX_VALUE;
			for (int i = 0; i < 28; i++)
			{
				if (s.invName[i] != null && !keep(s, i) && rank(s.invName[i], s.invFood[i]) == 0 && !s.invStack[i] && s.invValue[i] < cheapest)
				{
					cheapest = s.invValue[i];
					slot = i;
				}
			}
		}
		for (int i = 0; i < 28 && slot < 0; i++)
		{
			if (s.invName[i] != null && !keep(s, i) && rank(s.invName[i], s.invFood[i]) == 4)
			{
				slot = i;
			}
		}
		if (slot < 0)
		{
			return false;
		}
		int sl = slot, id = s.invId[slot];
		String name = s.invName[slot];
		lastRoomTick = s.tick;
		droppedForRoom.put(name, s.tick);
		if (!config.privateInstance())
		{
			toPickUp.put(id, s.tick); // public: it vanishes in ~3 minutes, so take it back after eating
		}
		boolean ok = click(() -> input.use(sl, id, "Drop"));
		tlog.line("BOT", "bag full, healing at " + s.hpPercent() + "%: drop " + name + " for " + food.name + " off the floor" + (ok ? " sent" : " FAILED"), s.tickStartMs);
		return true;
	}

	/** Items put down to make room (item id -> tick), to pick up again (public rooms). */
	private final java.util.Map<Integer, Integer> toPickUp = new java.util.HashMap<>();

	/** Picks up what we put down to make room, once there's space again and we're not hurt. */
	private boolean pickBackUp(Snap s) throws InterruptedException
	{
		if (toPickUp.isEmpty() || s.freeSlots <= 0 || s.tick - lastTakeTick < 3 || s.hpPercent() <= config.brewHp())
		{
			return false;
		}
		toPickUp.values().removeIf(t -> s.tick - t > 250);
		Snap.Ground best = null;
		for (Snap.Ground g : s.ground)
		{
			if (toPickUp.containsKey(g.id) && g.tile.distanceTo2D(s.me) <= 12 && lootTries.getOrDefault("back@" + g.id + "@" + g.tile, 0) < 3
				&& (best == null || g.tile.distanceTo2D(s.me) < best.tile.distanceTo2D(s.me)))
			{
				best = g;
			}
		}
		if (best == null)
		{
			return false;
		}
		Snap.Ground g = best;
		lastTakeTick = s.tick;
		lootTries.merge("back@" + g.id + "@" + g.tile, 1, Integer::sum);
		toPickUp.remove(g.id);
		boolean ok = click(() -> input.take(g.id, g.name, g.tile));
		tlog.line("BOT", "pick back up " + g.name + (ok ? " sent" : " FAILED"), s.tickStartMs);
		return true;
	}

	// ---- spells from the loadout: Bones to Peaches, High Alchemy, thralls

	private int bonesHeld(Snap s)
	{
		int n = 0;
		for (String x : s.invName)
		{
			if ("Bones".equals(x) || "Big bones".equals(x))
			{
				n++;
			}
		}
		return n;
	}

	private int spellTick = -100;

	/** Bones in the bag and a way to cast Bones to Peaches (tab, or the spell with runes). */
	private boolean b2pReady(Snap s)
	{
		if (!true || !loadout.b2p() || bonesHeld(s) == 0)
		{
			return false;
		}
		return s.slotOf("Bones to peaches") >= 0 || (loadout.b2pSpell && runesFor(net.runelite.client.plugins.skillcalculator.skills.MagicAction.BONES_TO_PEACHES, s));
	}

	private boolean castB2P(Snap s) throws InterruptedException
	{
		if (s.tick - spellTick < 3)
		{
			return true;
		}
		spellTick = s.tick;
		int tab = s.slotOf("Bones to peaches");
		boolean ok;
		if (tab >= 0)
		{
			int id = s.invId[tab];
			ok = click(() -> input.use(tab, id, "Break"));
		}
		else
		{
			ok = net.runelite.client.plugins.microbot.util.magic.Rs2Magic.cast(net.runelite.client.plugins.skillcalculator.skills.MagicAction.BONES_TO_PEACHES);
		}
		tlog.line("BOT", "no food: Bones to Peaches (" + bonesHeld(s) + " bones, " + (tab >= 0 ? "tab" : "spell") + ")" + (ok ? " sent" : " FAILED"), s.tickStartMs);
		return true;
	}

	/** Between kills with a nearly full bag: alch the loot that's worth more alched (standard spellbook). */
	private boolean alchLoot(Snap s)
	{
		if (!true || !loadout.alchSpell || s.freeSlots > 2 || s.tick - spellTick < 5
			|| !runesFor(net.runelite.client.plugins.skillcalculator.skills.MagicAction.HIGH_LEVEL_ALCHEMY, s))
		{
			return false;
		}
		int best = -1;
		long bestHa = 0;
		for (int i = 0; i < 28; i++)
		{
			if (s.invName[i] == null || keep(s, i) || rank(s.invName[i], s.invFood[i]) > 0 || s.invName[i].startsWith("Bones"))
			{
				continue;
			}
			int id = s.invId[i];
			long ha = net.runelite.client.plugins.microbot.Microbot.getClientThread()
				.runOnClientThreadOptional(() -> (long) client.getItemDefinition(id).getHaPrice()).orElse(0L);
			int qty = s.invStack[i] ? 1 : 1;
			if (ha * qty >= s.invValue[i] * 0.9 && ha > bestHa && ha >= 1000)
			{
				best = i;
				bestHa = ha;
			}
		}
		if (best < 0)
		{
			return false;
		}
		spellTick = s.tick;
		String name = s.invName[best];
		try
		{
			net.runelite.client.plugins.microbot.util.magic.Rs2Magic.alch(name);
			tlog.line("BOT", "High Alchemy: " + name + " (" + bestHa + " gp)", s.tickStartMs);
		}
		catch (Exception e)
		{
			tlog.line("WARN", "alch " + name + ": " + e, s.tickStartMs);
		}
		return true;
	}

	private int thrallTick = -100;

	/** Arceuus: a ghost thrall up for the kill (cast just before the spawn and at the minions). */
	private boolean thrall(Snap s)
	{
		if (!true || loadout.thrall == null || s.tick - thrallTick < 17 || !runesFor(loadout.thrall, s))
		{
			return false;
		}
		boolean active = net.runelite.client.plugins.microbot.Microbot.getClientThread()
			.runOnClientThreadOptional(net.runelite.client.plugins.microbot.util.magic.Rs2Magic::isThrallActive).orElse(true);
		if (active)
		{
			return false;
		}
		thrallTick = s.tick;
		boolean ok = net.runelite.client.plugins.microbot.util.magic.Rs2Magic.cast(loadout.thrall);
		tlog.line("BOT", "thrall: " + loadout.thrall + (ok ? " cast" : " FAILED"), s.tickStartMs);
		return true;
	}

	/** Nearest food on the floor within 10 tiles that fits in the bag and hasn't failed 3 times. */
	private Snap.Ground floorFood(Snap s)
	{
		Snap.Ground best = null;
		int bestD = 11;
		for (Snap.Ground g : s.ground)
		{
			int d = g.tile.distanceTo2D(s.me);
			if (g.food && d < bestD && lootTries.getOrDefault("food@" + g.id + "@" + g.tile, 0) < 3)
			{
				best = g;
				bestD = d;
			}
		}
		return best;
	}

	// ---- loot

	private void loot(Snap s) throws InterruptedException
	{
		if (heal(s, config.brewHp()))
		{
			return;
		}
		if (equip(rangeGear, s))
		{
			return; // bow back on as soon as the minions are dead (0.2.0: respawn came with the spear on)
		}
		turnPrayersOff(s);
		int spawnIn = spawnIn(s);
		if (s.tick == lootStart || lootSeen != lootStart)
		{
			lootSeen = lootStart;
			lootTries.clear();
		}
		Snap.Ground pick = null;
		Snap.Ground noRoom = null;
		int pickD = Integer.MAX_VALUE;
		java.util.List<String> always = new java.util.ArrayList<>();
		for (String x : config.lootAlways().split(","))
		{
			if (!x.trim().isEmpty())
			{
				always.add(x.trim().toLowerCase());
			}
		}
		for (Snap.Ground g : s.ground)
		{
			String name = g.name == null ? "" : g.name.toLowerCase();
			boolean bonesForPeaches = (name.equals("Bones") || name.equals("Big bones")) && true && loadout.b2p()
				&& s.foodSlot < 0 && s.freeSlots > 3 && bonesHeld(s) < 6;
			boolean wanted = g.value >= config.lootValue() || always.stream().anyMatch(name::startsWith)
				|| (g.food && config.lootFood() && s.hpPercent() < 90) || bonesForPeaches;
			if (!wanted)
			{
				continue;
			}
			if (bonesForPeaches)
			{
				int d = g.tile.distanceTo2D(s.me);
				if (d < pickD)
				{
					pick = g;
					pickD = d;
				}
				continue; // food for later: skip the private-instance rules below
			}
			if (config.privateInstance() && isSupply(g) && !needFromFloor(s, g) && !(g.food && s.hpPercent() < 90))
			{
				continue; // private: it'll still be there in 90 minutes; take it when we run low
			}
			if (config.privateInstance() && !isSupply(g) && !(g.stackable && s.holds(g.id)) && g.value < config.grabValue()
				&& minutesLeft(g) > 10)
			{
				continue; // private: loot waits on the floor (the bag stays free for supplies); swept up before leaving
			}
			// 0.3.1 log: a Prayer potion(4) with a full bag was clicked 12 times (we held other
			// prayer potions, so "already in the bag" passed; only stackables fit a full bag)
			boolean fits = s.freeSlots > 0 || (g.stackable && s.holds(g.id));
			if (!fits)
			{
				if (!g.food && g.value >= config.lootValue() && (noRoom == null || g.value > noRoom.value))
				{
					noRoom = g;
				}
				continue;
			}
			if (lootTries.getOrDefault(g.id + "@" + g.tile, 0) >= 3)
			{
				continue; // three tries and it's still there: leave it
			}
			int d = g.tile.distanceTo(s.me);
			if (d < pickD)
			{
				pickD = d;
				pick = g;
			}
		}
		if (grabValuable(s))
		{
			return; // big drops first, making room if needed
		}
		if (pickBackUp(s))
		{
			return; // what we put down to make room
		}
		// full bag and a valuable drop: eat a piece of food to make room (once per item)
		if (pick == null && noRoom != null && !config.privateInstance() && s.foodSlot >= 0 && s.tick - lastEatTick >= 3
			&& lootTries.getOrDefault("room@" + noRoom.id + "@" + noRoom.tile, 0) < 1
			&& s.tick - lootStart <= 50 && (spawnIn < 0 || spawnIn >= lootCutoff(s)))
		{
			lootTries.merge("room@" + noRoom.id + "@" + noRoom.tile, 1, Integer::sum);
			lastEatTick = s.tick;
			String food = s.invName[s.foodSlot];
			boolean ok = click(() -> input.eat(s.foodSlot, s.foodId));
			tlog.line("BOT", "bag full: eat " + food + " to make room for " + noRoom.name + " (" + noRoom.value + " gp) " + (ok ? "sent" : "FAILED"), s.tickStartMs);
			return;
		}
		if (pick == null || s.tick - lootStart > 50 || (spawnIn >= 0 && spawnIn < lootCutoff(s)))
		{
			if (pick == null && noRoom != null)
			{
				tlog.line("BOT", "bag full: leaving " + noRoom.name + " (" + noRoom.value + " gp)", s.tickStartMs);
			}
			setLive(LiveState.RESTOCK, s, pick == null ? "nothing (more) to loot" : "loot timeout");
			return;
		}
		String key = pick.id + "@" + pick.tile;
		if (key.equals(lastTakeKey) && s.tick - lastTakeTick < 4)
		{
			return;
		}
		lastTakeKey = key;
		lastTakeTick = s.tick;
		lootTries.merge(key, 1, Integer::sum);
		Snap.Ground g = pick;
		boolean ok = click(() -> input.take(g.id, g.name, g.tile));
		tlog.line("BOT", "take " + g.name + " x" + g.qty + " (" + g.value + " gp) " + (ok ? "sent" : "FAILED"), s.tickStartMs);
		status = "Live: looting " + g.name;
	}

	/**
	 * Ticks before the respawn that looting must stop: the run to the start tile (2 tiles a tick, 1
	 * without run) + 6 to settle. 0.3.1 kill 10: loot ended 5 ticks before the spawn, we reached
	 * Shoot-Altar a tick late and he hit 53 on the first leg.
	 */
	private int lootCutoff(Snap s)
	{
		Lane lane = config.laterLane() == GraardorConfig.LaneChoice.WEST ? Lane.WEST : Lane.MIDDLE;
		Tile start = lane == Lane.WEST ? Lane.WEST.southEnd : Lane.MIDDLE.southEnd;
		Tile me = Room.tile(s.me);
		int d = Math.max(Math.abs(me.x - start.x), Math.abs(me.y - start.y));
		return (s.runOn ? (d + 1) / 2 : d) + 6;
	}

	// ---- restock + wait for the respawn

	private int spawnIn(Snap s)
	{
		return s.gDeathTick < 0 ? -1 : s.gDeathTick + RESPAWN_TICKS - s.tick;
	}

	private void restock(Snap s) throws InterruptedException
	{
		Lane lane = config.laterLane() == GraardorConfig.LaneChoice.WEST ? Lane.WEST : Lane.MIDDLE;
		if (s.gAlive)
		{
			ctl = new CycleController(config.maxRecoveries(), RECOVER_HIT_TIMEOUT);
			lastPhase = Phase.IDLE;
			Tile startTile = lane == Lane.WEST ? Lane.WEST.northEnd : Lane.MIDDLE.southEnd;
			Tile me = Room.tile(s.me);
			if (Math.max(Math.abs(me.x - startTile.x), Math.abs(me.y - startTile.y)) > 2 && s.gDist >= 0 && s.gDist <= 6)
			{
				// 0.5.4 death: walked past him to the start tile with prayers off; treat it as a desync instead
				setLive(LiveState.CYCLE, s, "Graardor spawned next to us (" + s.gDist + " tiles), not on the start tile: recovering");
				Decision d = ctl.resumeWithRecovery(nearestLane(s), obs(s), "spawned before we reached the start tile");
				execute(d, s);
				return;
			}
			ctl.start(lane, startTile);
			setLive(LiveState.CYCLE, s, "Graardor spawned");
			runCycle(s, false);
			return;
		}
		if (!s.minionNpcs.isEmpty() && s.gIndex < 0 && spawnIn(s) < 0)
		{
			setLive(LiveState.MINIONS, s, "minions without Graardor");
			return;
		}
		int spawnIn = spawnIn(s);
		boolean soon = spawnIn >= 0 && spawnIn <= 3;
		if (equip(rangeGear, s))
		{
			return;
		}
		if (!soon)
		{
			turnPrayersOff(s);
			if (altar(s, spawnIn))
			{
				return;
			}
			if (spawnIn >= 4 && spawnIn <= 8 && thrall(s))
			{
				return; // thrall up just before he spawns
			}
			if (spawnIn > 20 && setCamera(s))
			{
				return;
			}
			if (fixStyle(s))
			{
				return;
			}
			if (spawnIn > 15 && alchLoot(s))
			{
				return;
			}
			if (ensureRun(s) || topUpRun(s))
			{
				return;
			}
			if (heal(s, config.restockHp()))
			{
				return;
			}
			if (s.prayerPercent() <= config.restockPrayer() && !altarBeforeSpawn(spawnIn)
				&& s.tick - lastDrinkTick >= DRINK_GAP && s.tick - lastEatTick >= 2 && sipPrayer(s, "restock"))
			{
				return;
			}
			if (s.rangedBoost < config.rangeBoost() && s.rangePotSlot >= 0 && s.tick - lastPotTick > 8 && (spawnIn < 0 || spawnIn < 40)
				&& s.tick - lastDrinkTick >= DRINK_GAP && s.tick - lastEatTick >= 2)
			{
				lastPotTick = s.tick;
				lastDrinkTick = s.tick;
				click(() -> input.drink(s.rangePotSlot, s.rangePotId));
				tlog.line("BOT", "restock: ranging potion (boost " + s.rangedBoost + ")", s.tickStartMs);
				return;
			}
			if (equip(rangeGear, s))
			{
				return;
			}
			if (pickStash(s) || pickBackUp(s))
			{
				return;
			}
			String out = outOfSupplies(s);
			if (out != null && stashCovers(s))
			{
				out = null; // it's on the floor: pickStash takes it next tick
			}
			boolean limit = false;
			if (out == null && 0 > 0 && kills >= 0)
			{
				out = kills + " kills done";
				limit = true;
			}
			if (out != null)
			{
				if (sweep(s, spawnIn))
				{
					return;
				}
				if (limit || !startTrip(s, out))
				{
					stop(s, out);
				}
				return;
			}
			sweepStart = -1;
		}
		Tile start = lane == Lane.WEST ? Lane.WEST.southEnd : Lane.MIDDLE.southEnd;
		if (!start.equals(Room.tile(s.me)))
		{
			walkDebounced(start, s);
		}
		else if (soon)
		{
			prayUp(s);
		}
		status = "Live: waiting for the respawn" + (spawnIn >= 0 ? " in " + spawnIn + " ticks" : "");
	}

	// ---- minions: if the altar's up and our prayer lasts until they're dead, skip the pot and pray there after

	private int minionStartTick = -1, minionStartHp = -1, minionStartPrayer;
	private boolean altarDeferLogged;

	/**
	 * True when it's safe to leave a prayer sip for the altar: the altar's ready (or will be by the time
	 * the minions die), and at the prayer drain and minion damage rates seen so far this phase the prayer
	 * outlasts them with a margin. Never below 5 points; never outside the minion phase.
	 */
	private boolean prayerLastsToAltar(Snap s)
	{
		if (liveState != LiveState.MINIONS || !true || s.prayer <= 5 || minionStartTick < 0 || s.minionNpcs.isEmpty())
		{
			return false;
		}
		int left = minionHpLeft(s);
		if (minionStartHp < 0)
		{
			minionStartHp = left;
		}
		int elapsed = Math.max(1, s.tick - minionStartTick);
		// damage per tick so far (at least a cautious 1.2 until there's data), prayer drain per tick (at least 1 per 3)
		double dps = elapsed >= 10 ? Math.max(0.5, (minionStartHp - left) / (double) elapsed) : 1.2;
		double drain = Math.max(1 / 3.0, (minionStartPrayer - s.prayer) / (double) elapsed);
		double ticksToKill = left / dps;
		double ticksOfPrayer = s.prayer / drain;
		long altarWaitTicks = Math.max(0, altarReadyMs - System.currentTimeMillis()) / 600;
		boolean altarInTime = altarWaitTicks <= ticksToKill + 10;
		boolean lasts = ticksOfPrayer > ticksToKill * 1.3 + 8;
		if (altarInTime && lasts && !altarDeferLogged)
		{
			altarDeferLogged = true;
			tlog.line("BOT", String.format("prayer %d (%.1f/tick) lasts ~%.0f ticks, minions %d HP need ~%.0f: no sip, altar after",
				s.prayer, drain, ticksOfPrayer, left, ticksToKill), s.tickStartMs);
		}
		return altarInTime && lasts;
	}

	// ---- the Bandos altar: a full prayer recharge once every 10 minutes, worth more than any sip

	/** Static: survives a plugin restart in the same client. 0 = unknown (try it). */
	private static volatile long altarReadyMs;
	private int altarClickTick = -100, altarLastClick = -100, altarTries;
	private boolean altarPending;

	private boolean altarBeforeSpawn(int spawnIn)
	{
		if (!true)
		{
			return false;
		}
		long waitTicks = Math.max(0, altarReadyMs - System.currentTimeMillis()) / 600;
		return spawnIn < 0 || waitTicks < spawnIn - 40; // it comes up in time to walk there and back
	}

	/** True while we're busy with the altar (clicked, walking, praying). */
	private boolean altar(Snap s, int spawnIn) throws InterruptedException
	{
		if (!true)
		{
			return false;
		}
		long now = System.currentTimeMillis();
		if (altarPending)
		{
			if (s.prayer >= s.maxPrayer)
			{
				altarPending = false;
				altarReadyMs = now + 10 * 60_000L;
				tlog.line("BOT", "altar: prayer recharged, next at +10 min", s.tickStartMs);
				return false;
			}
			if (s.tick - altarClickTick > 25)
			{
				altarPending = false;
				altarReadyMs = now + 2 * 60_000L;
				tlog.line("WARN", "altar: no recharge 25 ticks after the click, assuming it's on cooldown (retry in 2 min)", s.tickStartMs);
				return false;
			}
			if (s.tick - altarLastClick > 10 && Room.tile(s.me).equals(prevTile) && altarTries < 1)
			{
				altarTries++;
				altarLastClick = s.tick;
				String sent = clickRedX(config.altarName(), Lane.MIDDLE.northEnd);
				tlog.line("BOT", "altar: standing still, click again: " + sent, s.tickStartMs);
			}
			status = "Live: praying at the altar";
			return true;
		}
		if (s.prayerPercent() > config.altarBelow() || now < altarReadyMs || (spawnIn >= 0 && spawnIn < 35))
		{
			return false;
		}
		altarPending = true;
		altarTries = 0;
		altarClickTick = s.tick;
		altarLastClick = s.tick;
		lastWalkTo = null;
		String sent = clickRedX(config.altarName(), Lane.MIDDLE.northEnd);
		tlog.line("BOT", "altar: pray at " + s.prayerPercent() + "% prayer (respawn in " + spawnIn + "): " + (sent == null ? "altar not found / off screen" : sent), s.tickStartMs);
		if (sent == null)
		{
			altarPending = false;
			altarReadyMs = now + 60_000L;
			return false;
		}
		status = "Live: praying at the altar";
		return true;
	}

	// ---- run: the whole method is 2 tiles a tick (0.3.1 kill 16: energy ran out mid-kill, the legs
	// took 1 tile a tick, the shots came late and Graardor hit)

	private int runClickTick = -100;
	private boolean runWarned;

	/** Run back on if it's off. True if a click went out. */
	private boolean ensureRun(Snap s) throws InterruptedException
	{
		if (s.runOn || s.runEnergy < 3 || s.tick - runClickTick < 4 || !inBudget(s))
		{
			return false;
		}
		runClickTick = s.tick;
		boolean ok = click(() -> input.runOrb());
		tlog.line("BOT", "run on (energy " + s.runEnergy + "%)" + (ok ? " sent" : " FAILED"), s.tickStartMs);
		return true;
	}

	/** Between kills: top the run energy up with a stamina / energy potion. True if a sip went out. */
	private boolean topUpRun(Snap s) throws InterruptedException
	{
		if (s.runEnergy > config.staminaAt() || s.tick - lastDrinkTick < DRINK_GAP || s.tick - lastEatTick < 2)
		{
			return false;
		}
		if (s.staminaSlot < 0)
		{
			if (!runWarned && s.runEnergy < 30)
			{
				runWarned = true;
				tlog.line("WARN", "run energy " + s.runEnergy + "% and no stamina / energy potion: the legs need 2 tiles a tick", s.tickStartMs);
			}
			return false;
		}
		lastDrinkTick = s.tick;
		String name = s.invName[s.staminaSlot];
		boolean ok = click(() -> input.drink(s.staminaSlot, s.staminaId));
		tlog.line("BOT", name + " at " + s.runEnergy + "% run" + (ok ? " sent" : " FAILED"), s.tickStartMs);
		return true;
	}

	private int quickClickTick = -100;
	private boolean quickWarned;

	/**
	 * Protect from Missiles + the offensive prayer. One click on the quick-prayer orb when the quick
	 * prayers are exactly that (checked every tick from the varbits), else the prayers one by one.
	 */
	private void prayUp(Snap s) throws InterruptedException
	{
		if (s.protRange && (s.offense == null || s.offenseOn))
		{
			return;
		}
		if (config.useQuickPrayers() && !s.quickSet && !quickWarned)
		{
			quickWarned = true;
			tlog.line("WARN", "quick prayers aren't Protect from Missiles + " + s.offense + ": switching prayers one by one", s.tickStartMs);
		}
		if (config.useQuickPrayers() && s.quickSet && !s.quickOn)
		{
			if (s.tick - quickClickTick < 2 || !inBudget(s))
			{
				return; // a second click before the first shows would turn them off again
			}
			quickClickTick = s.tick;
			boolean ok = click(() -> input.quickPrayers());
			tlog.line("BOT", "quick prayers on" + (ok ? " sent" : " FAILED"), s.tickStartMs);
			return;
		}
		prayerOn(Rs2PrayerEnum.PROTECT_RANGE, s.protRange, s);
		if (s.offense != null)
		{
			prayerOn(s.offense, s.offenseOn, s);
		}
	}

	private void turnPrayersOff(Snap s) throws InterruptedException
	{
		if (config.useQuickPrayers() && s.quickOn)
		{
			if (s.tick - quickClickTick >= 2 && inBudget(s))
			{
				quickClickTick = s.tick;
				boolean ok = click(() -> input.quickPrayers());
				tlog.line("BOT", "quick prayers off" + (ok ? " sent" : " FAILED"), s.tickStartMs);
			}
			return;
		}
		if (s.protMagic)
		{
			prayerOff(Rs2PrayerEnum.PROTECT_MAGIC, s);
		}
		if (s.protRange)
		{
			prayerOff(Rs2PrayerEnum.PROTECT_RANGE, s);
		}
		if (s.protMelee)
		{
			prayerOff(Rs2PrayerEnum.PROTECT_MELEE, s);
		}
		if (s.offenseOn && s.offense != null)
		{
			prayerOff(s.offense, s);
		}
	}

	private void prayerOff(Rs2PrayerEnum p, Snap s) throws InterruptedException
	{
		Integer t = prayerClickTick.get(p);
		if (t != null && s.tick - t < 2)
		{
			return;
		}
		prayerClickTick.put(p, s.tick);
		boolean ok = click(() -> input.prayer(p));
		tlog.line("BOT", "prayer off " + p + (ok ? " sent" : " FAILED"), s.tickStartMs);
	}

	/** Null if there's enough for another kill, else why not. */
	private String outOfSupplies(Snap s)
	{
		if (s.restores == 0 && s.prayerPercent() < 50)
		{
			return "out of prayer potions";
		}
		if (s.brews + s.foods == 0 && s.hpPercent() < 70)
		{
			return "out of brews and food";
		}
		return null;
	}

	private void stop(Snap s, String why) throws InterruptedException
	{
		setLive(LiveState.STOPPED, s, why);
		takeOver("stopped: " + why);
		boolean leaving = panicTeleport(s, why);
		alert("GraarDoor-Altar stopped: " + why + "."
			+ (leaving ? "" : "\n\nNo panic teleport (" + config.panicTeleport() + ") in the bag: get out yourself."));
	}

	// ---- panic teleport: whenever the bot stops in the room on its own

	private int teleClickTick = -100, teleTries;
	private String teleWhy;

	/** Breaks the configured teleport if we're in the room. True if one was found and clicked. */
	private boolean panicTeleport(Snap s, String why) throws InterruptedException
	{
		String name = config.panicTeleport().trim();
		if (!s.inRoom || name.isEmpty())
		{
			return false;
		}
		int slot = -1;
		for (int i = 0; i < 28; i++)
		{
			if (s.invName[i] != null && s.invName[i].toLowerCase().startsWith(name.toLowerCase()))
			{
				slot = i;
				break;
			}
		}
		if (slot < 0)
		{
			tlog.line("WARN", "panic teleport: no \"" + name + "\" in the bag", s.tickStartMs);
			return false;
		}
		int id = s.invId[slot];
		String action = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
		{
			String[] acts = client.getItemDefinition(id).getInventoryActions();
			for (String a : acts == null ? new String[0] : acts)
			{
				if (a != null && !a.isEmpty())
				{
					return a;
				}
			}
			return null;
		}).orElse(null);
		if (action == null)
		{
			tlog.line("WARN", "panic teleport: " + s.invName[slot] + " has no inventory option", s.tickStartMs);
			return false;
		}
		if (teleTries == 0)
		{
			teleWhy = why;
		}
		teleTries++;
		teleClickTick = s.tick;
		int sl = slot;
		boolean ok = click(() -> input.use(sl, id, action));
		tlog.line("BOT", "panic teleport (" + why + "): " + action + " " + s.invName[slot] + (ok ? " sent" : " FAILED"), s.tickStartMs);
		status = "Teleporting out: " + why;
		return true;
	}

	/** Still in the room 5 ticks after the teleport click: try again (3 tries). */
	private void teleportWatch(Snap s) throws InterruptedException
	{
		if (teleTries == 0)
		{
			return;
		}
		if (!s.inRoom)
		{
			tlog.line("LIVE", "teleported out (" + teleWhy + ")", s.tickStartMs);
			teleTries = 0;
			return;
		}
		if (s.tick - teleClickTick >= 5)
		{
			if (teleTries >= 3)
			{
				tlog.line("WARN", "panic teleport: still in the room after 3 tries", s.tickStartMs);
				alert("GraarDoor-Altar: the panic teleport didn't work 3 times. Get out yourself!");
				teleTries = 0;
				return;
			}
			panicTeleport(s, teleWhy);
		}
	}

	// ---- pre-start check + popups

	private boolean optionalShown;

	/** Checks the boss supplies; on anything crucial it stays paused and says what's missing. */
	private boolean preflight(Snap s)
	{
		readLoadout(s);
		Boolean runes = null;
		if (loadout.bloodSpell != null)
		{
			try
			{
				runes = net.runelite.client.plugins.microbot.Microbot.getClientThread().runOnClientThreadOptional(() ->
					net.runelite.client.plugins.microbot.util.magic.Rs2Magic.hasRequiredRunes(loadout.bloodSpell, 10)).orElse(null);
			}
			catch (Exception e)
			{
				// unknown: don't complain about runes
			}
		}
		Preflight p = Preflight.boss(s, config, runes, loadout);
		for (String c : p.crucial)
		{
			tlog.line("CHECK", "missing: " + c, s.tickStartMs);
		}
		for (String o : p.optional)
		{
			tlog.line("CHECK", "recommended: " + o, s.tickStartMs);
		}
		if (!p.ok())
		{
			takeOver("missing supplies (see the popup)");
			status = "Missing: " + p.crucial.get(0);
			alert(p.message());
			return false;
		}
		if (!p.optional.isEmpty() && !optionalShown)
		{
			optionalShown = true; // once a session: it starts anyway
			alert(p.message());
		}
		return true;
	}

	/** A message box, on its own thread (showMessage waits for OK; never block the fight thread). */
	private static void alert(String msg)
	{
		Thread t = new Thread(() -> net.runelite.client.plugins.microbot.Microbot.showMessage(msg), "graardor-alert");
		t.setDaemon(true);
		t.start();
	}

	private void runCycle(Snap s, boolean practice) throws InterruptedException
	{
		Decision d = ctl.onTick(obs(s));
		Phase p = ctl.phase();
		if (p == Phase.RECOVER_WAIT && lastPhase != Phase.RECOVER_WAIT)
		{
			recoverWaitStart = s.tick;
		}
		if (p != lastPhase || !d.note.isEmpty() && d.action != Action.NONE)
		{
			tlog.line("CTRL", lastPhase + " -> " + p + ": " + d, s.tickStartMs);
		}
		lastPhase = p;
		if (p == Phase.HANDOFF)
		{
			if (mode == Mode.LIVE && s.gAlive)
			{
				// don't hand over mid-swing with nothing up (0.2.0 death: handed off at 41 HP, hit for 48)
				prayerOn(Rs2PrayerEnum.PROTECT_MELEE, s.protMelee, s);
				if (s.hpPercent() < 60 && s.brewSlot >= 0)
				{
					click(() -> input.drink(s.brewSlot, s.brewId));
					tlog.line("BOT", "hand-off brew at " + s.hpPercent() + "%", s.tickStartMs);
				}
			}
			String why = d.note.isEmpty() ? ctl.lastDesync() : d.note;
			takeOver(why);
			if (mode == Mode.LIVE)
			{
				panicTeleport(s, why);
			}
			return;
		}
		if (practice)
		{
			d.prayer = CycleController.PrayerIntent.NONE; // no prayer flicking on kill-count mobs
		}
		execute(d, s);
		if (!practice && s.gAlive && !s.protRange && !s.protMelee && !s.protMagic && d.prayer == CycleController.PrayerIntent.NONE)
		{
			prayUp(s); // 0.5.4 death: Graardor up, no protection prayer at all (resumed right before the spawn)
		}
		if (!practice)
		{
			status = "Live: " + p + " " + ctl.lane() + " " + ctl.dir() + ", next " + markName(ctl.nextMark())
				+ ", shots " + ctl.shots() + ", recoveries " + ctl.recoveries();
		}
	}

	// ------------------------------------------------------------------ clicks

	private void execute(Decision d, Snap s) throws InterruptedException
	{
		boolean practice = mode == Mode.PRACTICE;
		// 1) the cycle click: it has to land this tick
		input.deadlineMs = s.tickStartMs + CYCLE_DEADLINE_MS;
		try
		{
		switch (d.action)
		{
			case ATTACK:
			{
				if (mode == Mode.LIVE && !s.weaponOk)
				{
					// 0.2.0 death: attacked Graardor with the barrage spear; never shoot with the wrong weapon
					equip(rangeGear, s);
					tlog.line("WARN", "not attacking: " + s.weaponNote + ", putting the ranged gear on", s.tickStartMs);
					break;
				}
				int idx = practice ? s.targetIndex : s.gIndex;
				boolean ok = idx >= 0 && click(() -> input.attack(idx));
				tlog.line("BOT", "ATTACK " + (ok ? "sent" : "FAILED") + " (" + d.note + ")", s.tickStartMs);
				break;
			}
			case WALK:
				walkDebounced(d.walkTo, s);
				break;
			case RED_X_ALTAR:
			case RED_X_DOOR:
			{
				boolean altar = d.action == Action.RED_X_ALTAR;
				Lane lane = ctl.lane();
				String sent = null;
				// always the red-X: walking that leg instead let him punch for 57 (0.2.1 death)
				boolean middleDoorWalk = false;
				if (!practice)
				{
					String name = altar ? config.altarName() : config.doorName();
					Tile near = altar ? lane.northEnd : lane.southEnd;
					sent = clickRedX(name, near);
				}
				if (sent == null)
				{
					// practice (no objects), or the object isn't on screen: run to the far lane end instead
					Tile far = lane.endTile(ctl.dir());
					boolean ok = click(() -> input.walk(Room.wp(far)));
					lastWalkTo = far;
					lastWalkTick = s.tick;
					tlog.line(practice || middleDoorWalk ? "BOT" : "WARN", (altar ? "altar" : "door") + " red-X "
						+ (practice ? "-> walk to " : middleDoorWalk ? "-> middle lane walk to " : "not found/off screen, walk to ")
						+ far + (ok ? " sent" : " FAILED"), s.tickStartMs);
				}
				else
				{
					lastWalkTo = null;
					tlog.line("BOT", "red-X " + sent, s.tickStartMs);
				}
				break;
			}
			default:
		}
		}
		finally
		{
			input.deadlineMs = 0;
		}
		// 2) prayers
		if (d.prayer == CycleController.PrayerIntent.PROTECT_MELEE)
		{
			prayerOn(Rs2PrayerEnum.PROTECT_MELEE, s.protMelee, s);
		}
		else if (d.prayer == CycleController.PrayerIntent.QUICK_PRAYERS)
		{
			prayUp(s);
		}
		// 3a) brew: only at or below the configured HP %; any tick but a red-X or shooting tick
		//     (a sip costs nothing on the attack timer)
		boolean redX = d.action == Action.RED_X_ALTAR || d.action == Action.RED_X_DOOR;
		boolean exposed = ctl.phase() == Phase.RECOVER_MOVE || ctl.phase() == Phase.RECOVER_WAIT || ctl.phase() == Phase.APPROACH;
		if (!practice && !redX && d.action != Action.ATTACK && s.hp > 0
			&& (s.hpPercent() <= config.brewHp() || (exposed && s.hp <= GRAARDOR_MAX + 1))
			&& s.brewSlot >= 0 && s.tick - lastDrinkTick >= DRINK_GAP && inBudget(s))
		{
			drankLeg = ctl.shots();
			sipBrew(s, "kill");
			return;
		}
		// 3) prayer / stat restore: once per leg, only in a safe window
		if (!practice && d.inventoryWindow && drankLeg != ctl.shots() && s.tick - lastDrinkTick >= DRINK_GAP && inBudget(s))
		{
			if (s.prayerPercent() <= config.restorePrayer() && sipPrayer(s, "kill"))
			{
				drankLeg = ctl.shots();
			}
			else if (brewsSinceRestore >= BREWS_PER_RESTORE && s.superSlot >= 0)
			{
				drankLeg = ctl.shots();
				sipSuper(s, brewsSinceRestore + " brews since the last restore");
			}
		}
	}

	// ---- consumables: 3 brew sips per super restore sip (one super restore sip undoes ~3 brew drains)

	static final int BREWS_PER_RESTORE = 3;
	/** His melee max: out of the cycle (recovering) below this, a brew whatever the heal setting. */
	static final int GRAARDOR_MAX = 60;
	/** Latest moment in the tick the cycle click may be pressed (0.5.0 log: 400-499 ms all landed, 500+ mostly missed). */
	static final int CYCLE_DEADLINE_MS = 470;
	/** 0.3.1 log: a potion 2 ticks after another one didn't take (3 times out of 3); 3 ticks did. */
	static final int DRINK_GAP = 3;
	private int brewsSinceRestore;

	private void sipBrew(Snap s, String why) throws InterruptedException
	{
		lastDrinkTick = s.tick;
		brewsSinceRestore++;
		boolean ok = click(() -> input.drink(s.brewSlot, s.brewId));
		tlog.line("BOT", "brew (" + why + ") at " + s.hp + " HP (" + s.hpPercent() + "%), " + brewsSinceRestore + " since the last restore" + (ok ? " sent" : " FAILED"), s.tickStartMs);
	}

	private void sipSuper(Snap s, String why) throws InterruptedException
	{
		lastDrinkTick = s.tick;
		brewsSinceRestore = Math.max(0, brewsSinceRestore - BREWS_PER_RESTORE);
		boolean ok = click(() -> input.drink(s.superSlot, s.superId));
		tlog.line("BOT", "super restore (" + why + "), prayer " + s.prayerPercent() + "%" + (ok ? " sent" : " FAILED"), s.tickStartMs);
	}

	/**
	 * A prayer sip: a prayer potion while the brews don't need undoing yet (keeps the super restores
	 * for the 3:1 ratio), otherwise a super restore (does both). Skipped when it would mostly be wasted.
	 */
	private boolean sipPrayer(Snap s, String why) throws InterruptedException
	{
		int gain = s.prayerPotSlot >= 0 && !s.invName[s.prayerPotSlot].startsWith("Prayer potion(") ? 22 : s.maxPrayer / 4 + 7;
		if (s.maxPrayer - s.prayer < gain)
		{
			return false; // 0.3.0: two sips at 66% between kills, most of each wasted
		}
		if (s.prayerPotSlot >= 0 && brewsSinceRestore < BREWS_PER_RESTORE)
		{
			lastDrinkTick = s.tick;
			boolean ok = click(() -> input.use(s.prayerPotSlot, s.prayerPotId, s.prayerPotAction));
			tlog.line("BOT", s.invName[s.prayerPotSlot] + " (" + why + ") at " + s.prayerPercent() + "%" + (ok ? " sent" : " FAILED"), s.tickStartMs);
			return true;
		}
		if (s.superSlot >= 0)
		{
			sipSuper(s, why);
			return true;
		}
		return false;
	}

	private String clickRedX(String name, Tile near) throws InterruptedException
	{
		react();
		capture.botClickUntilMs = System.currentTimeMillis() + 700;
		return input.redX(name, Room.wp(near), 12);
	}

	/** Walk clicks: not re-sent every tick while we're already moving to the same tile. */
	private void walkDebounced(Tile to, Snap s) throws InterruptedException
	{
		Tile now = Room.tile(s.me);
		boolean moving = prevTile != null && !prevTile.equals(now);
		if (to.equals(lastWalkTo) && (moving || s.tick - lastWalkTick < 2))
		{
			return;
		}
		boolean ok = click(() -> input.walk(Room.wp(to)));
		lastWalkTo = to;
		lastWalkTick = s.tick;
		tlog.line("BOT", "walk " + to + (ok ? " sent" : " FAILED (off screen?)"), s.tickStartMs);
	}

	private void prayerOn(Rs2PrayerEnum p, boolean active, Snap s) throws InterruptedException
	{
		if (active || !inBudget(s))
		{
			return;
		}
		Integer t = prayerClickTick.get(p);
		if (t != null && s.tick - t < 2)
		{
			return; // a second click before the first shows would turn it off again
		}
		prayerClickTick.put(p, s.tick);
		boolean ok = click(() -> input.prayer(p));
		tlog.line("BOT", "prayer " + p + (ok ? " sent" : " FAILED"), s.tickStartMs);
	}

	private boolean inBudget(Snap s)
	{
		return System.currentTimeMillis() - s.tickStartMs < BUDGET_MS;
	}

	private interface Send
	{
		boolean run() throws InterruptedException;
	}

	private boolean click(Send send) throws InterruptedException
	{
		react();
		capture.botClickUntilMs = System.currentTimeMillis() + 700;
		return send.run();
	}

	// ---- humanising: a reaction time after each tick, a short pause between clicks in one tick

	private final java.util.Random rnd = new java.util.Random();
	private volatile int curTick = -1;
	private volatile long curTickStartMs;
	private int reactTick = -2, clicksThisTick;
	private long reactAt;

	/**
	 * Waits (fight thread, never the client thread) until this tick's sampled reaction time has
	 * passed: gaussian around the configured mean (half of it inside Graardor's cycle), never later
	 * than leaves ~220 ms of the click budget for the cursor travel. Later clicks in the same tick
	 * get a 15-60 ms pause, like a hand moving on.
	 */
	private void react() throws InterruptedException
	{
		long now = System.currentTimeMillis();
		long latest = curTickStartMs + BUDGET_MS - 220;
		if (reactTick != curTick)
		{
			reactTick = curTick;
			clicksThisTick = 0;
			double mean = config.reactionMs();
			boolean cycle = liveState == LiveState.CYCLE || mode == GraardorConfig.Mode.PRACTICE;
			if (cycle)
			{
				mean /= 4; // 0.5.0 log: cycle walks sent after +500 ms missed the tick 10 times out of 14
			}
			double d = mean <= 0 ? 0 : Math.max(mean * 0.4, Math.min(mean * 1.7, mean + rnd.nextGaussian() * mean * 0.3));
			reactAt = Math.min(curTickStartMs + (long) d, latest);
		}
		else if (clicksThisTick > 0 && config.reactionMs() > 0)
		{
			reactAt = Math.min(now + 15 + rnd.nextInt(46), Math.max(now, latest));
		}
		clicksThisTick++;
		long wait = reactAt - now;
		if (wait > 0)
		{
			Thread.sleep(wait);
		}
	}

	// ------------------------------------------------------------------ overlay

	public CycleController controller()
	{
		return ctl;
	}

	public Lane practiceLane()
	{
		return practiceLane;
	}

	public String gaps()
	{
		return gaps.toString();
	}
}
