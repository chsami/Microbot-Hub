package net.runelite.client.plugins.microbot.automixology;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.automixology.data.Herb;
import net.runelite.client.plugins.microbot.automixology.data.Mix;
import net.runelite.client.plugins.microbot.automixology.data.MixPlanner;
import net.runelite.client.plugins.microbot.automixology.data.MixerMap;
import net.runelite.client.plugins.microbot.automixology.data.Modifier;
import net.runelite.client.plugins.microbot.automixology.data.Order;
import net.runelite.client.plugins.microbot.automixology.data.OrderBook;
import net.runelite.client.plugins.microbot.automixology.data.Paste;
import net.runelite.client.plugins.microbot.automixology.data.PasteSource;
import net.runelite.client.plugins.microbot.statemachine.StateMachineScript;
import net.runelite.client.plugins.microbot.statemachine.Transition;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

/**
 * Mastering Mixology loop.
 *
 * <pre>
 * STARTING -> TRAVEL -> BREW <-> RESTOCK
 *                       BREW  -> HAND_IN -> BREW
 * any failure that repeats MAX_FAILS times -> STOPPED (reason on the overlay)
 * </pre>
 *
 * Every tick it reads a fresh {@link Obs} (varbits + bag, no widget parsing), the transition guards
 * decide the phase from it, and the phase does one game action and checks that it took effect.
 */
public class AutoMixologyScript extends StateMachineScript<AutoMixologyScript.State>
{
	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AutoMixologyScript.class);

	public enum State
	{
		STARTING,
		TRAVEL,
		BREW,
		RESTOCK,
		HAND_IN,
		/** Terminal: something kept failing or ran out. The reason is on the overlay. */
		STOPPED
	}

	private static final WorldPoint LAB_TILE = new WorldPoint(1395, 9322, 0);
	private static final WorldPoint VESSEL_TILE = new WorldPoint(1394, 9326, 0);
	private static final int LAB_RADIUS = 14;
	private static final int LOOP_DELAY_MS = 60; // ~ a tenth of a tick: react to a finish within the same tick
	private static final int MAX_FAILS = 3;
	private static final int MAX_ERRORS = 10;
	private static final int DIGWEED = ItemID.MM_LAB_SPECIAL_HERB;
	private static final int[] DIGWEED_READY_VARBITS = {
		VarbitID.MM_HERB_READY_1, VarbitID.MM_HERB_READY_2, VarbitID.MM_HERB_READY_3, VarbitID.MM_HERB_READY_4};
	private static final int[] DIGWEED_OBJECTS = {
		ObjectID.MM_HERB_1, ObjectID.MM_HERB_2, ObjectID.MM_HERB_3, ObjectID.MM_HERB_4};
	/** How long after an agitator/alembic cue a bonus click still counts. */
	private static final long CUE_WINDOW_MS = 1800;
	/** Animation memory used to tell "working at a station / refiner" from "idle". */
	private static final int WORKING_MS = 2400;
	/** Digweed dies 33 ticks after it grows (wiki). */
	private static final int DIGWEED_LIFE_TICKS = 33;
	private static final int DIGWEED_MIN_DELAY_TICKS = 4;

	private AutoMixologyConfig config;
	private LabState lab;
	private final MixerMap mixerMap = new MixerMap();
	private final SpamClicker refinerClicker = new SpamClicker();
	private final SpamClicker retortClicker = new SpamClicker();
	private final SpamClicker alembicClicker = new SpamClicker();
	private final SpamClicker agitatorClicker = new SpamClicker();
	/** Parks the pointer on the levers while walking to the conveyor, so the first pull after a hand-in is a short move. */
	private final SpamClicker leverHover = new SpamClicker();
	/** Parks the pointer on the vessel right after the last lever click, so the take is a click, not a trip. */
	private final SpamClicker vesselHover = new SpamClicker();
	/** Focused (tick-perfect) and relaxed stretches. */
	private final Pacer pacer = new Pacer();
	/** Bonus click bookkeeping: which station / window we last clicked, how many times, when. */
	private Modifier bonusStation;
	private int bonusWindowId = -1;
	private int bonusClicks;
	private long bonusLastClick;

	// ---- round bookkeeping: one potion per order, all three done, then hand in (script thread)
	/** The order book epoch this round's bookkeeping belongs to. */
	private int roundEpoch = Integer.MIN_VALUE;
	/** Board indexes of orders whose potion the script saw finish at the order's station. */
	private final Set<Integer> processedIdx = new HashSet<>();
	/** The order whose potion is in a station right now, or null. */
	private Order processing;
	/** Every order of this round is done (processed or marked fulfilled). Set in BREW, read by a guard. */
	private volatile boolean roundComplete;
	/** Re-check the camera (everything on screen) before the next brewing action. */
	private boolean cameraCheckDue;
	/** After a camera setup that couldn't get everything on screen, don't try again before this. */
	private long cameraRetryAt;
	/** Lab object tiles (they don't move) and the last route logged. */
	private final Map<Integer, WorldPoint> objectTiles = new HashMap<>();
	private List<Order> lastRoute = new ArrayList<>();
	/** Digweed: the spawn we've planned for, when to go for it, and the last moment that still makes it. */
	private long digweedPlannedSpawn;
	private long digweedPickAt;
	private long digweedDeadline;

	// ---- script-thread state (reset in run())
	private volatile Obs obs;
	private final Map<String, Integer> fails = new HashMap<>();
	private final Set<Paste> exhausted = EnumSet.noneOf(Paste.class);
	private final Set<Paste> hopperFull = EnumSet.noneOf(Paste.class);
	/** Digweed can change a potion's item id: extra unfinished ids learned this session. */
	private final Map<Integer, Mix> unfinishedAliases = new ConcurrentHashMap<>();
	private boolean firstObservation;
	private boolean pasteToBank;
	private Herb herbsToClean;
	private int grimyHerbsRemaining;
	private long nextHerbCleanActionAt;
	private boolean restockDone;
	private boolean handInDone;
	private boolean handInLeftovers;
	private boolean digweedEnabled;
	private int digweedFails;
	private int errors;
	private long agitatorCueHandled;
	private int agitatorClicks;
	private long alembicCueHandled;
	private int alembicClicks;
	/**
	 * BREW starts no new action before this time. A station finishing and a hand-in change varbits the
	 * plugin turns into "fulfilled" / new orders in its own event handler; this gives it time so the
	 * planner never sees a free station next to an order that still looks open.
	 */
	private long settleUntil;
	private long fullNotReadySince;
	/** When the current antiban cooldown / micro break wait started (0 = none). */
	private long antibanHoldSince;
	/** Mix being built at the vessel, overwrite pulls made for it, lever pulls since the last take. */
	private Mix leverTarget;
	private int leverSeq;
	private int pullsSinceTake;

	// ---- read by the overlay
	private volatile String status = "";
	private volatile String stopReason;
	private volatile Map<Paste, Integer> startPoints;
	private volatile int handIns;
	private volatile Instant startedAt;

	// =====================================================================================
	// lifecycle

	public boolean run(AutoMixologyConfig config, LabState lab)
	{
		this.config = config;
		this.lab = lab;
		pacer.start(config);
		obs = null;
		fails.clear();
		exhausted.clear();
		hopperFull.clear();
		unfinishedAliases.clear();
		mixerMap.reset();
		refinerClicker.reset();
		retortClicker.reset();
		alembicClicker.reset();
		agitatorClicker.reset();
		bonusStation = null;
		bonusWindowId = -1;
		roundEpoch = Integer.MIN_VALUE;
		processedIdx.clear();
		processing = null;
		roundComplete = false;
		cameraCheckDue = true;
		cameraRetryAt = 0;
		objectTiles.clear();
		lastRoute = new ArrayList<>();
		digweedPlannedSpawn = 0;
		digweedPickAt = Long.MAX_VALUE;
		digweedDeadline = 0;
		firstObservation = true;
		pasteToBank = false;
		herbsToClean = null;
		grimyHerbsRemaining = 0;
		nextHerbCleanActionAt = 0;
		restockDone = false;
		handInDone = false;
		handInLeftovers = false;
		digweedEnabled = true;
		digweedFails = 0;
		errors = 0;
		agitatorCueHandled = 0;
		alembicCueHandled = 0;
		settleUntil = 0;
		antibanHoldSince = 0;
		leverTarget = null;
		leverSeq = 0;
		pullsSinceTake = 0;
		status = "Starting";
		stopReason = null;
		startPoints = null;
		handIns = 0;
		startedAt = Instant.now();

		setUpAntiban();
		BreakHandlerScript.setLockState(false);
		mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(this::loop, 0, LOOP_DELAY_MS, TimeUnit.MILLISECONDS);
		return true;
	}

	private void loop()
	{
		try
		{
			if (!Microbot.isLoggedIn() || Thread.currentThread().isInterrupted())
			{
				return;
			}
			Obs o = observe();
			if (firstObservation && o.inLab)
			{
				firstObservation = false;
				startPoints = o.points;
				// Finished potions from before the start: we don't know which orders they fulfil, so hand them in first.
				handInLeftovers = o.finished > 0;
			}
			obs = o;
			// Breaks (break handler, micro breaks) only between orders: never with a potion in a station
			// or a mix half-built in the vessel.
			BreakHandlerScript.setLockState(shouldLockBreaks(o));
			// Antiban action cooldown / micro break: wait it out, unless a station needs tending right now.
			if ((Rs2AntibanSettings.actionCooldownActive || Rs2AntibanSettings.microBreakActive) && stationsIdle(o))
			{
				long now = System.currentTimeMillis();
				if (antibanHoldSince == 0)
				{
					antibanHoldSince = now;
				}
				// The Antiban plugin / break handler clear these flags. If neither is running, don't stall forever.
				long limit = Rs2AntibanSettings.microBreakActive ? 15 * 60_000L : 90_000L;
				if (now - antibanHoldSince > limit)
				{
					log.warn("[AutoMixology] ANTIBAN {} still set after {} s, clearing it (is the Antiban plugin / break handler on?)",
						Rs2AntibanSettings.microBreakActive ? "micro break" : "action cooldown", (now - antibanHoldSince) / 1000);
					Rs2AntibanSettings.actionCooldownActive = false;
					Rs2AntibanSettings.microBreakActive = false;
					antibanHoldSince = 0;
				}
				else
				{
					status = Rs2AntibanSettings.microBreakActive ? "Micro break" : "Antiban cooldown";
					return;
				}
			}
			antibanHoldSince = 0;
			if (pacer.update(config))
			{
				applyPaceToAntiban();
			}
			step();
		}
		catch (Exception ex)
		{
			log.error("[AutoMixology] loop error", ex);
		}
	}

	@Override
	public void shutdown()
	{
		super.shutdown();
		BreakHandlerScript.setLockState(false);
		Rs2Antiban.resetAntibanSettings();
		obs = null;
	}

	// =====================================================================================
	// antiban + breaks

	/**
	 * Herblore antiban profile (play style, attention span, fatigue, variability, natural mouse...),
	 * with micro breaks on (the stock herblore template turns them off). Skipped when you've ticked
	 * "overwrite script settings" in the Antiban panel: your own settings win.
	 */
	private static void setUpAntiban()
	{
		if (Rs2AntibanSettings.overwriteScriptSettings)
		{
			return;
		}
		Rs2Antiban.resetAntibanSettings();
		Rs2Antiban.antibanSetupTemplates.applyHerbloreSetup();
		Rs2AntibanSettings.takeMicroBreaks = true;
		// The herblore template pauses after every action (chance 1.0): that's the 1-2 ticks of standing
		// at a station. Keep the pauses, but as occasional ones.
		Rs2AntibanSettings.actionCooldownChance = FOCUSED_COOLDOWN_CHANCE;
		Rs2AntibanSettings.moveMouseOffScreen = true;
		Rs2AntibanSettings.moveMouseRandomly = true;
		Rs2AntibanSettings.moveMouseRandomlyChance = 0.04;
	}

	/** Lock out breaks while a station holds a potion or the vessel holds part of the mix we're building. */
	private boolean shouldLockBreaks(Obs o)
	{
		State state = getCurrentState();
		if (state == null || state == State.STOPPED || !o.inLab)
		{
			return false;
		}
		if (!o.stations.isEmpty())
		{
			return true;
		}
		boolean vesselInUse = o.mixerRaw[0] != 0 || o.mixerRaw[1] != 0 || o.mixerRaw[2] != 0;
		return state == State.BREW && leverTarget != null && vesselInUse;
	}

	/**
	 * Antiban action cooldown and a chance of a micro break, at a natural pause: an order done, a
	 * hand-in, a hopper filled. Never mid-order (a stray click on a station that just finished would
	 * pull a potion out of the bag) and never with a station busy.
	 */
	private void antibanBreather()
	{
		Obs o = obs;
		if (o != null && !o.stations.isEmpty())
		{
			return;
		}
		Rs2Antiban.actionCooldown();
		Rs2Antiban.takeMicroBreakByChance();
	}

	private static final double FOCUSED_COOLDOWN_CHANCE = 0.12;
	private static final double RELAXED_COOLDOWN_CHANCE = 0.40;

	/** Relaxed: antiban pauses more often. Leaves your own settings alone (overwrite script settings). */
	private void applyPaceToAntiban()
	{
		if (Rs2AntibanSettings.overwriteScriptSettings)
		{
			return;
		}
		Rs2AntibanSettings.actionCooldownChance = pacer.focused() ? FOCUSED_COOLDOWN_CHANCE : RELAXED_COOLDOWN_CHANCE;
	}

	/**
	 * How long to stand before the next click once a station finishes: like a player who's watching,
	 * either straight away (same tick) or one tick later. Never the 2-3 ticks of a fixed settle.
	 */
	private long reactionMs()
	{
		if (!pacer.focused())
		{
			return Pacer.relaxedReactionMs();
		}
		java.util.concurrent.ThreadLocalRandom r = java.util.concurrent.ThreadLocalRandom.current();
		return r.nextDouble() < 0.55 ? r.nextInt(0, 90) : r.nextInt(480, 700);
	}

	/** A break, a micro break, an antiban cooldown, a pause or your hand on the mouse: stop clicking now. */
	private static boolean shouldHoldInput()
	{
		return InputArbiter.isHuman()
			|| Microbot.pauseAllScripts.get()
			|| ScriptPauseController.isPaused()
			|| Rs2AntibanSettings.microBreakActive;
	}

	// =====================================================================================
	// state machine

	@Override
	protected State initialState()
	{
		return State.STARTING;
	}

	@Override
	protected List<Transition<State>> defineTransitions()
	{
		return List.of(
			Transition.<State>from(State.STARTING)
				.when(() -> !inLab(), "!inLab()").because("Not in the Mixology lab").goTo(State.TRAVEL),
			Transition.<State>from(State.STARTING)
				.when(this::inLab, "inLab()").because("In the lab").goTo(State.BREW),

			Transition.<State>from(State.TRAVEL)
				.when(this::inLab, "inLab()").because("Arrived in the lab").goTo(State.BREW),

			Transition.<State>from(State.BREW)
				.when(() -> !inLab(), "!inLab()").because("Left the lab").goTo(State.TRAVEL),
			Transition.<State>from(State.BREW)
				.when(this::readyToHandIn, "readyToHandIn()").because("Orders done").goTo(State.HAND_IN),
			Transition.<State>from(State.BREW)
				.when(this::needsRestock, "needsRestock()").because("Hopper low or paste/herbs in the bag").goTo(State.RESTOCK),

			Transition.<State>from(State.RESTOCK)
				.when(() -> !inLab(), "!inLab()").because("Left the lab").goTo(State.TRAVEL),
			Transition.<State>from(State.RESTOCK)
				.when(() -> restockDone, "restockDone").because("Hoppers stocked").goTo(State.BREW),

			Transition.<State>from(State.HAND_IN)
				.when(() -> !inLab(), "!inLab()").because("Left the lab").goTo(State.TRAVEL),
			Transition.<State>from(State.HAND_IN)
				.when(() -> handInDone, "handInDone").because("Handed in").goTo(State.BREW)
		);
	}

	@Override
	protected void onTransition(State from, State to, String reason)
	{
		super.onTransition(from, to, reason);
		fails.clear();
		leverTarget = null;
		leverSeq = 0;
		pullsSinceTake = 0;
		if (to == State.RESTOCK)
		{
			restockDone = false;
			pasteToBank = false;
			refinerClicker.reset();
			exhausted.clear();
			hopperFull.clear();
		}
		else if (to == State.HAND_IN)
		{
			handInDone = false;
		}
	}

	@Override
	protected State onError(State state, Exception e)
	{
		log.error("[AutoMixology] error in {}: {}", state, e.getMessage(), e);
		if (++errors >= MAX_ERRORS)
		{
			stopReason = "Too many errors in " + state + " (see the client log)";
			status = stopReason;
			Microbot.log("[Auto Mixology] Stopped: " + stopReason);
			return State.STOPPED;
		}
		return null;
	}

	@Override
	protected void onState(State state)
	{
		Obs o = obs;
		if (o == null)
		{
			return;
		}
		switch (state)
		{
			case TRAVEL:
				travel();
				break;
			case BREW:
				brew(o);
				break;
			case RESTOCK:
				restock(o);
				break;
			case HAND_IN:
				handIn(o);
				break;
			case STARTING:
			case STOPPED:
			default:
				break;
		}
		errors = 0;
	}

	// ---- guards (pure: read obs only)

	private boolean inLab()
	{
		Obs o = obs;
		return o != null && o.inLab;
	}

	private boolean readyToHandIn()
	{
		Obs o = obs;
		// The reaction after the last station finishes (settleUntil) applies to walking to the belt too.
		return o != null && stationsIdle(o) && System.currentTimeMillis() >= settleUntil
			&& ((roundComplete && roundEpoch == o.book.epoch()) || (handInLeftovers && o.finished > 0));
	}

	private boolean needsRestock()
	{
		Obs o = obs;
		if (o == null || !stationsIdle(o))
		{
			return false;
		}
		if (o.pasteInBag > 0 || o.refinables > 0 || herbsToClean != null)
		{
			return true;
		}
		for (Paste p : Paste.values())
		{
			if (o.hopper.get(p) < config.restockBelow())
			{
				return true;
			}
		}
		return false;
	}

	private static boolean stationsIdle(Obs o)
	{
		return o.stations.isEmpty();
	}

	// =====================================================================================
	// TRAVEL

	private void travel()
	{
		status = "Walking to the Mixology lab";
		if (Rs2Walker.walkTo(LAB_TILE, 3))
		{
			ok("walk");
		}
		else
		{
			fail("walk", "Can't walk to the Mixology lab: start the plugin inside it");
		}
	}

	// =====================================================================================
	// BREW: one action per tick

	private void brew(Obs o)
	{
		syncRound(o);
		Modifier busy = busyStation(o);
		if (busy != null)
		{
			if (processing == null || processing.modifier() != busy)
			{
				processing = orderInStation(o, busy);
			}
			tendStation(busy, o);
			return;
		}
		if (processing != null)
		{
			// We watched its station go from busy to empty: that order is done, whatever the plugin's event did.
			processedIdx.add(processing.idx());
			long react = reactionMs();
			log.info("[AutoMixology] PROCESSED order {}: {} (next click in {} ms)", processing.idx() + 1, processing, react);
			processing = null;
			settleUntil = System.currentTimeMillis() + react;
			antibanBreather();
			return;
		}

		List<Order> orders = o.book.orders();
		List<Order> open = new ArrayList<>();
		for (int i = 0; i < orders.size(); i++)
		{
			if (!o.book.isFulfilled(i) && !processedIdx.contains(orders.get(i).idx()))
			{
				open.add(orders.get(i));
			}
		}
		roundComplete = !orders.isEmpty() && open.isEmpty();
		if (roundComplete)
		{
			status = "All 3 orders done";
			return;
		}

		// One potion per open order (board order): a potion of the order's mix in the bag is that order's,
		// an order without one gets one made. Anything else in the bag is spare and gets banked.
		Map<Mix, Integer> bag = new EnumMap<>(Mix.class);
		bag.putAll(o.unfinished);
		List<Order> toMake = new ArrayList<>();
		List<Order> toProcess = new ArrayList<>();
		for (Order order : open)
		{
			int n = bag.getOrDefault(order.mix(), 0);
			if (n > 0)
			{
				bag.put(order.mix(), n - 1);
				toProcess.add(order);
			}
			else
			{
				toMake.add(order);
			}
		}
		Map<Mix, Integer> spare = new EnumMap<>(Mix.class);
		for (Map.Entry<Mix, Integer> e : bag.entrySet())
		{
			if (e.getValue() > 0)
			{
				spare.put(e.getKey(), e.getValue());
			}
		}

		if (System.currentTimeMillis() < settleUntil)
		{
			return;
		}
		if (Rs2Bank.isOpen() && spare.isEmpty())
		{
			Rs2Bank.closeBank();
			return;
		}
		if (Rs2Inventory.isItemSelected())
		{
			Rs2Inventory.deselect();
			return;
		}
		if (!spare.isEmpty())
		{
			bankSpares(spare);
			return;
		}
		if (cameraCheckDue)
		{
			cameraCheckDue = false;
			if (System.currentTimeMillis() >= cameraRetryAt)
			{
				status = "Setting up the camera";
				if (!LabCamera.setUp())
				{
					cameraRetryAt = System.currentTimeMillis() + 10 * 60_000L; // don't burn seconds on it every round
				}
				return;
			}
		}

		if (digweedEnabled && config.pickDigweed() && !o.hasDigweed && o.freeSlots > 0 && digweedDue(o))
		{
			pickDigweed(o);
			return;
		}
		if (o.hasDigweed && digweedEnabled && !toProcess.isEmpty())
		{
			useDigweed(toProcess.get(0).mix(), o);
			return;
		}

		// The shortest walk: vessel -> the three orders' stations -> conveyor. Potions are made in that
		// order, so they sit in the bag in that order, and a station click takes the first unfinished one.
		List<Order> route = planRoute(open);

		// All three potions in one visit to the levers, strictly in route order, then the stations.
		if (!toMake.isEmpty())
		{
			if (o.freeSlots == 0)
			{
				makeRoom(o);
				return;
			}
			Order target = null;
			for (Order order : route)
			{
				if (toMake.contains(order))
				{
					target = order;
					break;
				}
			}
			makePotion(Collections.singletonList(target != null ? target : toMake.get(0)), o);
			return;
		}

		Order next = nextBySlot(route);
		if (next != null && startProcessing(next))
		{
			processing = next;
		}
	}

	/**
	 * Of all orders of the open orders (at most 3! = 6) with the retort orders last, the one with the
	 * least walking from the vessel through each order's station to the conveyor. Two orders at the same
	 * station back to back cost nothing. Ties keep board order. Tile distance (Chebyshev) as the cost.
	 */
	private List<Order> planRoute(List<Order> open)
	{
		WorldPoint vessel = objectTile(ObjectID.MM_LAB_VESSEL);
		WorldPoint conveyor = objectTile(ObjectID.MM_LAB_CONVEYOR);
		List<Order> best = new ArrayList<>(open);
		long bestCost = Long.MAX_VALUE;
		for (List<Order> perm : permutations(open))
		{
			if (!retortLast(perm))
			{
				continue;
			}
			long cost = 0;
			WorldPoint at = vessel;
			for (Order order : perm)
			{
				WorldPoint st = objectTile(order.modifier().stationObjectId());
				cost += tiles(at, st);
				at = st;
			}
			cost += tiles(at, conveyor);
			if (cost < bestCost)
			{
				bestCost = cost;
				best = perm;
			}
		}
		if (!best.equals(lastRoute))
		{
			lastRoute = new ArrayList<>(best);
			StringBuilder sb = new StringBuilder();
			for (Order order : best)
			{
				sb.append(sb.length() == 0 ? "" : " -> ").append(order.modifier().stationName()).append(' ').append(order.mix().code());
			}
			log.info("[AutoMixology] ROUTE vessel -> {} -> conveyor ({} tiles)", sb, bestCost);
		}
		return best;
	}

	/**
	 * Retort (concentrate) orders after every other order. The retort is spam-clicked, and a click
	 * that lands just after it finishes makes it take the next unfinished potion in the bag (seen in
	 * game, 23:43:06). With the retort last, that next potion can only be another retort order's.
	 */
	private static boolean retortLast(List<Order> route)
	{
		boolean seenRetort = false;
		for (Order order : route)
		{
			if (order.modifier() == Modifier.CONCENTRATED)
			{
				seenRetort = true;
			}
			else if (seenRetort)
			{
				return false;
			}
		}
		return true;
	}

	/**
	 * The order whose station to click next: the first unfinished potion in the bag (slots left to
	 * right, top to bottom) is the one a station click takes; it belongs to the earliest open order
	 * in the route with that mix.
	 */
	private Order nextBySlot(List<Order> route)
	{
		Mix first = firstUnfinishedMix();
		if (first == null)
		{
			return null;
		}
		for (Order order : route)
		{
			if (order.mix() == first)
			{
				return order;
			}
		}
		return route.isEmpty() ? null : route.get(0);
	}

	/** Mix of the first unfinished potion in the bag by slot, or null. */
	private Mix firstUnfinishedMix()
	{
		Rs2ItemModel first = null;
		for (Rs2ItemModel item : Rs2Inventory.all())
		{
			if (mixOfUnfinished(item.getId()) != null && (first == null || item.getSlot() < first.getSlot()))
			{
				first = item;
			}
		}
		return first == null ? null : mixOfUnfinished(first.getId());
	}

	/** World tile of the nearest object with this id (cached per session; lab objects don't move). */
	private WorldPoint objectTile(int objectId)
	{
		WorldPoint p = objectTiles.get(objectId);
		if (p == null)
		{
			Rs2TileObjectModel obj = Microbot.getRs2TileObjectCache().query().withId(objectId).nearest();
			p = obj == null ? null : obj.getWorldLocation();
			if (p != null)
			{
				objectTiles.put(objectId, p);
			}
		}
		return p;
	}

	private static long tiles(WorldPoint a, WorldPoint b)
	{
		if (a == null || b == null)
		{
			return 20;
		}
		return Math.max(Math.abs(a.getX() - b.getX()), Math.abs(a.getY() - b.getY()));
	}

	private static List<List<Order>> permutations(List<Order> items)
	{
		List<List<Order>> out = new ArrayList<>();
		permute(new ArrayList<>(items), 0, out);
		return out;
	}

	private static void permute(List<Order> a, int k, List<List<Order>> out)
	{
		if (k >= a.size())
		{
			out.add(new ArrayList<>(a));
			return;
		}
		for (int i = k; i < a.size(); i++)
		{
			Collections.swap(a, k, i);
			permute(a, k + 1, out);
			Collections.swap(a, k, i);
		}
	}

	/**
	 * Digweed timing: after it grows, wait a random 4-33 ticks (weighted towards the early-middle), but
	 * leave enough time to walk there before it dies at 33 ticks. Skips a spawn too far away to reach.
	 */
	private boolean digweedDue(Obs o)
	{
		if (o.digweedObject == -1)
		{
			return false;
		}
		long spawnedAt = lab.digweedSpawnAt();
		if (spawnedAt == 0)
		{
			spawnedAt = System.currentTimeMillis();
		}
		if (spawnedAt != digweedPlannedSpawn)
		{
			digweedPlannedSpawn = spawnedAt;
			int walkTicks = ticksToReach(o.digweedObject);
			int latest = DIGWEED_LIFE_TICKS - walkTicks - 3;
			if (latest < DIGWEED_MIN_DELAY_TICKS)
			{
				digweedPickAt = Long.MAX_VALUE;
				digweedDeadline = 0;
				log.info("[AutoMixology] DIGWEED too far to reach in time ({} ticks walk): skipping it", walkTicks);
				return false;
			}
			java.util.concurrent.ThreadLocalRandom r = java.util.concurrent.ThreadLocalRandom.current();
			double u = Math.pow((r.nextDouble() + r.nextDouble()) / 2.0, 1.2);
			int delay = DIGWEED_MIN_DELAY_TICKS + (int) Math.round(u * (latest - DIGWEED_MIN_DELAY_TICKS));
			digweedPickAt = spawnedAt + delay * 600L;
			digweedDeadline = spawnedAt + latest * 600L;
			log.info("[AutoMixology] DIGWEED grew: going for it after {} ticks (walk ~{} ticks, must leave by tick {})",
				delay, walkTicks, latest);
		}
		long now = System.currentTimeMillis();
		return now >= digweedPickAt && now <= digweedDeadline;
	}

	/** Ticks to walk to an object from here, assuming walking speed (1 tile a tick) to be safe. */
	private static int ticksToReach(int objectId)
	{
		WorldPoint me = Rs2Player.getWorldLocation();
		Rs2TileObjectModel obj = Microbot.getRs2TileObjectCache().query().withId(objectId).nearest();
		if (me == null || obj == null || obj.getWorldLocation() == null)
		{
			return 20;
		}
		return Math.min(40, me.distanceTo(obj.getWorldLocation()) + 1);
	}

	/** Banks unfinished potions no order is using right now (they'd get pulled into a station). */
	private void bankSpares(Map<Mix, Integer> spare)
	{
		status = "Banking spare potions " + spare;
		if (!Rs2Bank.isOpen())
		{
			if (Rs2Bank.openBank())
			{
				ok("bank");
			}
			else
			{
				fail("bank", "Can't open the bank chest");
			}
			return;
		}
		Map.Entry<Mix, Integer> e = spare.entrySet().iterator().next();
		Mix mix = e.getKey();
		int before = unfinishedInBag(mix);
		int id = idInBag(mix);
		if (id == -1)
		{
			return;
		}
		boolean sent = e.getValue() >= before ? Rs2Bank.depositAll(id) : Rs2Bank.depositOne(id);
		if (sent && sleepUntil(() -> unfinishedInBag(mix) < before, 3000))
		{
			ok("deposit");
			log.info("[AutoMixology] BANKED spare {} ({} were in the bag)", mix.code(), before);
		}
		else
		{
			fail("deposit", "Can't bank spare " + mix.displayName());
		}
	}

	/** New orders on the board (a hand-in, or the first read): start a fresh round. */
	private void syncRound(Obs o)
	{
		if (o.book.epoch() == roundEpoch)
		{
			return;
		}
		roundEpoch = o.book.epoch();
		processedIdx.clear();
		processing = null;
		roundComplete = false;
		if (!o.book.isEmpty())
		{
			log.info("[AutoMixology] ROUND orders {}", o.book.orders());
		}
	}

	/** The open order a busy station is working for (its modifier and mix), or null if none matches. */
	private Order orderInStation(Obs o, Modifier station)
	{
		Mix mix = o.stations.get(station);
		List<Order> orders = o.book.orders();
		for (int i = 0; i < orders.size(); i++)
		{
			Order order = orders.get(i);
			if (order.modifier() == station && order.mix() == mix
				&& !o.book.isFulfilled(i) && !processedIdx.contains(order.idx()))
			{
				return order;
			}
		}
		log.info("[AutoMixology] STATION {} holds {} for no open order", station.stationName(), mix);
		return null;
	}

	private static Modifier busyStation(Obs o)
	{
		for (Modifier m : Modifier.values())
		{
			if (o.stations.containsKey(m))
			{
				return m;
			}
		}
		return null;
	}

	/**
	 * A station holds a potion: keep it going and take its bonus clicks.
	 *
	 * Every click on a station is guarded by the plugin's own record of whether it holds a potion
	 * ({@link LabState#stationBusy}, updated by varbit events): a click on a station that has just
	 * finished pulls the next unfinished potion out of the bag into it.
	 */
	private void tendStation(Modifier m, Obs o)
	{
		Mix mix = o.stations.get(m);
		status = m.displayName() + " " + (mix != null ? mix.displayName() : "potion") + " at the " + m.stationName();

		if (!Rs2Player.isAnimating(WORKING_MS + 600))
		{
			// Not working at it (walked off, or the start click didn't take): click it to carry on.
			if (!lab.stationBusy(m.ordinal()))
			{
				return;
			}
			if (clickObject(m.stationObjectId()) && sleepUntil(() -> Rs2Player.isAnimating(), 3000))
			{
				ok("resume");
			}
			else
			{
				fail("resume", "The " + m.stationName() + " won't start");
			}
			return;
		}
		ok("resume");

		switch (m)
		{
			case HOMOGENOUS:
			case CRYSTALISED:
				watchForBonus(m);
				break;
			case CONCENTRATED:
				if (config.quickRetort())
				{
					// Same rule as the original plugin: only while the retort's progress is under 15, so the
					// clicking stops well before it finishes.
					spamClick(retortClicker, m.stationObjectId(),
						() -> lab.stationBusy(Modifier.CONCENTRATED.ordinal())
							&& retortProgress() > 0 && retortProgress() < 15
							&& lateClickIsHarmless(o));
				}
				break;
			default:
				break;
		}
	}

	/**
	 * A retort click that lands just after it finishes pulls the first unfinished potion in the bag into
	 * the retort. Harmless only if there is none, or it belongs to another open retort order.
	 */
	private boolean lateClickIsHarmless(Obs o)
	{
		Mix next = firstUnfinishedMix();
		if (next == null)
		{
			return true;
		}
		List<Order> orders = o.book.orders();
		for (int i = 0; i < orders.size(); i++)
		{
			Order order = orders.get(i);
			if (order.modifier() == Modifier.CONCENTRATED && order.mix() == next
				&& !o.book.isFulfilled(i) && !processedIdx.contains(order.idx())
				&& (processing == null || processing.idx() != order.idx()))
			{
				return true;
			}
		}
		return false;
	}

	private static int retortProgress()
	{
		return Microbot.getVarbitValue(VarbitID.MM_RETORT_PROGRESS);
	}

	/**
	 * Watches the agitator / alembic for its bonus window for up to 4 s, polling every 20 ms, and
	 * clicks as soon as it opens: the window closes at the station's next progress change, under a
	 * tick later, so a click 700 ms after the cue (1.0.9) was mistimed and cost progress.
	 *
	 * Alembic: one click per window (a mistimed one can be retried on a later window, per the wiki).
	 * Agitator: up to two clicks per window, one tick apart. Nothing once the station's bonus has landed.
	 * The pointer is glided onto the station ahead of the cue (natural path, no click); the bonus clicks
	 * are then quick clicks within a pixel of it, so nothing snaps.
	 */
	private void watchForBonus(Modifier m)
	{
		boolean alembic = m == Modifier.CRYSTALISED;
		if (alembic ? !config.quickAlembic() : !config.quickAgitator())
		{
			return;
		}
		SpamClicker clicker = alembic ? alembicClicker : agitatorClicker;
		int skillshot = alembic ? VarbitID.MM_LAB_HIT_SKILLSHOT_ALEMBIC : VarbitID.MM_LAB_HIT_SKILLSHOT_AGITATOR;
		int progressVarbit = alembic ? VarbitID.MM_ALEMBIC_PROGRESS : VarbitID.MM_AGITATOR_PROGRESS;
		long until = System.currentTimeMillis() + 4000;
		while (System.currentTimeMillis() < until && !Thread.currentThread().isInterrupted())
		{
			if (!lab.stationBusy(m.ordinal()) || shouldHoldInput() || Microbot.getVarbitValue(skillshot) != 0)
			{
				return;
			}
			boolean open = alembic ? lab.alembicWindowOpen() : lab.agitatorWindowOpen();
			if (!open && !clicker.isNearAnchor())
			{
				// Rest the pointer on the station ahead of the cue (natural path, no click), so the
				// bonus click itself only moves it a pixel or two.
				clicker.hoverOnto(m.stationObjectId());
			}
			int windowId = alembic ? lab.alembicWindowId() : lab.agitatorWindowId();
			if (open)
			{
				if (windowId != bonusWindowId || m != bonusStation)
				{
					bonusWindowId = windowId;
					bonusStation = m;
					bonusClicks = 0;
					bonusLastClick = 0;
				}
				int maxClicks = alembic ? 1 : 2;
				long now = System.currentTimeMillis();
				if (bonusClicks < maxClicks && now - bonusLastClick >= 560)
				{
					long cue = alembic ? lab.alembicCueAt() : lab.agitatorCueAt();
					if (clicker.click(m.stationObjectId(), true))
					{
						bonusClicks++;
						bonusLastClick = now;
						log.info("[AutoMixology] BONUS {} click {} at cue +{} ms (progress {})", m.stationName(), bonusClicks,
							now - cue, Microbot.getVarbitValue(progressVarbit));
					}
				}
			}
			sleep(20);
		}
	}

	private void pickDigweed(Obs o)
	{
		status = "Picking digweed";
		if (clickObject(o.digweedObject) && sleepUntil(() -> Rs2Inventory.hasItem(DIGWEED), 8000))
		{
			digweedFails = 0;
			return;
		}
		if (++digweedFails >= MAX_FAILS)
		{
			digweedEnabled = false;
			Microbot.log("[Auto Mixology] Couldn't pick digweed " + MAX_FAILS + " times: skipping it this session");
		}
	}

	/** Adds digweed to a potion an open order needs. Learns the potion's new item id if digweed changes it. */
	private void useDigweed(Mix mix, Obs o)
	{
		int potionId = idInBag(mix);
		if (potionId == -1)
		{
			return;
		}
		status = "Adding digweed to " + mix.displayName();
		Set<Integer> idsBefore = bagIds();
		if (Rs2Inventory.combine(DIGWEED, potionId) && sleepUntil(() -> !Rs2Inventory.hasItem(DIGWEED), 3000))
		{
			digweedFails = 0;
			for (int id : bagIds())
			{
				if (!idsBefore.contains(id) && mixOfUnfinished(id) == null && Mix.fromFinishedId(id) == null)
				{
					unfinishedAliases.put(id, mix);
					log.info("[AutoMixology] DIGWEED {} became item {}: tracking it as that mix", mix.displayName(), id);
				}
			}
			return;
		}
		if (++digweedFails >= MAX_FAILS)
		{
			digweedEnabled = false;
			Microbot.log("[Auto Mixology] Couldn't add digweed " + MAX_FAILS + " times: skipping it this session");
		}
	}

	/** Lever pulls with no potion taken that mean something is wrong (a mix needs at most 3). */
	private static final int MAX_PULLS_WITHOUT_TAKE = 9;

	private void makePotion(List<Order> toMake, Obs o)
	{
		// The game says which mix the vessel holds: if an order needs it, take it, whatever the slots decode to.
		if (o.vesselMix != null)
		{
			for (Order order : toMake)
			{
				if (order.mix() == o.vesselMix)
				{
					leverTarget = o.vesselMix;
					takeFromVessel(o.vesselMix, o);
					return;
				}
			}
		}
		List<Paste> slots = mixerMap.decodeSlots(o.mixerRaw);
		MixPlanner.Step step = MixPlanner.nextToMake(slots, toMake, leverTarget);
		if (step == null)
		{
			return;
		}
		Mix mix = step.order.mix();
		if (mix != leverTarget)
		{
			leverTarget = mix;
			leverSeq = 0;
			log.info("[AutoMixology] MAKE {} for order {}: {} in the bag, open orders need {}",
				mix.code(), step.order.idx() + 1, o.unfinished, toMake);
		}
		if (step.pulls == 0 && o.vesselMix == null)
		{
			// Slots decode to the mix but the game doesn't call it ready. Never click the vessel without
			// the ready flag (that's clicking an empty vessel). Give the flag a tick to catch up, then
			// overwrite (below).
			if (fullNotReadySince == 0)
			{
				fullNotReadySince = System.currentTimeMillis();
			}
			if (System.currentTimeMillis() - fullNotReadySince < 900)
			{
				return;
			}
		}
		fullNotReadySince = 0;
		// Decoded slots say it's there but the game names another mix: trust the game, overwrite.
		boolean forced = step.pulls == 0;
		if (pullsSinceTake >= MAX_PULLS_WITHOUT_TAKE)
		{
			stop("Pulled the levers " + pullsSinceTake + " times without a " + mix.displayName()
				+ " to take (vessel " + Arrays.toString(o.mixerRaw) + ", slots " + mixerMap.describe() + ")");
			return;
		}
		// A full vessel holding a mix no order wants (the game names it) is overwritten with the recipe.
		boolean fullOfOther = o.vesselMix != null;
		boolean overwrite = forced || fullOfOther || !MixPlanner.fits(slots, mix);
		Paste lever = overwrite
			? mix.recipe().get(Math.floorMod(leverSeq, MixPlanner.VESSEL_SIZE))
			: MixPlanner.nextLever(slots, mix, leverSeq);
		if (lever == null)
		{
			return;
		}
		boolean focused = pacer.focused();
		// Relaxed: one lever per loop, each waiting for the last to land (the earlier pace).
		List<Paste> chain = focused ? leverChain(slots, mix, overwrite, lever) : Collections.singletonList(lever);
		// Does this run of pulls finish the mix? Focused: go straight from the last lever to the vessel.
		boolean completes = focused && MixPlanner.holds(MixPlanner.afterPulls(slots, chain), mix);
		int landed = pullLevers(chain, mix, o, completes);
		if (overwrite)
		{
			leverSeq += landed;
		}
		if (completes && landed == chain.size())
		{
			takeWhenReady(mix, o);
		}
		else if (!focused && landed > 0)
		{
			settleUntil = System.currentTimeMillis() + Pacer.relaxedLeverGapMs();
		}
	}

	/**
	 * Right after the last pull lands: take the mix on the next tick. The pointer is already resting on
	 * the vessel (glided there after the last lever click), so this is a short move and a click.
	 */
	private void takeWhenReady(Mix mix, Obs o)
	{
		if (shouldHoldInput())
		{
			return;
		}
		if (!sleepUntilTrue(() -> readyMix() == mix, 20, 1200))
		{
			return; // not ready (yet): the next loop decides from what the vessel holds
		}
		leverTarget = mix;
		takeFromVessel(mix, o);
	}

	/**
	 * The levers still to pull for this mix, first one {@code first}: the missing recipe pastes when the
	 * vessel fits the recipe (order doesn't matter), else the rest of the recipe for an overwrite.
	 */
	private List<Paste> leverChain(List<Paste> slots, Mix mix, boolean overwrite, Paste first)
	{
		List<Paste> chain = new ArrayList<>(3);
		if (overwrite)
		{
			for (int i = Math.floorMod(leverSeq, MixPlanner.VESSEL_SIZE); i < MixPlanner.VESSEL_SIZE; i++)
			{
				chain.add(mix.recipe().get(i));
			}
		}
		else
		{
			Map<Paste, Integer> have = new EnumMap<>(Paste.class);
			for (Paste p : slots)
			{
				have.merge(p, 1, Integer::sum);
			}
			for (Paste p : mix.recipe())
			{
				int n = have.getOrDefault(p, 0);
				if (n > 0)
				{
					have.put(p, n - 1);
				}
				else
				{
					chain.add(p);
				}
			}
		}
		if (chain.isEmpty() || chain.get(0) != first)
		{
			chain.clear();
			chain.add(first);
		}
		return chain;
	}

	/**
	 * Pulls the levers in a row, one per tick: the first one (which may need a walk) and, once it lands,
	 * the next one at once (game tick +1) and the one after on the following tick, like a player clicking
	 * each lever as the last one goes down. Returns how many pulls landed (the vessel changed).
	 */
	private int pullLevers(List<Paste> chain, Mix mix, Obs o, boolean thenVessel)
	{
		if (!pullLever(chain.get(0), mix, o, thenVessel && chain.size() == 1))
		{
			return 0;
		}
		int landed = 1;
		if (chain.size() == 1)
		{
			return landed;
		}
		int[] before = readMixer();
		int base = lab.mixerPulls(); // pulls that landed so far (the first one included)
		int clicked = 0;
		for (int i = 1; i < chain.size(); i++)
		{
			if (shouldHoldInput() || Thread.currentThread().isInterrupted())
			{
				break;
			}
			if (i > 1 && !sleepUntilNextTick())
			{
				break;
			}
			Paste p = chain.get(i);
			status = "Mixing " + mix.displayName() + " (" + mix.code() + "): " + p.displayName();
			if (!clickObject(p.leverObjectId()))
			{
				fail("lever", "Can't reach the " + p.displayName() + " lever");
				break;
			}
			pullsSinceTake++;
			clicked++;
			if (thenVessel && i == chain.size() - 1)
			{
				// Last lever clicked: glide onto the vessel while the pull goes through.
				vesselHover.hoverOnto(ObjectID.MM_LAB_VESSEL);
			}
		}
		if (clicked == 0)
		{
			return landed;
		}
		// Count the pulls landing: the plugin counts the ticks on which the vessel changed.
		int want = clicked;
		sleepUntilTrue(() -> lab.mixerPulls() - base >= want, 20, 1200 + 700 * clicked);
		int[] last = {Math.min(lab.mixerPulls() - base, clicked)};
		landed += last[0];
		log.info("[AutoMixology] LEVERS {} for {}: {} of {} quick pulls landed, vessel {} -> {} (ready={})",
			chain.subList(1, chain.size()), mix.code(), last[0], clicked, Arrays.toString(before),
			Arrays.toString(readMixer()), lab.vesselReady());
		if (last[0] < clicked)
		{
			log.info("[AutoMixology] LEVERS {} pull(s) didn't land: carrying on from what the vessel holds", clicked - last[0]);
		}
		return landed;
	}

	/** Pulls one lever and waits for the vessel to change. True if the pull went through. */
	private boolean pullLever(Paste paste, Mix mix, Obs o, boolean thenVessel)
	{
		status = "Mixing " + mix.displayName() + " (" + mix.code() + "): " + paste.displayName();
		int[] before = o.mixerRaw.clone();
		boolean full = before[0] != 0 && before[1] != 0 && before[2] != 0;
		if (!clickObject(paste.leverObjectId()))
		{
			fail("lever", "Can't reach the " + paste.displayName() + " lever");
			return false;
		}
		pullsSinceTake++;
		if (thenVessel)
		{
			// Last lever clicked: glide onto the vessel while we walk over and pull it.
			vesselHover.hoverOnto(ObjectID.MM_LAB_VESSEL);
		}
		// Allow for the walk to the lever before the pull lands (2.4 s was too short: the late change
		// then got credited to the next pull).
		// Pulls land late after a walk (2.5-5 s seen): wait for the change while the player is still moving
		// or animating; give up only once they've stood idle for 1.5 s (or after 9 s).
		long[] idleSince = {0};
		boolean changed = sleepUntilTrue(() ->
		{
			if (!Arrays.equals(readMixer(), before))
			{
				return true;
			}
			boolean busy = Rs2Player.isMoving() || Rs2Player.isAnimating();
			long now = System.currentTimeMillis();
			if (busy)
			{
				idleSince[0] = 0;
			}
			else if (idleSince[0] == 0)
			{
				idleSince[0] = now;
			}
			return idleSince[0] != 0 && now - idleSince[0] > 1500;
		}, 20, 9000) && !Arrays.equals(readMixer(), before);
		int[] after = readMixer();
		log.info("[AutoMixology] LEVER {} for {}: vessel {} -> {} (ready={}, pull {} since take)",
			paste.displayName(), mix.code(), Arrays.toString(before), Arrays.toString(after),
			lab.vesselReady(), pullsSinceTake);
		if (!changed && !full)
		{
			// Filling an empty slot always changes the vessel; overwriting a slot with the same paste may not.
			fail("lever", "Lever pulls aren't changing the mixing vessel (out of " + paste.displayName() + " paste?)");
			return false;
		}
		ok("lever");
		// Slot values are confirmed in game (mox 1, aga 2, lye 3): no learning, a late pull can't corrupt them.
		return true;
	}

	private void takeFromVessel(Mix mix, Obs o)
	{
		if (readyMix() != mix)
		{
			// The game no longer says the vessel holds it (just taken, or the obs is a tick old): don't click.
			return;
		}
		status = "Taking " + mix.displayName() + " from the vessel";
		int before = o.unfinished.getOrDefault(mix, 0);
		int bagBefore = Rs2Inventory.count();
		if (!clickObject(ObjectID.MM_LAB_VESSEL))
		{
			fail("vessel", "Can't reach the mixing vessel");
			return;
		}
		if (sleepUntilTrue(() -> unfinishedInBag(mix) > before, 20, 3000))
		{
			ok("vessel");
			leverTarget = null;
			leverSeq = 0;
			pullsSinceTake = 0;
			log.info("[AutoMixology] TOOK {}: vessel now {}", mix.code(), Arrays.toString(readMixer()));
			if (!pacer.focused())
			{
				settleUntil = System.currentTimeMillis() + Pacer.relaxedAfterTakeMs();
			}
			return;
		}
		if (Rs2Inventory.count() > bagBefore)
		{
			log.warn("[AutoMixology] MIXER took a different potion than {}: slot map {} may be wrong, relearning", mix.code(), mixerMap.describe());
			fail("vessel", "The vessel keeps giving the wrong potion");
		}
		else
		{
			fail("vessel", "Can't take " + mix.displayName() + " from the vessel (not enough paste, or Herblore level too low?)");
		}
	}

	/**
	 * Starts this order's potion at its station: a plain left-click, which makes the station take the
	 * first unfinished potion in the bag (slot order). Only if that first potion isn't this order's mix
	 * does it use the right potion on the station instead. True once the station holds a potion.
	 */
	private boolean startProcessing(Order order)
	{
		Modifier m = order.modifier();
		Mix first = firstUnfinishedMix();
		if (first == null)
		{
			return false;
		}
		status = m.displayName() + " " + order.mix().displayName() + " at the " + m.stationName();
		boolean sent;
		if (first == order.mix())
		{
			sent = clickObject(m.stationObjectId());
		}
		else
		{
			log.info("[AutoMixology] SLOT first unfinished potion is {}, not {}: using it on the {} instead",
				first.code(), order.mix().code(), m.stationName());
			int itemId = idInBag(order.mix());
			sent = itemId != -1 && Rs2Inventory.useItemOnObject(itemId, m.stationObjectId());
		}
		if (!sent)
		{
			fail("station", "Can't reach the " + m.stationName());
			return false;
		}
		if (sleepUntil(() -> lab.stationBusy(m.ordinal()), 5000))
		{
			ok("station");
			Mix took = Mix.fromVarbit(lab.stationPotion(m.ordinal()));
			log.info("[AutoMixology] STARTED order {}: {}{}", order.idx() + 1, order,
				took != null && took != order.mix() ? " (station took " + took.code() + "!)" : "");
			return true;
		}
		if (Rs2Inventory.isItemSelected())
		{
			Rs2Inventory.deselect();
		}
		fail("station", "The " + m.stationName() + " won't take the potion");
		return false;
	}

	/** Bag full and a potion still has to be made: bank what no open order needs (junk, not potions). */
	private void makeRoom(Obs o)
	{
		Set<Mix> needed = neededMixes(o);
		if (!Rs2Inventory.contains(item -> !keepInBag(item.getId(), needed)))
		{
			stop("Bag full: every item in it is needed (make some room)");
			return;
		}
		status = "Banking spare potions to make room";
		if (!Rs2Bank.isOpen())
		{
			if (Rs2Bank.openBank())
			{
				ok("bank");
			}
			else
			{
				fail("bank", "Can't open the bank chest");
			}
			return;
		}
		Rs2Bank.depositAllExcept(item -> keepInBag(item.getId(), needed));
		if (sleepUntil(() -> Rs2Inventory.emptySlotCount() > 0, 3000))
		{
			ok("deposit");
			Rs2Bank.closeBank();
		}
		else
		{
			fail("deposit", "Can't bank spare potions");
		}
	}

	// =====================================================================================
	// RESTOCK: refine the lowest paste, fill the hopper, repeat

	private void restock(Obs o)
	{
		if (herbsToClean != null)
		{
			// The setting controls the next withdrawal. Finish the batch already in the bag.
			if (hasCleaningLevel(herbsToClean) && cleanHerbs(herbsToClean))
			{
				return;
			}
			herbsToClean = null;
			grimyHerbsRemaining = 0;
			nextHerbCleanActionAt = 0;
		}
		if (o.refinables > 0)
		{
			refine(o);
			return;
		}
		if (o.pasteInBag > 0)
		{
			if (pasteToBank)
			{
				bankStep(o, null);
				return;
			}
			if (Rs2Bank.isOpen())
			{
				Rs2Bank.closeBank();
				return;
			}
			fillHopper();
			return;
		}
		Paste target = pickTarget(o);
		if (target == null)
		{
			finishRestock(o);
			return;
		}
		bankStep(o, target);
	}

	/** Lowest hopper paste below the restock target, skipping pastes we're out of or that are full. */
	private Paste pickTarget(Obs o)
	{
		int to = restockTo();
		Paste best = null;
		for (Paste p : Paste.values())
		{
			if (exhausted.contains(p) || hopperFull.contains(p))
			{
				continue;
			}
			int h = o.hopper.get(p);
			if (h < to && (best == null || h < o.hopper.get(best)))
			{
				best = p;
			}
		}
		return best;
	}

	private int restockTo()
	{
		return Math.min(3000, Math.max(config.restockTo(), config.restockBelow() + 100));
	}

	private void finishRestock(Obs o)
	{
		if (Rs2Bank.isOpen())
		{
			Rs2Bank.closeBank();
			return;
		}
		for (Paste p : Paste.values())
		{
			if (!hopperFull.contains(p) && o.hopper.get(p) < config.restockBelow())
			{
				Herb herb = herbFor(p);
				String sources = config.pasteSource().describe(herb, canCleanGrimy(herb));
				stop("Out of " + p.displayName() + " paste: no usable " + sources + " in the bank");
				return;
			}
		}
		status = "Hoppers stocked";
		restockDone = true;
	}

	/**
	 * At the bank: deposit everything but potions and digweed (paste included), then take out the
	 * target paste if any is banked, else the selected herb or unf potion. A null target only deposits.
	 */
	private void bankStep(Obs o, Paste target)
	{
		if (!Rs2Bank.isOpen())
		{
			status = "Opening the bank";
			if (Rs2Bank.openBank())
			{
				ok("bank");
			}
			else
			{
				fail("bank", "Can't open the bank chest");
			}
			return;
		}
		Set<Mix> needed = neededMixes(o);
		if (Rs2Inventory.contains(item -> !keepInBag(item.getId(), needed)))
		{
			status = "Depositing";
			Rs2Bank.depositAllExcept(item -> keepInBag(item.getId(), needed));
			if (sleepUntil(() -> !Rs2Inventory.contains(item -> !keepInBag(item.getId(), needed)), 3000))
			{
				ok("deposit");
			}
			else
			{
				fail("deposit", "Can't deposit into the bank");
			}
			return;
		}
		pasteToBank = false;
		if (target == null)
		{
			return;
		}

		if (Rs2Bank.count(target.itemId()) > 0)
		{
			withdraw(target.itemId(), target.displayName() + " paste");
			return;
		}
		Herb herb = herbFor(target);
		PasteSource source = config.pasteSource();
		boolean includeGrimy = canCleanGrimy(herb);
		for (int id : source.itemIds(herb, includeGrimy))
		{
			if (Rs2Bank.count(id) > 0)
			{
				boolean grimy = id == herb.grimyId();
				if (grimy && !Rs2Bank.setWithdrawAsItem())
				{
					fail("withdraw", "Can't switch the bank to item withdrawal for " + herb.grimyName());
					return;
				}
				if (withdraw(id, herb.itemName(id)) && grimy)
				{
					herbsToClean = herb;
				}
				return;
			}
		}
		exhausted.add(target);
		log.info("[AutoMixology] RESTOCK no {} in the bank for {} paste (hopper {})",
			source.describe(herb, includeGrimy), target.displayName(), o.hopper.get(target));
	}

	private boolean withdraw(int itemId, String name)
	{
		status = "Withdrawing " + name;
		if (Rs2Bank.withdrawAll(itemId) && sleepUntil(() -> Rs2Inventory.hasItem(itemId), 3000))
		{
			ok("withdraw");
			return true;
		}
		fail("withdraw", "Can't withdraw " + name);
		return false;
	}

	private boolean canCleanGrimy(Herb herb)
	{
		return config.cleanGrimyHerbs() && config.pasteSource() != PasteSource.UNF && hasCleaningLevel(herb);
	}

	private static boolean hasCleaningLevel(Herb herb)
	{
		return Rs2Player.getBoostedSkillLevel(Skill.HERBLORE) >= herb.cleanLevel();
	}

	/** Start cleaning once and let the game finish the batch while the inventory count drops. */
	private boolean cleanHerbs(Herb herb)
	{
		int id = herb.grimyId();
		int remaining = Rs2Inventory.itemQuantity(id);
		long now = System.currentTimeMillis();
		if (remaining < grimyHerbsRemaining)
		{
			grimyHerbsRemaining = remaining;
			nextHerbCleanActionAt = now + (remaining == 0 ? Rs2Random.between(1200, 2800) : Rs2Random.between(5000, 8000));
			ok("clean");
		}
		if (remaining == 0)
		{
			status = "Herbs cleaned";
			return now < nextHerbCleanActionAt;
		}
		if (Rs2Bank.isOpen())
		{
			if (Rs2Bank.closeBank())
			{
				ok("closeBank");
			}
			else
			{
				fail("closeBank", "Can't close the bank to clean herbs");
			}
			return true;
		}
		status = "Cleaning " + herb.grimyName() + " (" + remaining + " left)";
		if (now >= nextHerbCleanActionAt)
		{
			if (grimyHerbsRemaining > 0)
			{
				fail("clean", "Can't clean " + herb.grimyName());
				if (getCurrentState() == State.STOPPED)
				{
					return true;
				}
			}
			grimyHerbsRemaining = remaining;
			nextHerbCleanActionAt = now + Rs2Random.between(5000, 8000);
			Rs2Inventory.interact(id, "Clean");
		}
		return true;
	}

	private void refine(Obs o)
	{
		if (Rs2Bank.isOpen())
		{
			Rs2Bank.closeBank();
			return;
		}
		status = "Refining (" + o.refinables + " left)";
		if (Rs2Player.isAnimating(1200))
		{
			if (config.quickRefine())
			{
				spamClick(refinerClicker, ObjectID.MM_LAB_MILL, () -> refinablesInBag() > 0);
			}
			return;
		}
		int before = o.refinables;
		if (clickObject(ObjectID.MM_LAB_MILL)
			&& sleepUntil(() -> Rs2Player.isAnimating() || refinablesInBag() < before, 4000))
		{
			ok("refine");
		}
		else
		{
			fail("refine", "The refiner won't take your herbs");
		}
	}

	/** Spam-click rhythm, in clicks per minute (one click every 194-211 ms). */
	private static final int SPAM_CPM_MIN = 285;
	private static final int SPAM_CPM_MAX = 310;

	/**
	 * A 6-10 s burst of clicks on one object (the refiner, the retort) at 285-310 clicks a minute, all
	 * within 1 px of one spot. The rate random-walks inside that range, every click adds its own jitter
	 * (sd 8 ms) and ~3% of clicks get a 30-100 ms hesitation (simulated: gaps 186-316 ms, 98% of bursts
	 * average 286-309/min). The first click glides onto the spot; the rest are quick clicks timed against
	 * the clock. Stops when {@code keepGoing} turns false or you take the mouse.
	 */
	private void spamClick(SpamClicker clicker, int objectId, java.util.function.BooleanSupplier keepGoing)
	{
		java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
		double cpm = SPAM_CPM_MIN + rnd.nextDouble() * (SPAM_CPM_MAX - SPAM_CPM_MIN);
		long minGap = Math.round(60_000.0 / (SPAM_CPM_MAX + 12));
		long maxGap = Math.round(60_000.0 / (SPAM_CPM_MIN - 8));
		long end = System.currentTimeMillis() + Rs2Random.between(6000, 10000);
		boolean first = true;
		while (System.currentTimeMillis() < end && !Thread.currentThread().isInterrupted())
		{
			if (shouldHoldInput() || !keepGoing.getAsBoolean())
			{
				return;
			}
			long clickAt = System.currentTimeMillis();
			if (!clicker.click(objectId, !first))
			{
				// Not clickable where it was (off screen / covered): one normal click, which turns the camera.
				clicker.reset();
				clickObject(objectId);
				return;
			}
			first = false;
			cpm += rnd.nextGaussian() * 3.5;
			if (cpm < SPAM_CPM_MIN || cpm > SPAM_CPM_MAX)
			{
				cpm = Math.max(SPAM_CPM_MIN, Math.min(SPAM_CPM_MAX, cpm)) - Math.signum(cpm - (SPAM_CPM_MIN + SPAM_CPM_MAX) / 2.0) * rnd.nextDouble() * 4;
			}
			long gap = Math.max(minGap, Math.min(maxGap, Math.round(60_000.0 / (cpm + 4) + rnd.nextGaussian() * 8)));
			if (rnd.nextDouble() < 0.03)
			{
				gap += rnd.nextInt(30, 101);
			}
			long wait = clickAt + gap - System.currentTimeMillis();
			if (wait > 0)
			{
				sleep((int) wait);
			}
		}
	}

	/** Puts the bag's paste in the hopper. Paste that won't go in means that hopper is full: bank it. */
	private void fillHopper()
	{
		status = "Filling the hopper";
		if (!clickObject(ObjectID.MM_LAB_HOPPER))
		{
			fail("hopper", "Can't reach the hopper");
			return;
		}
		if (sleepUntil(() -> pasteInBag() == 0, 6000))
		{
			ok("hopper");
			antibanBreather();
			return;
		}
		for (Paste p : Paste.values())
		{
			if (Rs2Inventory.itemQuantity(p.itemId()) > 0)
			{
				hopperFull.add(p);
			}
		}
		pasteToBank = true;
		log.info("[AutoMixology] RESTOCK hopper full for {}: banking the rest", hopperFull);
	}

	// =====================================================================================
	// HAND_IN

	private void handIn(Obs o)
	{
		if (Rs2Bank.isOpen())
		{
			Rs2Bank.closeBank();
			return;
		}
		status = "Handing in";
		int epoch = o.book.epoch();
		int bagBefore = Rs2Inventory.count();
		if (!clickObject(ObjectID.MM_LAB_CONVEYOR))
		{
			fail("conveyor", "Can't reach the conveyor belt");
			return;
		}
		long clickedAt = System.currentTimeMillis();
		// While walking to the belt: glide the pointer onto the middle lever (all three are side by side),
		// so the first pull after the hand-in is a short move instead of a trip across the screen...
		if (pacer.focused())
		{
			leverHover.hoverOnto(ObjectID.MM_LAB_SWITCH_AGA);
		}
		// ...and check the camera without moving it (read only). Only if something's off does BREW fix it.
		if (!cameraCheckDue && System.currentTimeMillis() >= cameraRetryAt && !LabCamera.notVisible().isEmpty())
		{
			cameraCheckDue = true;
		}
		// Poll every 20 ms: the new orders (epoch) land at the end of the deposit tick, and BREW pulls the
		// first lever on the very next loop.
		if (!sleepUntilTrue(() -> lab.book().epoch() != epoch || Rs2Inventory.count() < bagBefore, 20, 6000))
		{
			fail("conveyor", "The conveyor belt didn't take the potions");
			return;
		}
		if (lab.book().epoch() == epoch)
		{
			// The bag emptied first: the new orders follow within a tick or two.
			sleepUntilTrue(() -> lab.book().epoch() != epoch, 20, 1800);
		}
		ok("conveyor");
		log.info("[AutoMixology] HANDED IN after {} ms (new orders {})", System.currentTimeMillis() - clickedAt,
			lab.book().epoch() != epoch ? "in" : "not in yet");
		lab.clearFulfilled();
		handInLeftovers = false;
		handIns++;
		handInDone = true;
		roundComplete = false;
		if (!pacer.focused())
		{
			// Relaxed: a breather after the hand-in, and maybe an antiban pause (the earlier pace).
			settleUntil = System.currentTimeMillis() + Pacer.relaxedAfterHandInMs();
			antibanBreather();
		}
		// Focused: no settle and no antiban pause here, straight back to the levers.
	}

	// =====================================================================================
	// observation

	/** Everything the guards and phases decide from, read once per tick. Immutable. */
	static final class Obs
	{
		final boolean inLab;
		final OrderBook book;
		final Map<Paste, Integer> hopper;
		final Map<Paste, Integer> points;
		final int[] mixerRaw;
		/** The mix the vessel holds right now per the game (MM_LAB_VESSEL_READY), or null. */
		final Mix vesselMix;
		/** Stations holding a potion right now, with its mix (absent = empty). */
		final Map<Modifier, Mix> stations;
		final Map<Mix, Integer> unfinished;
		final int finished;
		final int refinables;
		final int pasteInBag;
		final boolean hasDigweed;
		final int freeSlots;
		final int digweedObject;
		final int retortProgress;
		final boolean agitatorBonusDone;
		final boolean alembicBonusDone;

		Obs(boolean inLab, OrderBook book, Map<Paste, Integer> hopper, Map<Paste, Integer> points, int[] mixerRaw, Mix vesselMix,
			Map<Modifier, Mix> stations, Map<Mix, Integer> unfinished, int finished, int refinables, int pasteInBag,
			boolean hasDigweed, int freeSlots, int digweedObject, int retortProgress,
			boolean agitatorBonusDone, boolean alembicBonusDone)
		{
			this.inLab = inLab;
			this.book = book;
			this.hopper = hopper;
			this.points = points;
			this.mixerRaw = mixerRaw;
			this.vesselMix = vesselMix;
			this.stations = stations;
			this.unfinished = unfinished;
			this.finished = finished;
			this.refinables = refinables;
			this.pasteInBag = pasteInBag;
			this.hasDigweed = hasDigweed;
			this.freeSlots = freeSlots;
			this.digweedObject = digweedObject;
			this.retortProgress = retortProgress;
			this.agitatorBonusDone = agitatorBonusDone;
			this.alembicBonusDone = alembicBonusDone;
		}
	}

	private Obs observe()
	{
		WorldPoint me = Rs2Player.getWorldLocation();
		boolean nearVessel = me != null && me.getPlane() == VESSEL_TILE.getPlane() && me.distanceTo(VESSEL_TILE) <= LAB_RADIUS;
		boolean inLab = nearVessel || Rs2Widget.isWidgetVisible(InterfaceID.MM_OVERLAY, 0);

		Map<Paste, Integer> hopper = new EnumMap<>(Paste.class);
		Map<Paste, Integer> points = new EnumMap<>(Paste.class);
		for (Paste p : Paste.values())
		{
			hopper.put(p, Microbot.getVarbitValue(p.hopperVarbit()));
			points.put(p, Microbot.getVarbitPlayerValue(p.pointsVarp()));
		}

		Map<Modifier, Mix> stations = new EnumMap<>(Modifier.class);
		for (Modifier m : Modifier.values())
		{
			// The plugin's varbit events: the cached getVarbitValue still shows a finished potion a tick later.
			Mix mix = Mix.fromVarbit(lab.stationPotion(m.ordinal()));
			if (mix != null)
			{
				stations.put(m, mix);
			}
		}

		Map<Mix, Integer> unfinished = new EnumMap<>(Mix.class);
		int finished = 0;
		int refinables = 0;
		int paste = 0;
		boolean digweed = false;
		for (Rs2ItemModel item : Rs2Inventory.all())
		{
			int id = item.getId();
			Mix u = mixOfUnfinished(id);
			if (u != null)
			{
				unfinished.merge(u, 1, Integer::sum);
			}
			else if (Mix.fromFinishedId(id) != null)
			{
				finished++;
			}
			else if (Herb.isRefinable(id))
			{
				refinables++;
			}
			else if (Paste.fromItemId(id) != null)
			{
				paste += item.getQuantity();
			}
			else if (id == DIGWEED)
			{
				digweed = true;
			}
		}

		int digweedObject = -1;
		for (int i = 0; i < DIGWEED_READY_VARBITS.length; i++)
		{
			if (Microbot.getVarbitValue(DIGWEED_READY_VARBITS[i]) == 1)
			{
				digweedObject = DIGWEED_OBJECTS[i];
				break;
			}
		}

		return new Obs(inLab, lab.book(), hopper, points, readMixer(),
			readyMix(), stations, unfinished, finished, refinables, paste,
			digweed, Rs2Inventory.emptySlotCount(), digweedObject,
			Microbot.getVarbitValue(VarbitID.MM_RETORT_PROGRESS),
			Microbot.getVarbitValue(VarbitID.MM_LAB_HIT_SKILLSHOT_AGITATOR) != 0,
			Microbot.getVarbitValue(VarbitID.MM_LAB_HIT_SKILLSHOT_ALEMBIC) != 0);
	}

	/**
	 * The mix the vessel holds right now, or null. MM_LAB_VESSEL_READY keeps its old value after the
	 * potion is taken (the slots go to 0, the flag doesn't), so a full vessel needs both.
	 */
	private Mix readyMix()
	{
		int[] m = lab.mixer();
		if (m[0] == 0 || m[1] == 0 || m[2] == 0)
		{
			return null;
		}
		return Mix.fromVarbit(lab.vesselReady());
	}

	/** The vessel's three slots, from the plugin's varbit events (current to the tick). */
	private int[] readMixer()
	{
		return lab.mixer();
	}


	// =====================================================================================
	// helpers

	private Mix mixOfUnfinished(int itemId)
	{
		Mix m = Mix.fromUnfinishedId(itemId);
		return m != null ? m : unfinishedAliases.get(itemId);
	}

	private int unfinishedInBag(Mix mix)
	{
		int n = 0;
		for (Rs2ItemModel item : Rs2Inventory.all())
		{
			if (mixOfUnfinished(item.getId()) == mix)
			{
				n++;
			}
		}
		return n;
	}

	/** An item id in the bag holding this mix, digweed-boosted ones first; -1 if none. */
	private int idInBag(Mix mix)
	{
		for (Map.Entry<Integer, Mix> e : unfinishedAliases.entrySet())
		{
			if (e.getValue() == mix && Rs2Inventory.hasItem(e.getKey()))
			{
				return e.getKey();
			}
		}
		return Rs2Inventory.hasItem(mix.unfinishedId()) ? mix.unfinishedId() : -1;
	}

	private static int refinablesInBag()
	{
		return Rs2Inventory.count(item -> Herb.isRefinable(item.getId()));
	}

	private static int pasteInBag()
	{
		int n = 0;
		for (Paste p : Paste.values())
		{
			n += Rs2Inventory.itemQuantity(p.itemId());
		}
		return n;
	}

	private static Set<Integer> bagIds()
	{
		Set<Integer> ids = new HashSet<>();
		for (Rs2ItemModel item : Rs2Inventory.all())
		{
			ids.add(item.getId());
		}
		return ids;
	}

	/** Mixes some open order still needs a potion of (spares of other mixes may be banked). */
	private static Set<Mix> neededMixes(Obs o)
	{
		Set<Mix> needed = EnumSet.noneOf(Mix.class);
		for (Order order : o.book.openOrders())
		{
			needed.add(order.mix());
		}
		return needed;
	}

	/** Items that stay in the bag at the bank: potions an open order needs, finished potions, digweed. */
	private boolean keepInBag(int itemId, Set<Mix> neededMixes)
	{
		Mix u = mixOfUnfinished(itemId);
		if (u != null)
		{
			return neededMixes.contains(u);
		}
		return Mix.fromFinishedId(itemId) != null || itemId == DIGWEED;
	}

	private Herb herbFor(Paste paste)
	{
		switch (paste)
		{
			case MOX:
				return config.moxHerb().herb();
			case AGA:
				return config.agaHerb().herb();
			case LYE:
			default:
				return config.lyeHerb().herb();
		}
	}

	private static boolean clickObject(int objectId)
	{
		return Microbot.getRs2TileObjectCache().query().withId(objectId).interact();
	}

	private void ok(String key)
	{
		fails.remove(key);
	}

	/** Counts a failed action; the MAX_FAILS-th in a row stops the script with {@code reason}. */
	private void fail(String key, String reason)
	{
		int n = fails.merge(key, 1, Integer::sum);
		log.info("[AutoMixology] FAIL {} ({}/{}): {}", key, n, MAX_FAILS, reason);
		if (n >= MAX_FAILS)
		{
			stop(reason);
		}
	}

	private void stop(String reason)
	{
		stopReason = reason;
		status = reason;
		Microbot.log("[Auto Mixology] Stopped: " + reason);
		forceState(State.STOPPED, reason);
	}

	// =====================================================================================
	// overlay accessors

	public String getPace()
	{
		long left = pacer.remainingMs();
		return left < 0 ? null : pacer.pace().displayName + " (" + (left / 60_000) + "m " + (left / 1000 % 60) + "s)";
	}

	public boolean isFocused()
	{
		return pacer.focused();
	}

	public String getStatus()
	{
		return status;
	}

	public String getStopReason()
	{
		return stopReason;
	}

	public int getHandIns()
	{
		return handIns;
	}

	public String getMixerMap()
	{
		return mixerMap.describe();
	}

	public Duration getRunTime()
	{
		Instant s = startedAt;
		return s == null ? Duration.ZERO : Duration.between(s, Instant.now());
	}

	/** Latest observation, or null before the first one. */
	Obs getObs()
	{
		return obs;
	}

	/** Resin points per paste at the first observation in the lab, or null. */
	public Map<Paste, Integer> getStartPoints()
	{
		return startPoints;
	}
}
