package net.runelite.client.plugins.microbot.emirsarena;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.GameState;
import net.runelite.api.Skill;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.statemachine.StateMachineScript;
import net.runelite.client.plugins.microbot.statemachine.Transition;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.breakhandler.breakhandlerv2.BreakHandlerV2State;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.grandexchange.Rs2GrandExchange;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.security.LoginIndex;
import net.runelite.client.plugins.microbot.util.security.LoginManager;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.util.Text;
import net.runelite.http.api.worlds.World;
import net.runelite.http.api.worlds.WorldResult;
import net.runelite.http.api.worlds.WorldType;

import javax.inject.Singleton;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.runelite.client.plugins.microbot.util.Global.sleep;
import static net.runelite.client.plugins.microbot.util.Global.sleepUntil;

/**
 * Emir's Arena 0.2.
 * Scenes: START (optional GE bank run) -> QUEUE -> AWAIT_OFFER -> GO_TO_STAGING -> STAGING -> ARENA
 * -> AFTER_FIGHT -> QUEUE ... -> DONE.
 * Control model (operator): the bot only takes control when something is true (offer, prep room, duel).
 * While signed up and waiting it lets go: mostly AFK, now and then a small fidget.
 * Timers only ever declare a failure (no-show, stuck), never success.
 */
@Slf4j
@Singleton
public class EmirsArenaScript extends StateMachineScript<EmirsArenaScript.State>
{
	enum State { START, QUEUE, AWAIT_OFFER, GO_TO_STAGING, STAGING, ARENA, AFTER_FIGHT, DONE }

	// Ids scouted live on 2026-12-14 (client 2.6.74).
	private static final int PANEL = 762;          // PvP Arena / 1v1 Duels panel
	private static final int PANEL_TITLE = 1;      // "PvP Arena" or "1v1 Duels"
	private static final int PANEL_SWITCH_WORLD = 9;
	private static final int PANEL_LEFT_BUTTON = 12;  // "Options" / "Sign up"
	private static final int PANEL_RIGHT_BUTTON = 13; // "Find" / "Discard" / "Leave"
	private static final int GROUPING_TAB = 76;
	private static final int CHAT_CHANNEL_PANEL = 707;       // 0.3.8: the Chat-channel side panel (its sub-tabs sit on top)
	private static final int CHAT_CHANNEL_GROUPING_TAB = 5;  // 0.3.8: the "Grouping" sub-tab button (4th icon)
	private static final int GROUPING_PVP_BUTTON = 2; // "PvP Arena options" -> Open
	private static final int REGION = 759;            // PvP Arena Options: "Preferred fight location"
	private static final int REGION_CLOSE = 3;
	private static final int REGION_TICK_ON = 8380;   // green tick on the current pick (8378 = empty)
	private static final int STAGING_INFO = 766;     // "While you wait for opponents to gather..."
	private static final int STAGING_INFO_TEXT = 4;

	private static final int SUPPLIES = 44928;  // "Staging area supplies" - Use
	private static final int STEPS = 44926;     // "Staging area steps" - Use
	private static final int GATEWAY = 44931;   // "Gateway" - Leave
	private static final int PORTAL = 44932;    // "Portal" - Exit

	// Lobby is not instanced, so plain coordinates are safe here.
	private static final WorldPoint CAMP = new WorldPoint(3360, 3272, 0);
	private static final int CAMP_RADIUS = 14;
	private static final int EMIRS_AREA_RADIUS = 70; // gate + shop + camp

	private static final Pattern OFFER_WORLD = Pattern.compile("A Duel awaits you! Come to world (\\d+)");
	private static final Pattern POINTS = Pattern.compile("earned you (\\d+) Arena Reward Points");

	private static final Predicate<Rs2ItemModel> DUELING_RING =
		i -> i != null && i.getName() != null && norm(i.getName()).startsWith("ring of dueling(");
	private static final Predicate<Rs2ItemModel> WEALTH_RING =
		i -> i != null && i.getName() != null && norm(i.getName()).startsWith("ring of wealth (");

	// Stuck watchdog.
	private static final long STUCK_MS = 180_000;
	private static final long STAGING_HARD_CAP_MS = 240_000;
	private static final long ARENA_HARD_CAP_MS = 360_000;
	private static final int MAX_FAILURES = 5;

	private EmirsArenaConfig config;
	private Pacing persona = new Pacing(); // pacing: Microbot anti-ban + gaussian waits

	// Run log: the bot's diary (expected vs actual). Takeover = operator grabbed the mouse/keys.
	private final EmirsArenaRunLog runLog = new EmirsArenaRunLog();
	private boolean humanWasIn;
	private boolean pausedWas;
	// Login rule (operator, 2026-12-15): first thing, is the player logged in? No -> press login and wait until logged in.
	// Yes -> carry on to the account number and the rest. Exception: after the points goal we logged out on purpose.
	private boolean wasLoggedIn;           // last tick's answer, to notice a fresh login
	private long lastLoginPressMs;         // when we last pressed login
	private int loginTries;                // presses since the last successful login; 5 -> stop and say why
	private static final int MAX_LOGIN_TRIES = 5;
	private static final long LOGIN_RETRY_MS = 25_000; // give one press this long to land before pressing again
	private int lastWorld;                 // the world we were on while logged in; first choice when logging back in
	// World fail-safes (operator, 2026-12-15): never log into a world that is free-to-play (ranked Emir's needs members),
	// PvP, Bounty Hunter, or anything that starts a new character (Deadman, Leagues/seasonal, Tournament, Fresh Start,
	// Beta, speedrunning, Last Man Standing, no-save), and never a total-level world: the account's total is unknown
	// before login. Also skipped: high risk, legacy/EoC-only, full worlds.
	private static final java.util.EnumSet<WorldType> BAD_WORLD_TYPES = java.util.EnumSet.of(
		WorldType.PVP, WorldType.HIGH_RISK, WorldType.BOUNTY, WorldType.SKILL_TOTAL,
		WorldType.DEADMAN, WorldType.SEASONAL, WorldType.TOURNAMENT, WorldType.FRESH_START_WORLD,
		WorldType.BETA_WORLD, WorldType.QUEST_SPEEDRUNNING, WorldType.LAST_MAN_STANDING, WorldType.NOSAVE_MODE,
		WorldType.LEGACY_ONLY, WorldType.EOC_ONLY);
	private volatile boolean verifyQueue;   // re-check the sign-up before trusting it (after pause / takeover)
	private long panelHiddenSince;
	private State current = State.START;

	// Facts reported by chat (written on the client thread, read by the script thread).
	private volatile Integer offerWorld;          // offer on another world
	private volatile boolean offerHere;           // offer on this world
	private volatile boolean offerGone;           // "no longer gathering fighters"
	private volatile boolean fightOver;           // points line seen while in the arena (log/receipt only)
	private volatile boolean died;                // "Oh dear, you are dead!" -> the only thing that unlocks the portal
	private volatile String lastChatLogged = "";
	private volatile boolean duelCancelled;       // "The Duel has been cancelled because the opponent took too long to arrive."
	private String lastOptionsLogged = "";
	private volatile boolean hopRefused;          // "Please finish what you're doing..."

	@Getter private volatile int pointsGained;
	@Getter private volatile int duels;
	private volatile long sessionStartMs;

	/** For the overlay clock: time since the plugin was switched on (0 before the first start). */
	private volatile long sessionEndMs;

	long getRuntimeMs()
	{
		if (sessionStartMs == 0) return 0;
		return (sessionEndMs > 0 ? sessionEndMs : System.currentTimeMillis()) - sessionStartMs;
	}
	@Getter private volatile String status = "Starting";

	private long stateEnteredAt;
	private int failures;
	private boolean reacted;          // human reaction delay already taken in this scene
	private int hopAttempts;

	// Staging.
	private boolean readied;
	private long readiedAt;
	private long waitLimitMs;

	// Arena.
	private int lastHp = -1;
	private long leftArenaAt;         // 0.3.5: keep logging unknown game lines for a while after the arena (pay message)
	private boolean gaveUpLeaving;    // 0.3.5: gate retried too often this fight -> stop clicking, wait to die (Portal path)
	private static final long POST_ARENA_CHAT_MS = 15_000;

	// Queue / waiting.
	private long lastPanelClickAt;
	private long findSeenSince;       // "PvP Arena / Find" seen continuously since
	private long droppedSince;        // "not signed up" seen continuously since
	private long nextFidgetAt;
	private long nextStrollAt;        // camp stroll inside operator's box while waiting
	// operator's walk box (scouted 2026-12-15): x 3364-3371, y 3267-3276, ground floor.
	private static final int BOX_X1 = 3364, BOX_X2 = 3371, BOX_Y1 = 3267, BOX_Y2 = 3276;
	private long peekReturnAt;        // when to come back from a tab peek
	private static final long PANEL_LOAD_GRACE_MS = 8000;

	// Start scene.
	private boolean banked;
	private boolean teleported;
	private boolean startedAtGe;   // decides the ring-of-wealth trip home at the goal
	private boolean ringsStocked;  // 0.3.7: GE top-up of both rings done (or not needed) this start
	private long coinsAsked;       // 0.3.9: coins requested from the bank this restock (ask once, then wait)
	// 0.3.7 money rules for the ring top-up (operator: "we need GE access for this script"; top up to 10 of each).
	private static final String DUELING_8 = "Ring of dueling(8)";
	private static final String WEALTH_5 = "Ring of wealth (5)";
	private static final int DUELING_CAP = 6_000;    // coins per ring, hard ceiling whatever the market says
	private static final int WEALTH_CAP = 40_000;
	private static final int GE_FILL_WAIT_MS = 45_000;
	private boolean invDeposited;
	private boolean wornDeposited;
	private boolean regionChecked;  // fight region verified this session

	// Loop guard: one action repeated too often inside one scene = drift (A,B,A,B counts too). Stop, don't keep clicking.
	private final java.util.Map<String, Integer> actCounts = new java.util.HashMap<>();
	private static final int MAX_SAME_ACT = 6;

	public boolean run(EmirsArenaConfig config)
	{
		this.config = config;
		resetSession();
		if (config.runLog())
		{
			runLog.open(EmirsArenaPlugin.version + " [public pacing]");
			runLog.line("SETTINGS", "goal " + config.pointsGoal() + ", wait limit " + config.waitLimit()
				+ "s, fidgets " + config.idleFidgets());
		}
		mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
			try
			{
				if (!Microbot.isLoggedIn())
				{
					// Logged out / loading / hopping: the stuck clock pauses (0.2.1 died this way at login).
					stateEnteredAt = System.currentTimeMillis();
					if (current == State.DONE)
					{
						stopWithMessage("Points goal reached (" + pointsGained + " points). Logged out.");
						return;
					}
					wasLoggedIn = false;
					pressLoginIfNeeded();
					return;
				}
				if (!wasLoggedIn)
				{
					wasLoggedIn = true;
					if (loginTries > 0)
					{
						// We pressed login and the game let us in. Re-bind the pacing (the profile may be another
						// account) and go back to signing up from scratch: the old scene is gone.
						runLog.line("OK", "LOGIN: logged in after " + loginTries + (loginTries == 1 ? " press" : " presses"));
						loginTries = 0;
						persona = new Pacing();
						if (current != State.START) force(State.QUEUE, "logged back in");
						verifyQueue = true;
					}
				}
				int w = Rs2Player.getWorld();
				if (w > 300) lastWorld = w;
				if (!persona.loaded)
				{
					persona.load(Microbot.getClient().getAccountHash());
					if (persona.loaded) runLog.line("PACING", persona.describe());
				}
				boolean paused = Microbot.pauseAllScripts.get();
				if (paused != pausedWas)
				{
					pausedWas = paused;
					runLog.line(paused ? "PAUSED" : "RESUMED", "Microbot pause button, in " + current);
					if (!paused) freshLook("unpause"); // operator (0.3.8): "if player presses unpause, check the state of things"
				}
				if (paused)
				{
					stateEnteredAt = System.currentTimeMillis(); // a pause is not being stuck
					return;
				}
				boolean human = InputArbiter.isHuman();
				if (human != humanWasIn)
				{
					humanWasIn = human;
					runLog.line("HUMAN", human ? "you took over -> bot paused"
						: "you let go -> bot resumed in " + current);
					if (!human) freshLook("takeover ended");
				}
				step();
			}
			catch (Exception ex)
			{
				log.error("[Emir's Arena] loop error", ex);
			}
		}, 0, 600, TimeUnit.MILLISECONDS);
		return true;
	}

	private void resetSession()
	{
		clearRound();
		persona = new Pacing();
		pointsGained = 0;
		sessionStartMs = System.currentTimeMillis();
		sessionEndMs = 0;
		duels = 0;
		failures = 0;
		banked = false;
		ringsStocked = false;
		coinsAsked = 0;
		teleported = false;
		startedAtGe = false;
		invDeposited = false;
		wornDeposited = false;
		regionChecked = false;
		actCounts.clear();
		humanWasIn = false;
		current = State.START;
		stateEnteredAt = System.currentTimeMillis();
		status = "Starting";
	}

	private void clearRound()
	{
		offerWorld = null;
		offerHere = false;
		offerGone = false;
		fightOver = false;
		died = false;
		duelCancelled = false;
		hopRefused = false;
		readied = false;
		reacted = false;
		hopAttempts = 0;
		lastHp = -1;
		findSeenSince = 0;
		droppedSince = 0;
		peekReturnAt = 0;
		nextFidgetAt = 0;
		nextStrollAt = 0;
	}

	void onSettingChanged(String key, String value)
	{
		runLog.line("SETTINGS", key + " -> " + value);
		if ("worldRegion".equals(key)) regionChecked = false; // re-check before the next Find
	}

	@Override
	public void shutdown()
	{
		super.shutdown();
		if (sessionStartMs > 0 && sessionEndMs == 0) sessionEndMs = System.currentTimeMillis(); // freeze the overlay clock
		runLog.line("TOTAL", pointsGained + " points, " + duels + " duels");
		runLog.close();
		status = "Stopped";
	}

	// ---------------------------------------------------------------- chat receipts

	void onGameMessage(String raw)
	{
		String msg = Text.removeTags(raw);
		Matcher m = OFFER_WORLD.matcher(msg);
		if (m.find())
		{
			offerWorld = Integer.parseInt(m.group(1));
			offerHere = false;
			offerGone = false;
			runLog.line("OFFER", "world " + offerWorld + " (we are on " + Rs2Player.getWorld() + ")");
			return;
		}
		if (msg.startsWith("A Duel awaits you! Come to the staging area"))
		{
			offerHere = true;
			offerWorld = null;
			offerGone = false;
			runLog.line("OFFER", "this world");
			return;
		}
		if (msg.contains("no longer gathering fighters"))
		{
			offerGone = true;
			runLog.line("CHAT", "offer expired");
			return;
		}
		if (msg.startsWith("Please finish what you're doing"))
		{
			hopRefused = true;
			runLog.line("CHAT", "hop refused by the game");
			return;
		}
		Matcher p = POINTS.matcher(msg);
		if (p.find())
		{
			pointsGained += Integer.parseInt(p.group(1));
			duels++;
			failures = 0;
			// Points can land seconds after we're back in camp: only a points line seen IN the arena ends this fight.
			if (current == State.ARENA) fightOver = true;
			runLog.line("POINTS", "+" + p.group(1) + " (session " + pointsGained + ", duels " + duels + ", seen in " + current + ")");
			return;
		}
		if (msg.startsWith("Oh dear, you are dead"))
		{
			died = true;
			runLog.line("CHAT", "died -> portal unlocked");
			return;
		}
		if (msg.startsWith("The Duel has been cancelled"))
		{
			duelCancelled = true;
			runLog.line("CHAT", "game cancelled the duel (opponent no-show)");
			return;
		}
		if (msg.startsWith("Please leave when you're ready"))
		{
			return; // repeats every few seconds after a death; the death line already counted
		}
		// Unknown lines inside staging/arena are logged raw, so new cases show their wording.
		boolean justLeft = leftArenaAt > 0 && System.currentTimeMillis() - leftArenaAt < POST_ARENA_CHAT_MS;
		if ((current == State.STAGING || current == State.ARENA || current == State.AFTER_FIGHT || justLeft) && !msg.equals(lastChatLogged))
		{
			lastChatLogged = msg;
			runLog.line("CHAT", msg);
		}
	}

	// ---------------------------------------------------------------- state machine

	@Override
	protected State initialState()
	{
		return State.START;
	}

	@Override
	protected List<Transition<State>> defineTransitions()
	{
		List<Transition<State>> t = new ArrayList<>();
		// The arena and staging receipts win wherever we think we are.
		for (State s : new State[]{State.START, State.QUEUE, State.AWAIT_OFFER, State.GO_TO_STAGING, State.STAGING})
		{
			t.add(Transition.<State>from(s).when(this::inArena, "inArena()")
				.because("Arena objects in view").goTo(State.ARENA));
		}
		for (State s : new State[]{State.START, State.QUEUE, State.AWAIT_OFFER, State.GO_TO_STAGING})
		{
			t.add(Transition.<State>from(s).when(this::inStaging, "inStaging()")
				.because("Staging in view").goTo(State.STAGING));
		}
		t.add(Transition.<State>from(State.START).when(this::atCamp, "atCamp()")
			.because("In the arena camp").goTo(State.QUEUE));
		t.add(Transition.<State>from(State.QUEUE).when(this::goalReached, "goalReached()")
			.because("Points goal reached").goTo(State.DONE));
		t.add(Transition.<State>from(State.AWAIT_OFFER).when(this::goalReached, "goalReached()")
			.because("Points goal reached (points landed after sign-up)").goTo(State.DONE));
		t.add(Transition.<State>from(State.QUEUE).when(this::hasOffer, "hasOffer()")
			.because("Duel offer received").goTo(State.GO_TO_STAGING));
		t.add(Transition.<State>from(State.QUEUE).when(this::signedUp, "signedUp()")
			.because("Signed up, waiting for an offer").goTo(State.AWAIT_OFFER));
		t.add(Transition.<State>from(State.AWAIT_OFFER).when(this::hasOffer, "hasOffer()")
			.because("Duel offer received").goTo(State.GO_TO_STAGING));
		t.add(Transition.<State>from(State.AWAIT_OFFER).when(this::droppedConfirmed, "droppedConfirmed()")
			.because("No longer signed up (seen steadily)").goTo(State.QUEUE));
		t.add(Transition.<State>from(State.GO_TO_STAGING).when(() -> offerGone, "offerGone")
			.because("Offer expired before we arrived").goTo(State.QUEUE));
		t.add(Transition.<State>from(State.STAGING).when(() -> !inStaging() && !inArena(), "!inStaging && !inArena")
			.because("Left staging").goTo(State.QUEUE));
		t.add(Transition.<State>from(State.ARENA).when(() -> died, "died")
			.because("Died: portal unlocked").goTo(State.AFTER_FIGHT));
		t.add(Transition.<State>from(State.ARENA).when(() -> !inArena(), "!inArena()")
			.because("Back in camp").goTo(State.QUEUE));
		t.add(Transition.<State>from(State.AFTER_FIGHT).when(() -> !inArena(), "!inArena()")
			.because("Out of the arena").goTo(State.QUEUE));
		return t;
	}

	@Override
	protected void onTransition(State from, State to, String reason)
	{
		log.info("[Emir's Arena] {} -> {} ({})", from, to, reason);
		runLog.line("STATE", from + " -> " + to + " (" + reason + ")");
		current = to;
		actCounts.clear();
		stateEnteredAt = System.currentTimeMillis();
		reacted = false;
		if (to == State.QUEUE)
		{
			clearRound();
		}
		if ((from == State.ARENA || from == State.AFTER_FIGHT) && to != State.ARENA && to != State.AFTER_FIGHT)
		{
			leftArenaAt = System.currentTimeMillis();
		}
		if (to == State.ARENA)
		{
			// Fresh fight: nothing from the last round counts here.
			fightOver = false;
			died = false;
			gaveUpLeaving = false;
			lastHp = -1;
			long others = Rs2Player.getPlayers(pl -> true).count();
			// 0.3.5 duel tag: world + a scrambled code per opponent (never the name), to split paid/unpaid by world and repeats.
			String opp = Rs2Player.getPlayers(pl -> true)
				.map(pl -> pl.getName() == null ? "?" : Pacing.anonCode(pl.getName()))
				.sorted().reduce((a, b) -> a + "," + b).orElse("none");
			runLog.line("ARENA", "players in view besides us: " + others + " | world " + Rs2Player.getWorld() + " | opponent code " + opp);
		}
		if (to == State.AWAIT_OFFER)
		{
			droppedSince = 0;
			scheduleNextFidget();
		}
	}

	@Override
	protected void onState(State state)
	{
		if (watchdog(state))
		{
			return;
		}
		switch (state)
		{
			case START: start(); break;
			case QUEUE: queue(); break;
			case AWAIT_OFFER: awaitOffer(); break;
			case GO_TO_STAGING: goToStaging(); break;
			case STAGING: staging(); break;
			case ARENA: arena(); break;
			case AFTER_FIGHT: afterFight(); break;
			case DONE: done(); break;
		}
	}

	/** Timers only declare a scene stuck. Too many in a row and the bot stops and says why. */
	private boolean watchdog(State state)
	{
		long inState = System.currentTimeMillis() - stateEnteredAt;
		long cap;
		switch (state)
		{
			case AWAIT_OFFER:
			case DONE:
				return false;
			case STAGING: cap = STAGING_HARD_CAP_MS; break;
			case ARENA: cap = ARENA_HARD_CAP_MS; break;
			default: cap = STUCK_MS;
		}
		if (inState < cap)
		{
			return false;
		}
		failures++;
		log.warn("[Emir's Arena] stuck in {} for {} s (failure {}/{})", state, inState / 1000, failures, MAX_FAILURES);
		runLog.line("STUCK", state + " for " + inState / 1000 + "s, reset " + failures + "/" + MAX_FAILURES);
		if (failures >= MAX_FAILURES)
		{
			stopWithMessage("Stuck " + failures + " times in a row (last in " + state + "). Stopped.");
			return true;
		}
		closeInterfaces();
		force(State.QUEUE, "stuck in " + state);
		return true;
	}

	// ---------------------------------------------------------------- start scene

	/**
	 * Start check: camp -> straight to QUEUE (transition). GE with "Start at GE" on -> bank run and teleport.
	 * Near Emir's (gate/shop) -> walk to the camp. Anywhere else -> don't move, stop and say so.
	 */
	private void start()
	{
		WorldPoint me = Rs2Player.getWorldLocation();
		if (me == null) return;

		if (nearEmirs(me))
		{
			status = "Walking to the camp";
			act("walk to camp from " + me.getX() + "," + me.getY());
			Rs2Walker.walkTo(CAMP, 4);
			expect("at camp", this::atCamp, 15000);
			return;
		}

		// Where we stand decides the start (no toggle): GE -> bank run and teleport; Emir's -> walk to camp (above).
		boolean atGe = Rs2Bank.isNearBank(BankLocation.GRAND_EXCHANGE, 20);
		if (!atGe && !banked)
		{
			stopWithMessage("Start at the Grand Exchange or Emir's Arena.");
			return;
		}
		if (atGe && !startedAtGe)
		{
			startedAtGe = true;
			runLog.line("START", "at the Grand Exchange -> bank run, then teleport");
		}

		if (!banked)
		{
			bankRun();
			return;
		}
		if (!teleported)
		{
			teleportToEmirs();
		}
	}

	/** GE bank: deposit inventory and worn items, take a charged ring of dueling and a ring of wealth. */
	private void bankRun()
	{
		status = "Banking at the GE";
		if (!Rs2Bank.isOpen())
		{
			act("open bank");
			if (Rs2Bank.openBank())
			{
				expect("bank open", Rs2Bank::isOpen, 5000);
			}
			return;
		}
		// One-time steps, in order. 0.2.2 re-ran "deposit inventory" after the ring came out -> endless loop.
		if (!invDeposited)
		{
			if (!Rs2Inventory.isEmpty())
			{
				act("deposit inventory");
				Rs2Bank.depositAll();
				if (!expect("inventory empty", Rs2Inventory::isEmpty, 3000)) return;
			}
			invDeposited = true;
			return;
		}
		if (!wornDeposited)
		{
			if (Rs2Equipment.isWearing())
			{
				act("deposit worn items");
				Rs2Bank.depositEquipment();
				if (!expect("nothing worn", () -> !Rs2Equipment.isWearing(), 3000)) return;
			}
			wornDeposited = true;
			return;
		}
		if (!ringsStocked)
		{
			// 0.3.7: top both rings up to the configured count at the GE before taking one of each. Stops with a reason
			// if coins are short or the market is above the cap. Nothing to buy -> falls straight through.
			if (!topUpRings()) return;
			ringsStocked = true;
			if (!Rs2Bank.isOpen()) return; // the top-up closed the bank; next tick reopens it
		}
		if (Rs2Inventory.get(DUELING_RING) == null)
		{
			if (!Rs2Bank.hasItem("Ring of dueling(", false))
			{
				Rs2Bank.closeBank();
				stopWithMessage("No charged ring of dueling in the bank, and the top-up did not add one.");
				return;
			}
			act("withdraw ring of dueling");
			withdrawLowestCharge(DUELING_RING);
			expect("ring of dueling in inventory", () -> Rs2Inventory.get(DUELING_RING) != null, 3000);
			return;
		}
		if (Rs2Inventory.get(WEALTH_RING) == null && Rs2Bank.hasItem("Ring of wealth (", false))
		{
			act("withdraw ring of wealth");
			withdrawLowestCharge(WEALTH_RING);
			expect("ring of wealth in inventory", () -> Rs2Inventory.get(WEALTH_RING) != null, 3000);
			if (Rs2Inventory.get(WEALTH_RING) != null) return;
		}
		if (Rs2Inventory.get(WEALTH_RING) == null)
		{
			Microbot.log("Emir's Arena: no charged ring of wealth in the bank - you'll need another way home.");
		}
		Rs2Bank.closeBank();
		sleepUntil(() -> !Rs2Bank.isOpen(), 2000);
		banked = true;
	}

	/** Break Handler (either version) has the account on a break. Never log in then. */
	private static boolean breakActive()
	{
		try
		{
			return BreakHandlerScript.isBreakActive() || BreakHandlerV2State.isBreakActive();
		}
		catch (Throwable t)
		{
			return false;
		}
	}

	private static final Pattern CHARGES = Pattern.compile("\\((\\d+)\\)\\s*$");

	/** Total of every bank stack that matches (all charge levels), not one stack's size. */
	private static int bankTotal(Predicate<Rs2ItemModel> ring)
	{
		int n = 0;
		java.util.List<Rs2ItemModel> items = Rs2Bank.bankItems();
		if (items == null) return 0;
		for (Rs2ItemModel i : items)
		{
			if (ring.test(i)) n += i.getQuantity();
		}
		return n;
	}

	/** Withdraws one ring from the lowest-charge stack, so partly used rings get used up first. */
	private static boolean withdrawLowestCharge(Predicate<Rs2ItemModel> ring)
	{
		Rs2ItemModel best = null;
		int bestCharges = Integer.MAX_VALUE;
		java.util.List<Rs2ItemModel> items = Rs2Bank.bankItems();
		if (items == null) return false;
		for (Rs2ItemModel i : items)
		{
			if (!ring.test(i) || i.getQuantity() <= 0) continue;
			java.util.regex.Matcher m = CHARGES.matcher(i.getName());
			int c = m.find() ? Integer.parseInt(m.group(1)) : 0;
			if (c > 0 && c < bestCharges)
			{
				best = i;
				bestCharges = c;
			}
		}
		return best != null && Rs2Bank.withdrawOne(best.getId());
	}

	/**
	 * 0.3.7 ring top-up (operator, 2026-12-16): bank open, deposits done. Count each ring in the bank; if below the
	 * configured count, buy the difference at the GE: live price plus a margin, under a hard cap, coins checked first,
	 * one retry a step higher, then stop with the reason. Receipts: offer placed, offer filled, rings back in the bank.
	 * Returns false when it stopped the script or needs another tick; true when stock is fine or now topped up.
	 */
	private boolean topUpRings()
	{
		int want = config.ringTopUp();
		if (want <= 0) return true;
		int needDuel = Math.max(0, want - bankTotal(DUELING_RING));
		int needWealth = Math.max(0, want - bankTotal(WEALTH_RING));
		if (needDuel == 0 && needWealth == 0) return true;
		runLog.line("STOCK", "rings in bank: dueling " + (want - needDuel) + "/" + want + ", wealth " + (want - needWealth) + "/" + want + " -> topping up");

		int duelPrice = needDuel > 0 ? gePrice(DUELING_8, DUELING_CAP) : 0;
		int wealthPrice = needWealth > 0 ? gePrice(WEALTH_5, WEALTH_CAP) : 0;
		if (duelPrice < 0 || wealthPrice < 0)
		{
			Rs2Bank.closeBank();
			stopWithMessage("Ring top-up: could not get a GE price under the cap (dueling cap " + DUELING_CAP + ", wealth cap " + WEALTH_CAP + "). Stopped.");
			return false;
		}
		long needCoins = (long) needDuel * duelPrice + (long) needWealth * wealthPrice;
		long haveCoins = (long) Rs2Inventory.itemQuantity(995) + Rs2Bank.count("Coins", true);
		if (haveCoins < needCoins)
		{
			Rs2Bank.closeBank();
			stopWithMessage("Ring top-up needs about " + needCoins + " coins, account has " + haveCoins + ". Stopped.");
			return false;
		}
		if (Rs2Inventory.itemQuantity(995) < needCoins)
		{
			// 0.3.9 (2026-12-17 01:11, operator's run): the bank took longer than 3 s to hand the coins over, the bot asked
			// again, and both requests landed (twice the coins). Money rule: ask the bank ONCE per restock, then wait.
			if (coinsAsked < needCoins)
			{
				int amount = (int) Math.min(Integer.MAX_VALUE, needCoins - Rs2Inventory.itemQuantity(995) + 1000);
				act("withdraw coins for rings");
				if (Rs2Bank.withdrawX(false, "Coins", amount, true)) coinsAsked += amount;
			}
			else
			{
				act("waiting for the coins already asked for");
			}
			if (!expect("coins in inventory", () -> Rs2Inventory.itemQuantity(995) >= needCoins, 8000)) return false;
		}
		Rs2Bank.closeBank();
		sleepUntil(() -> !Rs2Bank.isOpen(), 2000);
		humanPause(900, 300, 400, 1800);

		if (needDuel > 0 && !buyRings(DUELING_8, needDuel, duelPrice, DUELING_CAP)) return false;
		if (needWealth > 0 && !buyRings(WEALTH_5, needWealth, wealthPrice, WEALTH_CAP)) return false;

		act("collect rings to bank");
		Rs2GrandExchange.collectAllToBank();
		expect("GE slots empty", Rs2GrandExchange::isAllSlotsEmpty, 5000);
		Rs2GrandExchange.closeExchange();
		runLog.line("STOCK", "top-up done: bought dueling x" + needDuel + " @" + duelPrice + ", wealth x" + needWealth + " @" + wealthPrice);
		return true;
	}

	/** Live GE price plus 8%, or -1 when unknown or above the cap. */
	private int gePrice(String item, int cap)
	{
		int id = Microbot.getRs2ItemManager().getItemId(item);
		if (id <= 0) return -1;
		int live = Rs2GrandExchange.getPrice(id);
		if (live <= 0) return -1;
		int offer = (int) Math.ceil(live * 1.08);
		return offer > cap ? -1 : offer;
	}

	/** One buy offer, wait for the fill, one retry a step higher under the cap. False = stopped the script. */
	private boolean buyRings(String item, int qty, int price, int cap)
	{
		for (int attempt = 0; attempt < 2; attempt++)
		{
			int p = attempt == 0 ? price : Math.min(cap, (int) Math.ceil(price * 1.15));
			act("GE buy " + item + " x" + qty + " @" + p);
			if (!Rs2GrandExchange.buyItem(item, p, qty))
			{
				runLog.line("MISS", "GE buy: offer for " + item + " was not placed");
				continue;
			}
			if (expect("GE offer filled: " + item, Rs2GrandExchange::hasFinishedBuyingOffers, GE_FILL_WAIT_MS)) return true;
			act("GE abort unfilled " + item);
			Rs2GrandExchange.abortOffer(item, true);
			sleepUntil(Rs2GrandExchange::isAllSlotsEmpty, 5000);
		}
		Rs2GrandExchange.closeExchange();
		stopWithMessage("Ring top-up: " + item + " did not fill at the margin price or one step higher. Stopped.");
		return false;
	}

	private void teleportToEmirs()
	{
		status = "Teleporting to Emir's Arena";
		if (!Rs2Equipment.isWearing(DUELING_RING))
		{
			Rs2ItemModel ring = Rs2Inventory.get(DUELING_RING);
			if (ring == null)
			{
				stopWithMessage("Lost track of the ring of dueling.");
				return;
			}
			act("wear ring of dueling");
			Rs2Inventory.wear(ring.getName());
			expect("ring of dueling worn", () -> Rs2Equipment.isWearing(DUELING_RING), 3000);
			return;
		}
		humanPause(900, 300, 400, 1800);
		act("ring teleport: Emir's Arena");
		if (Rs2Equipment.interact(DUELING_RING, "Emir's Arena"))
		{
			if (expect("landed at Emir's", () -> {
				WorldPoint p = Rs2Player.getWorldLocation();
				return p != null && nearEmirs(p);
			}, 8000))
			{
				teleported = true;
			}
		}
	}

	// ---------------------------------------------------------------- queue + waiting

	/** Grouping tab -> PvP Arena -> Find -> Official 1v1 Duels group -> Sign up. End receipt: signedUp(). */
	private void queue()
	{
		status = "Signing up";
		if (handleRegion()) return;
		long now = System.currentTimeMillis();
		if (Rs2Dialogue.hasSelectAnOption() && Rs2Dialogue.hasDialogueOption("Official 1v1 Duels group"))
		{
			humanPause(700, 250, 300, 1500);
			act("pick Official 1v1 Duels group");
			Rs2Dialogue.clickOption("Official 1v1 Duels group", true);
			lastPanelClickAt = System.currentTimeMillis();
			expect("1v1 Duels group loaded", () -> panelTitleIs("1v1 Duels") && (panelShows("Sign up") || panelShows("Leave")), 8000);
			return;
		}
		if (Rs2Dialogue.hasContinue())
		{
			Rs2Dialogue.clickContinue();
			return;
		}
		// The group can load slowly. While it loads, don't touch the panel.
		if (now - lastPanelClickAt < PANEL_LOAD_GRACE_MS && !panelShows("Sign up"))
		{
			status = "Waiting for the group to load";
			return;
		}
		if (panelTitleIs("1v1 Duels") && panelShows("Sign up"))
		{
			humanPause(800, 300, 300, 1800);
			act("click Sign up");
			Rs2Widget.clickWidget(PANEL, PANEL_LEFT_BUTTON);
			lastPanelClickAt = System.currentTimeMillis();
			expect("signed up (button reads Leave)", this::signedUp, 8000);
			return;
		}
		if (panelTitleIs("PvP Arena") && panelShows("Find"))
		{
			// Only press Find once the finder has been showing steadily (not a half-loaded group).
			if (findSeenSince == 0)
			{
				findSeenSince = now;
				return;
			}
			if (now - findSeenSince < 3000)
			{
				return;
			}
			humanPause(800, 300, 300, 1800);
			act("click Find (finder steady " + (now - findSeenSince) / 1000 + "s)");
			Rs2Widget.clickWidget(PANEL, PANEL_RIGHT_BUTTON);
			findSeenSince = 0;
			expect("group picker dialogue", Rs2Dialogue::hasSelectAnOption, 3000);
			return;
		}
		findSeenSince = 0;
		// 0.3.8 (2026-12-16 04:50, second account looped here): the side panel can be open on Chat-channel / Your Clan
		// instead of Grouping. Then the Grouping panel never shows, whatever tab we switch to. Click the Grouping sub-tab.
		if (!Rs2Widget.isWidgetVisible(GROUPING_TAB, GROUPING_PVP_BUTTON)
			&& !Rs2Widget.isWidgetVisible(PANEL, PANEL_TITLE)
			&& Rs2Widget.isWidgetVisible(CHAT_CHANNEL_PANEL, CHAT_CHANNEL_GROUPING_TAB))
		{
			humanPause(700, 250, 300, 1500);
			act("open the Grouping sub-tab");
			Rs2Widget.clickWidget(CHAT_CHANNEL_PANEL, CHAT_CHANNEL_GROUPING_TAB);
			expect("Grouping panel", () -> Rs2Widget.isWidgetVisible(GROUPING_TAB, GROUPING_PVP_BUTTON)
				|| Rs2Widget.isWidgetVisible(PANEL, PANEL_TITLE), 3000);
			return;
		}
		if (Rs2Widget.isWidgetVisible(GROUPING_TAB, GROUPING_PVP_BUTTON))
		{
			humanPause(800, 300, 300, 1800);
			act("open PvP Arena from Grouping");
			Rs2Widget.clickWidget(GROUPING_TAB, GROUPING_PVP_BUTTON);
			expect("PvP Arena panel", () -> Rs2Widget.isWidgetVisible(PANEL, PANEL_TITLE), 3000);
			return;
		}
		if (!Rs2Widget.isWidgetVisible(PANEL, PANEL_TITLE))
		{
			Rs2Tab.switchTo(InterfaceTab.CHAT);
			if (!sleepUntil(() -> Rs2Widget.isWidgetVisible(PANEL, PANEL_TITLE)
				|| Rs2Widget.isWidgetVisible(GROUPING_TAB, GROUPING_PVP_BUTTON), 2000))
			{
				status = "Open the Grouping tab";
			}
		}
	}

	/**
	 * Signed up: let go. The game itself pops the panel when an offer comes in.
	 * Mostly AFK; now and then a mouse drift or a quick look at another tab.
	 * The longer the wait, the likelier a fidget (boredom has a cause).
	 */
	private void awaitOffer()
	{
		long now = System.currentTimeMillis();
		long waited = now - stateEnteredAt;
		status = "Waiting for an offer " + (waited / 1000) + "s";

		// Never wait blind (rule 1, verify): after a pause/takeover, or if the group panel has been hidden
		// ~20 s outside our own tab glance, open it and look, like a person checking they're still queued.
		boolean panelVisible = Rs2Widget.isWidgetVisible(PANEL, PANEL_TITLE);
		if (panelVisible || peekReturnAt > 0)
		{
			panelHiddenSince = 0;
		}
		else if (panelHiddenSince == 0)
		{
			panelHiddenSince = now;
		}
		if (!panelVisible && peekReturnAt == 0 && (verifyQueue || now - panelHiddenSince > 20_000))
		{
			act(verifyQueue ? "re-check sign-up after pause/takeover" : "group panel hidden 20s, checking sign-up");
			verifyQueue = false;
			panelHiddenSince = 0;
			humanPause(800, 300, 300, 1800);
			Rs2Tab.switchTo(InterfaceTab.CHAT);
			expect("group panel visible", () -> Rs2Widget.isWidgetVisible(PANEL, PANEL_TITLE), 3000);
			return;
		}
		if (panelVisible) verifyQueue = false;
		// Track "not signed up" only when the panel is actually visible; it must hold steadily.
		boolean looksDropped = panelVisible
			&& ((panelTitleIs("1v1 Duels") && panelShows("Sign up")) || (panelTitleIs("PvP Arena") && panelShows("Find")));
		if (!looksDropped)
		{
			droppedSince = 0;
		}
		else if (droppedSince == 0)
		{
			droppedSince = now;
		}

		if (config.campStrolls() && peekReturnAt == 0)
		{
			if (nextStrollAt == 0)
			{
				nextStrollAt = now + persona.nextStrollMs();
			}
			else if (now >= nextStrollAt)
			{
				stroll();
				nextStrollAt = now + persona.nextStrollMs();
				return;
			}
		}

		if (peekReturnAt > 0)
		{
			if (now >= peekReturnAt)
			{
				Rs2Tab.switchTo(InterfaceTab.CHAT);
				peekReturnAt = 0;
			}
			return;
		}
		if (!config.idleFidgets() || now < nextFidgetAt)
		{
			return;
		}
		if (persona.fidgetIsMouse())
		{
			runLog.line("FIDGET", "mouse drift (waited " + waited / 1000 + "s)");
			Rs2Antiban.moveMouseRandomly();
		}
		else
		{
			InterfaceTab[] peeks = {InterfaceTab.SKILLS, InterfaceTab.INVENTORY, InterfaceTab.EQUIPMENT, InterfaceTab.FRIENDS};
			InterfaceTab peek = peeks[persona.pickPeek()];
			long look = persona.glanceMs();
			runLog.line("FIDGET", "glance at " + peek + " " + look / 1000.0 + "s (waited " + waited / 1000 + "s)");
			Rs2Tab.switchTo(peek);
			peekReturnAt = now + look;
		}
		scheduleNextFidget();
	}

	/**
	 * Waiting only (an offer moves us out of AWAIT_OFFER, so strolls stop by themselves and resume after the duel).
	 * A short shuffle of 1-4 tiles in any direction inside the box; from outside the box, any tile in it.
	 * Only tiles the game says we can reach, so never into walls or the stall.
	 */
	private void stroll()
	{
		WorldPoint me = Rs2Player.getWorldLocation();
		if (me == null || me.getPlane() != 0) return;
		boolean inBox = me.getX() >= BOX_X1 && me.getX() <= BOX_X2 && me.getY() >= BOX_Y1 && me.getY() <= BOX_Y2;
		for (int tries = 0; tries < 12; tries++)
		{
			int x, y;
			if (inBox)
			{
				x = me.getX() + Rs2Random.between(-4, 4);
				y = me.getY() + Rs2Random.between(-4, 4);
				if (x == me.getX() && y == me.getY()) continue;
				if (x < BOX_X1 || x > BOX_X2 || y < BOX_Y1 || y > BOX_Y2) continue;
			}
			else
			{
				x = Rs2Random.between(BOX_X1, BOX_X2);
				y = Rs2Random.between(BOX_Y1, BOX_Y2);
			}
			WorldPoint to = new WorldPoint(x, y, 0);
			if (!Rs2Tile.isTileReachable(to)) continue;
			runLog.line("STROLL", (inBox ? "" : "back into the box: ") + "to " + x + "," + y);
			Rs2Walker.walkFastCanvas(to, Rs2Player.isRunEnabled()); // keeps the run setting as it is
			return;
		}
		runLog.line("MISS", current + ": no reachable stroll tile found");
	}

	private void scheduleNextFidget()
	{
		long waited = System.currentTimeMillis() - stateEnteredAt;
		// Early in a wait: about one fidget a minute. Long waits: closer to every 25 s.
		double mean = waited > 120_000 ? 25_000 : 60_000;
		nextFidgetAt = System.currentTimeMillis() + persona.nextFidgetMs(mean);
	}

	// ---------------------------------------------------------------- offer -> staging

	private void goToStaging()
	{
		if (!reacted)
		{
			status = "Offer!";
			int ms = humanPause(1500, 450, 700, 3200); // a person notices, reads, then clicks
			runLog.line("REACT", "offer reaction " + ms + "ms");
			reacted = true;
			return;
		}
		Integer world = offerWorld;
		if (world != null && Rs2Player.getWorld() != world)
		{
			if (hopAttempts >= 3)
			{
				log.warn("[Emir's Arena] could not hop to W{} after {} tries", world, hopAttempts);
				runLog.line("GIVEUP", "could not hop to world " + world + " after " + hopAttempts + " tries");
				force(State.QUEUE, "hop failed");
				return;
			}
			status = "Hopping to W" + world;
			if (hopRefused)
			{
				closeInterfaces();
				hopRefused = false;
			}
			hopAttempts++;
			if (Rs2Widget.isWidgetVisible(PANEL, PANEL_SWITCH_WORLD))
			{
				act("panel Switch world to " + world + " (try " + hopAttempts + ")");
				Rs2Widget.clickWidget(PANEL, PANEL_SWITCH_WORLD);
			}
			else
			{
				act("world hopper to " + world + " (try " + hopAttempts + ")");
				Microbot.hopToWorld(world);
			}
			expect("arrived on world " + world, () -> Microbot.isLoggedIn() && Rs2Player.getWorld() == world, 20000);
			return;
		}
		status = "Joining fight";
		Widget join = Rs2Widget.findWidget("Join fight", true);
		if (join != null)
		{
			act("click Join fight");
			Rs2Widget.clickWidget(join);
			expect("in staging", this::inStaging, 8000);
		}
	}

	/** Prep room: ready up, then stay until the duel starts or the no-show limit runs out. */
	private void staging()
	{
		if (!readied)
		{
			status = "Readying up";
			Widget readyToggle = findReadyToggle();
			if (readyToggle != null)
			{
				humanPause(900, 300, 400, 2000);
				Rs2Widget.clickWidget(readyToggle);
				readied = true;
				readiedAt = System.currentTimeMillis();
				waitLimitMs = clamp(Rs2Random.randomGaussian(config.waitLimit() * 1000.0, 8000), 30_000, 400_000);
				act("ready set, no-show limit this time " + waitLimitMs / 1000 + "s");
				return;
			}
			if (!reacted)
			{
				humanPause(1200, 400, 500, 2600);
				reacted = true;
			}
			Rs2TileObjectModel supplies = Microbot.getRs2TileObjectCache().query().withId(SUPPLIES).nearest(20);
			if (supplies != null && supplies.click("Use"))
			{
				act("use supplies chest");
				expect("setup screen (ready toggle)", () -> findReadyToggle() != null, 4000);
			}
			return;
		}

		long waited = System.currentTimeMillis() - readiedAt;
		status = "Waiting for opponent " + (waited / 1000) + "s";
		// No-show = our limit ran out OR the game cancelled it (game's own limit is ~133 s). operator: stairs, sign up again.
		if (waited < waitLimitMs && !duelCancelled)
		{
			return;
		}

		status = "No-show, leaving staging";
		Widget toggle = findReadyToggle();
		if (toggle != null)
		{
			act("no-show after " + waited / 1000 + "s" + (duelCancelled ? " (game cancelled)" : "") + ": close setup screen");
			humanPause(700, 250, 300, 1500);
			Widget close = findCloseButton(toggle);
			if (close != null)
			{
				Rs2Widget.clickWidget(close);
			}
			else
			{
				runLog.line("MISS", current + ": no Close button found on the setup screen, trying Escape");
				Rs2Keyboard.keyPress(KeyEvent.VK_ESCAPE);
			}
			expect("setup screen closed", () -> findReadyToggle() == null, 2500);
			return;
		}
		if (Rs2Dialogue.hasSelectAnOption())
		{
			// Scouted 2026-12-15 (operator's click): the steps ask, first option = abandon the fight.
			if (Rs2Dialogue.hasDialogueOption("Abandon"))
			{
				humanPause(600, 200, 300, 1200);
				act("steps dialogue: Abandon");
				Rs2Dialogue.clickOption("Abandon", false);
				expect("out of staging", () -> !inStaging(), 5000);
				return;
			}
			// Unknown wording: log the options once, count it for the loop guard, never guess.
			StringBuilder opts = new StringBuilder();
			for (Widget w : Rs2Dialogue.getDialogueOptions())
			{
				if (w != null && w.getText() != null) opts.append('[').append(Text.removeTags(w.getText())).append("] ");
			}
			act("steps dialogue unknown: " + opts.toString().trim());
			sleep(1500);
			return;
		}
		if (Rs2Dialogue.hasContinue())
		{
			Rs2Dialogue.clickContinue();
			return;
		}
		Rs2TileObjectModel steps = Microbot.getRs2TileObjectCache().query().withId(STEPS).nearest(20);
		if (steps != null && steps.click("Use"))
		{
			act("use staging steps");
			expect("steps dialogue or out of staging", () -> Rs2Dialogue.isInDialogue() || !inStaging(), 4000);
		}
	}

	/**
	 * operator's arena rule, re-checked every tick: being hit -> do nothing;
	 * otherwise Gateway, Leave, Exit the Duel, Yes. Quick, not godspeed.
	 */
	private void arena()
	{
		int hp = Rs2Player.getBoostedSkillLevel(Skill.HITPOINTS);
		boolean beingHit = lastHp >= 0 && hp < lastHp;
		lastHp = hp;
		if (beingHit)
		{
			status = "In combat";
			runLog.line("HIT", "hp " + hp + " -> holding still");
			// 0.3.5: a hit legitimately interrupts the leave, so retrying the gate after it is not a loop.
			actCounts.clear();
			return;
		}
		if (gaveUpLeaving)
		{
			// 0.3.5: gate retried too often this fight. Stop clicking; the death receipt moves us to the Portal path.
			status = "Waiting out the duel";
			if (Rs2Dialogue.hasContinue()) Rs2Dialogue.clickContinue();
			return;
		}
		status = "Leaving the duel";
		if (Rs2Dialogue.hasSelectAnOption() && Rs2Dialogue.hasDialogueOption("Exit the Duel"))
		{
			humanPause(450, 150, 200, 900);
			act("pick Exit the Duel");
			Rs2Dialogue.clickOption("Exit the Duel", true);
			// 0.3.5: Yes in the same pass. The box has vanished within a second before; don't wait for the next tick.
			if (expect("Yes/No confirm", () -> Rs2Dialogue.hasDialogueOption("Yes") || !inArena(), 3000)
				&& Rs2Dialogue.hasDialogueOption("Yes"))
			{
				smashYes();
			}
			return;
		}
		if (Rs2Dialogue.hasSelectAnOption() && Rs2Dialogue.hasDialogueOption("Yes"))
		{
			smashYes();
			return;
		}
		if (Rs2Dialogue.hasSelectAnOption())
		{
			// A choice we don't know yet (e.g. after a win). Log the wording once so we can teach it.
			StringBuilder opts = new StringBuilder();
			for (Widget w : Rs2Dialogue.getDialogueOptions())
			{
				if (w != null && w.getText() != null) opts.append('[').append(Text.removeTags(w.getText())).append("] ");
			}
			String seen = opts.toString().trim();
			if (!seen.equals(lastOptionsLogged))
			{
				lastOptionsLogged = seen;
				runLog.line("MISS", current + ": unknown dialogue options " + seen);
			}
			return;
		}
		if (Rs2Dialogue.hasContinue())
		{
			Rs2Dialogue.clickContinue();
			return;
		}
		if (!reacted)
		{
			humanPause(650, 200, 300, 1300);
			reacted = true;
		}
		Rs2TileObjectModel gate = Microbot.getRs2TileObjectCache().query().withId(GATEWAY).nearest(20);
		if (gate != null)
		{
			// 0.3.5 diagnostic: which gate, how far, how many gates were in range (a neighbour arena's gate would show here).
			// 0.3.7: the arena is an instance; local points are the same frame for both of us. 128 units = 1 tile.
			LocalPoint meL = Rs2Player.getLocalLocation();
			int dist = meL == null ? -1 : meL.distanceTo(gate.getLocalLocation()) / 128;
			int inRange = Microbot.getRs2TileObjectCache().query().withId(GATEWAY).within(20).count();
			runLog.line("GATE", "nearest gate " + dist + " tiles away, " + inRange + " gates within 20");
			if (gate.click("Leave"))
			{
				act("Gateway Leave");
				expect("leave dialogue", () -> Rs2Dialogue.isInDialogue() || !inArena(), 3000);
			}
		}
	}

	/**
	 * operator (2026-12-16): "pick Yes instantly ... smash 1 maybe once, maybe twice, up to 3 times."
	 * Short pause, then the option key one to three times in a quick burst. The extra presses land while the box
	 * is still up (the game answers on its tick), so they do nothing but look like a person who wants out.
	 */
	private void smashYes()
	{
		humanPause(180, 60, 90, 350);
		int presses = Rs2Random.betweenInclusive(1, 3);
		act("pick Yes");
		runLog.line("ACT", current + ": Yes key x" + presses);
		List<Widget> opts = Rs2Dialogue.getDialogueOptions();
		int idx = -1;
		for (int i = 0; i < opts.size(); i++)
		{
			Widget w = opts.get(i);
			if (w != null && w.getText() != null && Text.removeTags(w.getText()).equalsIgnoreCase("Yes")) { idx = i + 1; break; }
		}
		if (idx < 0)
		{
			Rs2Dialogue.clickOption("Yes", false);
		}
		else
		{
			char key = (char) ('0' + idx);
			for (int i = 0; i < presses; i++)
			{
				if (i > 0) sleep(Rs2Random.betweenInclusive(70, 160));
				if (i > 0 && !Rs2Dialogue.hasDialogueOption("Yes")) break; // box already gone: no stray keys into chat
				Rs2Keyboard.keyPress(key);
			}
		}
		expect("out of arena (gates)", () -> !inArena(), 6000);
	}

	/** Portal if it's there (died), otherwise already in camp (left) and the transition re-queues. */
	private void afterFight()
	{
		status = "Leaving the arena";
		if (Rs2Dialogue.hasContinue())
		{
			Rs2Dialogue.clickContinue();
			return;
		}
		if (!reacted)
		{
			humanPause(1200, 400, 500, 2500);
			reacted = true;
		}
		Rs2TileObjectModel portal = Microbot.getRs2TileObjectCache().query().withId(PORTAL).nearest(25);
		if (portal != null && portal.click("Exit"))
		{
			act("Portal Exit");
			expect("out of arena", () -> !inArena(), 8000);
		}
	}

	/** Goal reached: leave the queue, ring of wealth to the GE if we have one, stop. */
	/**
	 * Goal reached (operator): close any open choice, leave every group, ring of wealth to the GE if we started there,
	 * then log out and stop. Each step checks the screen, so a half-done goal sequence just carries on.
	 */
	private void done()
	{
		status = "Goal reached: " + pointsGained + " points";
		if (Rs2Dialogue.hasSelectAnOption())
		{
			humanPause(600, 200, 300, 1200);
			act("close the open choice (goal)");
			if (!Rs2Dialogue.clickOption("Cancel", false)) Rs2Keyboard.keyPress(KeyEvent.VK_ESCAPE);
			expect("choice closed", () -> !Rs2Dialogue.hasSelectAnOption(), 2000);
			return;
		}
		// In a 1v1 group (signed up or not): the right button reads Leave/Discard until we're back at the finder.
		if (panelTitleIs("1v1 Duels") && (panelShows("Leave") || panelShows("Discard")))
		{
			humanPause(900, 250, 400, 1800);
			act("leave the group (goal)");
			Rs2Widget.clickWidget(PANEL, PANEL_RIGHT_BUTTON);
			expect("out of the group", () -> !(panelTitleIs("1v1 Duels") && (panelShows("Leave") || panelShows("Discard"))), 3000);
			return;
		}
		if (startedAtGe && !Rs2Bank.isNearBank(BankLocation.GRAND_EXCHANGE, 20))
		{
			if (!Rs2Equipment.isWearing(WEALTH_RING))
			{
				Rs2ItemModel wealth = Rs2Inventory.get(WEALTH_RING);
				if (wealth != null)
				{
					act("wear ring of wealth");
					Rs2Inventory.wear(wealth.getName());
					expect("ring of wealth worn", () -> Rs2Equipment.isWearing(WEALTH_RING), 3000);
					return;
				}
			}
			else
			{
				humanPause(900, 300, 400, 1800);
				act("ring of wealth: Grand Exchange");
				Rs2Equipment.interact(WEALTH_RING, "Grand Exchange");
				expect("at the GE", () -> Rs2Bank.isNearBank(BankLocation.GRAND_EXCHANGE, 20), 8000);
				return;
			}
		}
		if (config.logoutAtGoal() && Microbot.isLoggedIn())
		{
			humanPause(1500, 500, 700, 3500);
			act("log out (goal)");
			// Also tells AutoLogin not to log straight back in.
			Rs2Player.TerminalLogoutState out = Rs2Player.logoutWithoutAutoLogin();
			runLog.line(out == Rs2Player.TerminalLogoutState.LOGGED_OUT ? "OK" : "MISS", current + ": logout -> " + out);
			if (out != Rs2Player.TerminalLogoutState.LOGGED_OUT) return;
		}
		stopWithMessage("Points goal reached (" + pointsGained + " points). Stopped.");
	}

	// ---------------------------------------------------------------- receipts

	private boolean goalReached()
	{
		int goal = config.pointsGoal();
		return goal > 0 && pointsGained >= goal;
	}

	private boolean hasOffer()
	{
		return offerWorld != null || offerHere;
	}

	private boolean signedUp()
	{
		return panelTitleIs("1v1 Duels") && panelShows("Leave");
	}

	private boolean droppedConfirmed()
	{
		return droppedSince > 0 && System.currentTimeMillis() - droppedSince > 12_000;
	}

	private boolean atCamp()
	{
		WorldPoint me = Rs2Player.getWorldLocation();
		return me != null && me.getPlane() == CAMP.getPlane() && me.distanceTo2D(CAMP) <= CAMP_RADIUS;
	}

	private static boolean nearEmirs(WorldPoint me)
	{
		return me.getPlane() == 0 && me.distanceTo2D(CAMP) <= EMIRS_AREA_RADIUS;
	}

	private boolean inStaging()
	{
		return Rs2Widget.isWidgetVisible(STAGING_INFO, STAGING_INFO_TEXT)
			|| Microbot.getRs2TileObjectCache().query().withId(SUPPLIES).nearest(20) != null;
	}

	private boolean inArena()
	{
		return Microbot.getRs2TileObjectCache().query().withId(GATEWAY).nearest(25) != null
			|| Microbot.getRs2TileObjectCache().query().withId(PORTAL).nearest(25) != null;
	}

	/**
	 * Fight region (scouted 2026-12-15 with operator): PvP Arena -> Options opens interface 759.
	 * Select buttons USA 6 / UK 7 / Australia 8, Close 3. The current pick carries tick sprite 8380 (others 8378).
	 * Checked once per session, only while the panel shows Options (not signed up). Receipt = the tick moved.
	 * Returns true if it did something this tick.
	 */
	private boolean handleRegion()
	{
		EmirsArenaConfig.WorldRegion want = config.worldRegion();
		if (regionOpen())
		{
			int sel = selectedRegion();
			if (want.child < 0 || sel == want.child)
			{
				humanPause(600, 200, 300, 1200);
				act("close Options (region " + (want.child < 0 ? "left as is" : want.label + " ticked") + ")");
				Rs2Widget.clickWidget(REGION, REGION_CLOSE);
				expect("Options closed", () -> !regionOpen(), 2000);
				regionChecked = true;
				return true;
			}
			humanPause(700, 250, 300, 1500);
			act("select region " + want.label);
			Rs2Widget.clickWidget(REGION, want.child);
			expect("region " + want.label + " ticked", () -> selectedRegion() == want.child, 3000);
			return true;
		}
		if (regionChecked || want.child < 0) return false;
		if (panelTitleIs("PvP Arena") && panelShows("Options"))
		{
			humanPause(800, 300, 300, 1800);
			act("open Options to check the fight region");
			Rs2Widget.clickWidget(PANEL, PANEL_LEFT_BUTTON);
			expect("Options open", this::regionOpen, 3000);
			return true;
		}
		return false;
	}

	private boolean regionOpen()
	{
		return Rs2Widget.isWidgetVisible(REGION, EmirsArenaConfig.WorldRegion.USA.child);
	}

	/** The child (6/7/8) whose tick is on, or -1. */
	private int selectedRegion()
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() -> {
			for (int c = 6; c <= 8; c++)
			{
				Widget w = Microbot.getClient().getWidget(REGION, c);
				if (w == null || w.isHidden()) continue;
				Widget[] kids = w.getDynamicChildren();
				if (kids == null) continue;
				for (Widget k : kids)
				{
					if (k != null && k.getSpriteId() == REGION_TICK_ON) return c;
				}
			}
			return -1;
		}).orElse(-1);
	}

	private boolean panelTitleIs(String title)
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() -> {
			Widget w = Microbot.getClient().getWidget(PANEL, PANEL_TITLE);
			return w != null && !w.isHidden() && title.equals(Text.removeTags(w.getText()));
		}).orElse(false);
	}

	/** True if one of the panel's two buttons currently reads the given text. */
	private boolean panelShows(String label)
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() ->
			buttonHasText(PANEL_LEFT_BUTTON, label) || buttonHasText(PANEL_RIGHT_BUTTON, label)
		).orElse(false);
	}

	// Client thread only.
	private boolean buttonHasText(int child, String label)
	{
		Widget button = Microbot.getClient().getWidget(PANEL, child);
		if (button == null || button.isHidden()) return false;
		Widget[] kids = button.getDynamicChildren();
		if (kids == null) return false;
		for (Widget k : kids)
		{
			if (k != null && label.equals(Text.removeTags(k.getText()))) return true;
		}
		return false;
	}

	/** The ready toggle (action "Set") on the screen that says "Are you ready to fight?". */
	private Widget findReadyToggle()
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() -> {
			Widget label = Rs2Widget.findWidget("Are you ready to fight?", false);
			if (label == null || label.isHidden()) return null;
			int group = label.getId() >>> 16;
			for (int child = 0; child < 120; child++)
			{
				Widget hit = withAction(Microbot.getClient().getWidget(group, child), "Set");
				if (hit != null) return hit;
			}
			return null;
		}).orElse(null);
	}

	/** The X on the setup screen: the widget with action "Close" in the same interface as the ready toggle. */
	private Widget findCloseButton(Widget toggle)
	{
		int group = toggle.getId() >>> 16;
		return Microbot.getClientThread().runOnClientThreadOptional(() -> {
			for (int child = 0; child < 120; child++)
			{
				Widget hit = withAction(Microbot.getClient().getWidget(group, child), "Close");
				if (hit != null) return hit;
			}
			return null;
		}).orElse(null);
	}

	// Client thread only.
	private static Widget withAction(Widget w, String action)
	{
		if (w == null || w.isHidden()) return null;
		String[] actions = w.getActions();
		if (actions != null)
		{
			for (String a : actions)
			{
				if (a != null && action.equalsIgnoreCase(Text.removeTags(a))) return w;
			}
		}
		Widget[] kids = w.getDynamicChildren();
		if (kids != null)
		{
			for (Widget k : kids)
			{
				Widget hit = withAction(k, action);
				if (hit != null) return hit;
			}
		}
		return null;
	}

	// ---------------------------------------------------------------- helpers

	/**
	 * A human pause before an action, around the mean each call site asks for (sd kept for call-site readability;
	 * the person's own spread is used). Law: the scene decides the room, LOW scenes get no long tails.
	 */
	private int humanPause(int mean, int sd, int min, int max)
	{
		int ms = persona.pauseMs(mean, min, max, room());
		sleep(ms);
		return ms;
	}

	/** Time and a place: how much room this scene has for the person's extras. */
	private Pacing.Room room()
	{
		switch (current)
		{
			case AWAIT_OFFER: return Pacing.Room.HIGH;
			case START: case QUEUE: case DONE: return Pacing.Room.MEDIUM;
			default: return Pacing.Room.LOW; // offer, staging, arena, exit: the script's timing comes first
		}
	}

	/** Did this, now wait for the game's answer. Logs OK (with how long) or MISS. */
	private boolean expect(String what, BooleanSupplier receipt, int timeoutMs)
	{
		long t0 = System.currentTimeMillis();
		boolean ok = sleepUntil(receipt, timeoutMs);
		if (ok)
		{
			runLog.line("OK", current + ": " + what + " (" + (System.currentTimeMillis() - t0) + "ms)");
		}
		else
		{
			runLog.line("MISS", current + ": " + what + " not seen after " + timeoutMs / 1000.0 + "s");
			persona.noteMiss();
		}
		return ok;
	}

	/** forceState skips onTransition, so the stuck timer never restarted (0.2.1 bug). Do the bookkeeping here. */
	/**
	 * Not logged in and not at the goal: press login (Microbot's own login, with the saved profile) and then just
	 * wait, tick after tick, until the game says LOGGED_IN. Only acts on the real login screen (never mid-hop or
	 * while the world loads), never while operator has the mouse or scripts are paused, never while another login is
	 * already in flight (the AutoLogin plugin uses the same queue). Five presses without landing -> stop and say why.
	 */
	private void pressLoginIfNeeded()
	{
		GameState gs = Microbot.getClient() == null ? null : Microbot.getClient().getGameState();
		if (gs != GameState.LOGIN_SCREEN && gs != GameState.LOGIN_SCREEN_AUTHENTICATOR) return; // hopping / loading: wait
		if (LoginManager.isLoginAttemptActive() || LoginManager.inputHeld()) return;          // someone is on it
		if (Microbot.pauseAllScripts.get() || breakActive()) return;                          // paused or on a break: stay out
		// 0.3.6 (operator, 2026-12-16): read the game's answer to OUR last press. Some answers a retry can never fix:
		// not a member (membership ran out), wrong password, authenticator, ban, lockout. Stop and say why; never
		// go looking for a free-to-play world, Emir's Arena is members only.
		if (loginTries > 0)
		{
			int raw = Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getClient().getLoginIndex()).orElse(-1);
			LoginIndex answer = LoginIndex.of(raw);
			switch (answer)
			{
				case MEMBERS_WORLD:
					stopWithMessage("Login refused: this account is not a member (membership ran out?). Emir's Arena is members only, so there is no free-to-play fallback. Stopped.");
					return;
				case BAD_CREDENTIALS:
					stopWithMessage("Login refused: wrong username or password in the Microbot profile. Stopped.");
					return;
				case AUTHENTICATOR:
					stopWithMessage("Login needs an authenticator code - a person has to do that. Stopped.");
					return;
				case BANNED:
					stopWithMessage("Login refused: the game says this account is banned or disabled. Stopped.");
					return;
				case TOO_MANY_ATTEMPTS:
					stopWithMessage("Login refused: too many attempts, the game wants a wait. Stopped.");
					return;
				default:
					break; // disconnected / plain login screen / unknown: a retry is fair
			}
		}
		long now = System.currentTimeMillis();
		if (now - lastLoginPressMs < LOGIN_RETRY_MS) return;                                   // sleeping until logged in
		if (loginTries >= MAX_LOGIN_TRIES)
		{
			stopWithMessage("Could not log back in after " + MAX_LOGIN_TRIES + " tries - check the Microbot profile login. Stopped.");
			return;
		}
		if (LoginManager.getActiveProfile() == null)
		{
			stopWithMessage("Logged out and no Microbot profile is active, so there is nothing to log in with. Stopped.");
			return;
		}
		WorldResult list = Microbot.getWorldService() == null ? null : Microbot.getWorldService().getWorlds();
		if (list == null || list.getWorlds() == null || list.getWorlds().isEmpty())
		{
			if (now - lastLoginPressMs >= LOGIN_RETRY_MS)
			{
				runLog.line("MISS", "LOGIN: world list not loaded yet, waiting");
				lastLoginPressMs = now; // say it once per retry window, not every tick
			}
			return;
		}
		String why;
		int world;
		World last = lastWorld > 300 ? list.findWorld(lastWorld) : null;
		if (last != null && worldIsSafe(last, true))
		{
			world = lastWorld;
			why = "the world we were on";
		}
		else
		{
			if (last != null) runLog.line("MISS", "LOGIN: last world " + lastWorld + " skipped, types " + last.getTypes());
			List<World> safe = new ArrayList<>();
			for (World cand : list.getWorlds()) if (worldIsSafe(cand, false)) safe.add(cand);
			if (safe.isEmpty())
			{
				stopWithMessage("Logged out and no safe members world found in the world list. Stopped.");
				return;
			}
			world = safe.get(Rs2Random.betweenInclusive(0, safe.size() - 1)).getId();
			why = "random safe members world";
		}
		humanPause(2500, 900, 1200, 6000); // a person notices the login screen, then clicks
		loginTries++;
		lastLoginPressMs = System.currentTimeMillis();
		act("LOGIN: press login (try " + loginTries + ", world " + world + ": " + why + ")");
		boolean sent = LoginManager.login(world);
		runLog.line(sent ? "OK" : "MISS", "LOGIN: " + (sent ? "sent, waiting for the game" : "refused: " + LoginManager.lastRefusal()));
	}

	/**
	 * operator's world rule. Members only; none of the BAD_WORLD_TYPES; not full. PvP Arena worlds (558/570/578, where
	 * the duel camp lives) are fine to RETURN to, since we chose them on purpose, but never picked at random.
	 */
	private static boolean worldIsSafe(World w, boolean returning)
	{
		java.util.EnumSet<WorldType> t = w.getTypes();
		if (t == null || !t.contains(WorldType.MEMBERS)) return false;
		for (WorldType bad : BAD_WORLD_TYPES) if (t.contains(bad)) return false;
		if (t.contains(WorldType.PVP_ARENA) && !returning) return false;
		return w.getPlayers() >= 0 && w.getPlayers() < 1950;
	}

	private void force(State to, String why)
	{
		State from = current;
		forceState(to, why);
		onTransition(from, to, "forced: " + why);
	}

	/**
	 * 0.3.8: after a pause or a human takeover, trust nothing from before. Re-check the sign-up, forget the
	 * reaction already taken, the finder timer, the panel grace, and the loop-guard counts for this scene.
	 */
	private void freshLook(String why)
	{
		verifyQueue = true;
		reacted = false;
		findSeenSince = 0;
		lastPanelClickAt = 0;
		actCounts.clear();
		stateEnteredAt = System.currentTimeMillis();
		runLog.line("STATE", current + ": fresh look after " + why);
	}

	private void act(String what)
	{
		runLog.line("ACT", current + ": " + what);
		String key = what.replaceAll("\\d", "#"); // "try 1"/"try 2" or timings count as the same action
		int n = actCounts.merge(key, 1, Integer::sum);
		if (n > MAX_SAME_ACT)
		{
			if (current == State.ARENA)
			{
				// 0.3.5: in the arena a stuck leave costs one duel, not the night. Hold still, die, take the Portal.
				gaveUpLeaving = true;
				runLog.line("GIVEUP", "'" + what + "' done " + n + " times in ARENA: waiting out the duel instead of stopping");
				throw new IllegalStateException("loop guard"); // abort this tick so the action never fires
			}
			stopWithMessage("Loop guard: '" + what + "' done " + n + " times in " + current + " without moving on. Stopped.");
			throw new IllegalStateException("loop guard"); // abort this tick so the action never fires
		}
	}

	private static long clamp(long v, long min, long max)
	{
		return Math.max(min, Math.min(max, v));
	}

	private static void closeInterfaces()
	{
		if (Rs2Bank.isOpen())
		{
			Rs2Bank.closeBank();
		}
		else
		{
			Rs2Keyboard.keyPress(KeyEvent.VK_ESCAPE);
		}
	}

	private void stopWithMessage(String message)
	{
		// Overlay gets a short line; the full reason goes to the log and the Microbot console.
		String shortStatus = message.length() <= 28 ? message : "Stopped - see log";
		status = shortStatus;
		runLog.line("STOP", message);
		Microbot.log("Emir's Arena: " + message);
		shutdown();
		status = shortStatus;
	}

	/** Lower case, nbsp/underscore as space, so names match however the game spaces them. */
	private static String norm(String s)
	{
		return s.replace(' ', ' ').replace('_', ' ').toLowerCase().trim();
	}
}
