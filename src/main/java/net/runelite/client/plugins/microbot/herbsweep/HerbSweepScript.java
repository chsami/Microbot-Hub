package net.runelite.client.plugins.microbot.herbsweep;

import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
import javax.inject.Inject;
import net.runelite.api.Skill;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.herbsweep.data.SweepItems;
import net.runelite.client.plugins.microbot.herbsweep.plan.Job;
import net.runelite.client.plugins.microbot.herbsweep.plan.Planner;
import net.runelite.client.plugins.microbot.herbsweep.plan.SweepSettings;
import net.runelite.client.plugins.microbot.statemachine.StateMachineScript;
import net.runelite.client.plugins.microbot.statemachine.Transition;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.InteractOrder;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Rs2Spells;
import net.runelite.client.plugins.microbot.util.magic.RuneFilter;
import net.runelite.client.plugins.microbot.util.magic.Runes;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;
import net.runelite.client.util.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The sweep. IDLE until the panel's Start, then BANK (plan a trip from the bank, then one bank
 * action per tick until the inventory matches the trip's loadout) and PROCESS (one make / clean
 * per tick, watched until the inputs are spent), back and forth until the planner has nothing
 * left, then DONE.
 */
public class HerbSweepScript extends StateMachineScript<HerbSweepScript.State>
{
	private static final Logger log = LoggerFactory.getLogger(HerbSweepScript.class);

	public enum State
	{
		IDLE,
		BANK,
		PROCESS,
		DONE
	}

	/** No input consumed for this long while making = the make-all stopped (level-up, interrupt). */
	private static final int STALL_MS = 3_600;
	private static final int BANK_OPEN_ATTEMPTS = 3;
	/** Deposits in a row that didn't land before the sweep stops (bank full). */
	private static final int DEPOSIT_ATTEMPTS = 3;

	private final SweepStatus status;

	// Panel -> script requests (Swing thread writes, script thread reads).
	private volatile SweepSettings pendingSettings;
	private volatile boolean startRequested;
	private volatile boolean stopRequested;
	private volatile String stopReason = "Stopped.";

	// Script-thread state.
	private SweepSettings settings = SweepSettings.defaults();
	private Planner.Capabilities caps = new Planner.Capabilities();
	private Job job;
	private Trip trip;
	private boolean bankReady;
	private boolean processDone;
	private boolean sweepFinished;
	private int bankOpenFailures;
	private int depositFailures;
	private int processStalls;
	private int degrimeFailures;
	private boolean degrimeBroken;
	private boolean emptyPouchFirst;
	private int lastPouchEmptySecondary = -1;
	private int potionsAtLastPouchEmpty = -1;
	private int pouchEmptiesWithoutProgress;
	private boolean allQuantitySet;
	private int startXp = -1;
	private final Set<String> warned = new HashSet<>();
	private final Set<String> loggedSkips = new HashSet<>();

	/** Per-trip progress through the banking steps that can't be read back from the inventory. */
	private static final class Trip
	{
		boolean deposited;
		boolean pouchWithdrawn;
		boolean pouchFillDone;
		boolean pouchReady;
		boolean gearChecked;
		/** The quick sequence ran once this trip; whatever it left is fixed step by step. */
		boolean fastTried;
	}

	@Inject
	public HerbSweepScript(SweepStatus status)
	{
		this.status = status;
	}

	public boolean run(HerbSweepConfig config)
	{
		mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() ->
		{
			try
			{
				if (!Microbot.isLoggedIn())
				{
					return;
				}
				step();
				updateXp();
			}
			catch (Exception ex)
			{
				log.error("[HerbSweep] loop error", ex);
			}
		}, 0, 250, TimeUnit.MILLISECONDS);
		return true;
	}

	// ---------------------------------------------------------------- panel requests

	public void requestStart(SweepSettings s)
	{
		pendingSettings = s.copy();
		stopRequested = false;
		startRequested = true;
	}

	public void requestStop()
	{
		requestStop("Stopped.");
	}

	/** Stop with a reason the panel keeps showing (not overwritten by a plain "Stopped."). */
	private void requestStop(String reason)
	{
		stopReason = reason;
		startRequested = false;
		State now = getCurrentState();
		if (now == null || now == State.IDLE)
		{
			// Nothing to transition out of (e.g. Start pressed while logged out).
			stopRequested = false;
			status.running = false;
			status.message = reason;
			return;
		}
		stopRequested = true;
	}

	// ---------------------------------------------------------------- state machine

	@Override
	protected State initialState()
	{
		return State.IDLE;
	}

	@Override
	protected List<Transition<State>> defineTransitions()
	{
		return List.of(
			Transition.<State>from(State.IDLE).when(() -> startRequested, "startRequested")
				.because("Start pressed").goTo(State.BANK),

			Transition.<State>from(State.BANK).when(() -> stopRequested, "stopRequested")
				.because("Stop pressed").goTo(State.IDLE),
			Transition.<State>from(State.BANK).when(() -> sweepFinished, "sweepFinished")
				.because("Nothing left to make").goTo(State.DONE),
			Transition.<State>from(State.BANK).when(() -> bankReady, "bankReady")
				.because("Inventory matches the trip").goTo(State.PROCESS),

			Transition.<State>from(State.PROCESS).when(() -> stopRequested, "stopRequested")
				.because("Stop pressed").goTo(State.IDLE),
			Transition.<State>from(State.PROCESS).when(() -> processDone, "processDone")
				.because("Trip's inputs used up").goTo(State.BANK),

			Transition.<State>from(State.DONE).when(() -> startRequested, "startRequested")
				.because("Start pressed again").goTo(State.BANK),
			Transition.<State>from(State.DONE).when(() -> stopRequested, "stopRequested")
				.because("Stop pressed").goTo(State.IDLE)
		);
	}

	@Override
	protected void onTransition(State from, State to, String reason)
	{
		super.onTransition(from, to, reason);
		status.state = label(to);
		switch (to)
		{
			case IDLE:
				stopRequested = false;
				startRequested = false;
				status.running = false;
				status.message = stopReason;
				stopReason = "Stopped.";
				job = null;
				break;
			case BANK:
				if (startRequested)
				{
					beginSweep();
				}
				job = null;
				trip = null;
				bankReady = false;
				break;
			case PROCESS:
				processDone = false;
				processStalls = 0;
				break;
			case DONE:
				status.running = false;
				status.job = "";
				status.message = "Sweep complete: " + status.potionsMade + " potions, "
					+ status.unfMade + " unf, " + status.herbsCleaned + " herbs cleaned.";
				Microbot.log("[Herb Sweep] " + status.message);
				if (settings.logoutWhenDone)
				{
					Rs2Player.logout();
				}
				break;
			default:
				break;
		}
	}

	@Override
	protected State onError(State state, Exception e)
	{
		log.error("[HerbSweep] error in {}", state, e);
		// A fresh bank visit re-derives everything from what's observed.
		return state == State.IDLE || state == State.DONE ? null : State.BANK;
	}

	@Override
	protected void onState(State state)
	{
		switch (state)
		{
			case BANK:
				bankTick();
				break;
			case PROCESS:
				processTick();
				break;
			default:
				break;
		}
	}

	private void beginSweep()
	{
		startRequested = false;
		SweepSettings s = pendingSettings;
		settings = s != null ? s : SweepSettings.defaults();
		caps = new Planner.Capabilities();
		caps.itemNames = HerbSweepScript::itemName;
		sweepFinished = false;
		degrimeBroken = false;
		degrimeFailures = 0;
		bankOpenFailures = 0;
		depositFailures = 0;
		warned.clear();
		loggedSkips.clear();
		status.reset();
		status.running = true;
		status.startedAt = System.currentTimeMillis();
		status.message = "Sweeping...";
		startXp = currentXp();
		Rs2Antiban.antibanSetupTemplates.applyHerbloreSetup();
		// The pouch may hold secondaries from before: empty it to the bank at the first visit so
		// the bank counts are the whole story.
		emptyPouchFirst = settings.pouch;
		lastPouchEmptySecondary = -1;
		potionsAtLastPouchEmpty = -1;
		pouchEmptiesWithoutProgress = 0;
		allQuantitySet = false;
		lastMadeWithPouch = -1;
		lastBagSecAfterMake = -1;
		pouchFullAtLastFill = false;
	}

	// ---------------------------------------------------------------- BANK

	private void bankTick()
	{
		if (Rs2Inventory.isItemSelected())
		{
			Rs2Inventory.deselect();
			return;
		}
		if (!Rs2Bank.isOpen())
		{
			status.job = job != null ? job.label : "Opening bank";
			if (!Rs2Bank.openBank())
			{
				if (++bankOpenFailures >= BANK_OPEN_ATTEMPTS)
				{
					warnOnce("bank", "Couldn't open a bank " + BANK_OPEN_ATTEMPTS + " times. Stand next to a bank booth, chest or banker and press Start.");
					requestStop("No bank in reach: stopped.");
				}
				return;
			}
			// openBank() waited for the bank and its item snapshot: carry on this tick.
			bankOpenFailures = 0;
		}
		if (Rs2Bank.hasWithdrawAsNote())
		{
			Rs2Bank.setWithdrawAsItem();
			sleepUntil(Rs2Bank::hasWithdrawAsItem, 2_000);
			return;
		}
		if (job == null)
		{
			plan();
			if (job == null)
			{
				return;
			}
		}
		if (settings.fastBanking && !trip.fastTried && job.kind != Job.Kind.POUCH_EMPTY)
		{
			if (fastBankSetupStep())
			{
				return;
			}
			trip.fastTried = true;
			fastBank();
			return;
		}
		bankStep();
	}

	// ---------------------------------------------------------------- quick bank sequence

	/**
	 * One-off things the quick sequence doesn't cover (gear swap, Degrime runes, fetching the
	 * pouch), done the careful way first. @return true when it used this tick
	 */
	private boolean fastBankSetupStep()
	{
		if (!trip.gearChecked && (job.kind == Job.Kind.BREW || job.kind == Job.Kind.UPGRADE))
		{
			if (equipStep())
			{
				return true;
			}
			trip.gearChecked = true;
		}
		if (job.degrime && runesStep())
		{
			return true;
		}
		if (job.pouch && !hasPouchInInventory())
		{
			pouchFillStep();
			return true;
		}
		return false;
	}

	/**
	 * The whole trip as a human clicks it: every click whose target is already drawn goes out
	 * back to back with a short human gap, no per-click server round trip. It only waits where
	 * the next click needs the server's answer on screen (an item that isn't in the bag yet).
	 * <ul>
	 *     <li>Plain trip: deposit each unwanted item, withdraw the loadout, close (one burst).</li>
	 *     <li>Pouch trip: deposit + withdraw the secondaries; wait for them to show; then Fill,
	 *     deposit the rest, withdraw one, withdraw all unf, close.</li>
	 * </ul>
	 * Amounts are Withdraw-All or a fixed X (14 / 26) so the client's typed-amount prompt (with its
	 * built-in 1.2 s pause) almost never runs. The result is checked once at the end; a mismatch
	 * falls back to the step-by-step {@link #bankStep()}.
	 */
	private void fastBank()
	{
		Set<Integer> keep = keepIds(job);
		boolean fullBefore = Rs2Inventory.isFull();
		boolean deposited = false;
		Set<Integer> seen = new HashSet<>();
		for (Rs2ItemModel item : Rs2Inventory.all(i -> !keep.contains(i.getId())))
		{
			if (seen.add(item.getId()))
			{
				Rs2Bank.depositAll(item.getId());
				deposited = true;
				humanGap();
			}
		}
		// The client refuses withdrawals while it still shows a full bag: let the deposit land.
		if (deposited && fullBefore)
		{
			if (!sleepUntil(() -> Rs2Inventory.all(i -> !keep.contains(i.getId())).isEmpty(), 2_400))
			{
				depositFailed(keep);
				return;
			}
			depositFailures = 0;
		}

		if (job.pouch)
		{
			fastPouchTrip();
		}
		else
		{
			for (Job.Need need : job.loadout)
			{
				int have = keep.contains(need.id) ? Rs2Inventory.itemQuantity(need.id) : 0;
				int missing = need.qty - have;
				if (missing <= 0)
				{
					continue;
				}
				int inBank = bankCount(need.id);
				if (inBank <= 0)
				{
					job = null;
					return;
				}
				// Withdraw-All when it's everything (or when it's the one item filling the bag),
				// else the same X every trip.
				boolean all = missing >= inBank || (job.kind == Job.Kind.CLEAN && job.loadout.size() == 1);
				boolean clicked = all ? Rs2Bank.withdrawAll(need.id)
					: missing == 1 ? Rs2Bank.withdrawOne(need.id)
					: Rs2Bank.withdrawX(need.id, missing);
				if (!clicked)
				{
					return;
				}
				humanGap();
			}
		}
		if (job == null)
		{
			return;
		}

		// A pouch trip that didn't get through Fill can't be patched up: redo it step by step.
		if (job.pouch && !trip.pouchReady)
		{
			log.info("[HerbSweep] quick pouch sequence stopped before Fill ({}), finishing step by step", bagSummary());
			return;
		}
		// Check with the bank still open, so a miss is fixed in place.
		if (!sleepUntil(this::loadoutInBag, 2_400) && !repairInBank())
		{
			log.info("[HerbSweep] quick bank sequence didn't give the loadout ({}), finishing step by step", bagSummary());
			return;
		}
		Rs2Bank.closeBank();
		if (!sleepUntil(() -> !Rs2Bank.isOpen(), 2_000))
		{
			return;
		}
		status.trips++;
		bankReady = true;
	}

	private String bagSummary()
	{
		StringBuilder sb = new StringBuilder();
		for (Job.Need need : job.loadout)
		{
			sb.append(itemName(need.id)).append(' ').append(Rs2Inventory.itemQuantity(need.id)).append('/').append(need.qty).append(' ');
		}
		return sb.toString().trim();
	}

	/**
	 * Pouch trip. Rule for every burst: a click may only target a bag slot that no unconfirmed
	 * click can change. 1.1.0 sent Deposit-All on the secondary ~140 ms after Fill; when the pouch
	 * still held some (always after the first trip, more with goggle saves) Fill had already
	 * emptied that slot on the server, the deposit was ignored, and Withdraw-1 left 2+ in the bag.
	 * Now Fill's result is waited for (one tick), and the leftover decides the fewest clicks to
	 * exactly one: 1 = none, 0 = Withdraw-1, 2 = Deposit-1, more = Deposit-All + Withdraw-1.
	 */
	private void fastPouchTrip()
	{
		int sec = job.pouchSecondaryId;
		int unf = job.onId;
		int inBank = bankCount(sec);
		int want = Planner.pouchFillWithdrawal(inBank);
		if (want > 0)
		{
			// Any of it in the bag was just deposited (it isn't a kept tool), so the server-side
			// count after this withdraw is exactly want, whatever the client still shows.
			if (!Rs2Bank.withdrawX(sec, want)
				|| !sleepUntil(() -> Rs2Inventory.itemQuantity(sec) >= want, 2_400))
			{
				return;
			}
			humanGap();
			int withdrawn = Rs2Inventory.itemQuantity(sec);
			if (!clickPouchInBank("fill"))
			{
				warnOnce("pouch-fill", "Couldn't find Fill on the reagent pouch: 14 a trip instead.");
				caps.pouch = false;
				job = null;
				return;
			}
			caps.pouchMayHold.add(sec);
			// Nothing moves when the pouch was already full, so a timeout here is an answer too.
			sleepUntil(() -> Rs2Inventory.itemQuantity(sec) < withdrawn, 1_800);
			int left = Rs2Inventory.itemQuantity(sec);
			notePouchFill(sec, withdrawn, left);
			humanGap();
			switch (Planner.toOne(left))
			{
				case DEPOSIT_ONE:
					Rs2Bank.depositOne(sec);
					humanGap();
					break;
				case DEPOSIT_ALL_WITHDRAW_ONE:
					Rs2Bank.depositAll(sec);
					humanGap();
					Rs2Bank.withdrawOne(sec);
					humanGap();
					break;
				case WITHDRAW_ONE:
					Rs2Bank.withdrawOne(sec);
					humanGap();
					break;
				default:
					break;
			}
		}
		else if (Rs2Bank.withdrawOne(sec))
		{
			humanGap();
		}
		// Pouch + 1 secondary leave 26 slots: Withdraw-All of unf fills exactly those.
		Rs2Bank.withdrawAll(unf);
		humanGap();
		trip.pouchReady = true;
	}

	/**
	 * With the bank still open: if the bag isn't the loadout, fix it here, each step observed,
	 * instead of closing and redoing the trip. @return whether the bag now matches
	 */
	private boolean repairInBank()
	{
		for (int round = 0; round < 3 && !loadoutInBag(); round++)
		{
			for (Job.Need need : job.loadout)
			{
				int have = Rs2Inventory.itemQuantity(need.id);
				boolean exact = job.pouch && need.id == job.pouchSecondaryId;
				if (exact && have > 1)
				{
					log.info("[HerbSweep] {} x{} in the bag after the quick sequence (pouch leftovers), putting back {}",
						itemName(need.id), have, have - 1);
					if (have == 2 ? Rs2Bank.depositOne(need.id) : Rs2Bank.depositAll(need.id))
					{
						sleepUntil(() -> Rs2Inventory.itemQuantity(need.id) < have, 2_400);
					}
					break;
				}
				if (have <= 0)
				{
					if (bankCount(need.id) <= 0)
					{
						return false;
					}
					boolean clicked = exact || need.qty == 1 ? Rs2Bank.withdrawOne(need.id) : Rs2Bank.withdrawAll(need.id);
					if (clicked)
					{
						sleepUntil(() -> Rs2Inventory.itemQuantity(need.id) > 0, 2_400);
					}
					break;
				}
			}
		}
		return loadoutInBag();
	}

	// ---------------------------------------------------------------- goggle saves

	/** Bag secondaries left when the last pouch make finished, and potions it made; -1 = unknown. */
	private int lastMadeWithPouch = -1;
	private int lastBagSecAfterMake = -1;
	/** The last fill left the pouch at 26 (Fill couldn't move everything). */
	private boolean pouchFullAtLastFill;

	/**
	 * After Fill, a leftover means the pouch is at 26, so what it held before is known:
	 * {@code before = 26 - moved}. If the previous fill also topped it to 26, the previous make
	 * started with 27 (26 + the one in the bag), so the secondaries the goggles saved on it are
	 * {@code (before + bag after make) - (27 - made)}.
	 */
	private void notePouchFill(int sec, int withdrawn, int left)
	{
		int moved = withdrawn - left;
		if (left > 0)
		{
			int heldBefore = Planner.POUCH_BATCH - moved;
			if (pouchFullAtLastFill && lastMadeWithPouch > 0 && lastBagSecAfterMake >= 0)
			{
				int saved = Planner.goggleSaves(heldBefore, lastBagSecAfterMake, lastMadeWithPouch);
				if (saved > 0)
				{
					status.secondariesSaved += saved;
				}
			}
			pouchFullAtLastFill = true;
		}
		else
		{
			pouchFullAtLastFill = false;
		}
		lastMadeWithPouch = -1;
		lastBagSecAfterMake = -1;
	}

	/** Every loadout item present (the exact count for the pouch's single secondary). */
	private boolean loadoutInBag()
	{
		for (Job.Need need : job.loadout)
		{
			int have = Rs2Inventory.itemQuantity(need.id);
			if (have <= 0 || (job.pouch && need.id == job.pouchSecondaryId && have != 1))
			{
				return false;
			}
		}
		return true;
	}

	/** Gap between back-to-back clicks: about what a quick human takes to move to the next one. */
	private static void humanGap()
	{
		sleep(Math.max(70, Math.min(320, Rs2Random.randomGaussian(140, 45))));
	}

	private void plan()
	{
		refreshCapabilities();
		Planner.BankView view = bankView();
		publishCounts(view);

		// First visit with the pouch on: pull everything out of it so the counts are real.
		if (emptyPouchFirst && hasPouchAnywhere())
		{
			emptyPouchFirst = false;
			job = Job.builder(Job.Kind.POUCH_EMPTY, "POUCH_EMPTY:start", "Empty reagent pouch to bank").build();
			trip = new Trip();
			return;
		}

		Planner.Result r = Planner.next(settings, caps, view);
		if (r.job != null && r.job.kind == Job.Kind.POUCH_EMPTY)
		{
			// Still empties this time (the stock is in the pouch); just no more pouch trips for it.
			pouchEmptyMadeNothing(r.job.onId);
		}
		status.skipped = r.skipped;
		for (String reason : r.skipped)
		{
			if (loggedSkips.add(reason))
			{
				Microbot.log("[Herb Sweep] " + reason);
			}
		}
		if (r.job == null)
		{
			if (!caps.pouchMayHold.isEmpty() && hasPouchAnywhere())
			{
				// Leave nothing hidden in the pouch at the end.
				job = Job.builder(Job.Kind.POUCH_EMPTY, "POUCH_EMPTY:end", "Empty reagent pouch to bank").build();
				trip = new Trip();
				return;
			}
			sweepFinished = true;
			return;
		}
		job = r.job;
		trip = new Trip();
		status.job = job.label;
		log.info("[HerbSweep] trip: {}", job);
	}

	/**
	 * Backstop against a fill/empty loop: two pouch empties for the same secondary with no potion
	 * made in between means the pouch trips aren't working for it, so it goes 14 a trip from here.
	 * @return true when it turned the pouch off for that secondary
	 */
	private boolean pouchEmptyMadeNothing(int secondary)
	{
		if (secondary != lastPouchEmptySecondary || status.potionsMade != potionsAtLastPouchEmpty)
		{
			lastPouchEmptySecondary = secondary;
			potionsAtLastPouchEmpty = status.potionsMade;
			pouchEmptiesWithoutProgress = 1;
			return false;
		}
		if (++pouchEmptiesWithoutProgress < 3)
		{
			return false;
		}
		caps.pouchRefused.add(secondary);
		warnOnce("pouch-loop:" + secondary, "Reagent pouch kept filling and emptying " + itemName(secondary)
			+ " without brewing: 14 a trip for it.");
		return true;
	}

	/** One banking action per tick, toward the trip's loadout. */
	private void bankStep()
	{
		if (job.kind == Job.Kind.POUCH_EMPTY)
		{
			pouchEmptyStep();
			return;
		}

		Set<Integer> keep = keepIds(job);
		if (!trip.deposited)
		{
			trip.deposited = true;
			if (Rs2Inventory.items(i -> !keep.contains(i.getId())).findAny().isPresent())
			{
				Rs2Bank.depositAllExcept(keep.toArray(new Integer[0]));
				if (sleepUntil(() -> Rs2Inventory.items(i -> !keep.contains(i.getId())).findAny().isEmpty(), 3_000))
				{
					depositFailures = 0;
				}
				else
				{
					trip.deposited = false;
					depositFailed(keep);
				}
				return;
			}
		}

		if (!trip.gearChecked && (job.kind == Job.Kind.BREW || job.kind == Job.Kind.UPGRADE))
		{
			if (equipStep())
			{
				// Whatever was worn before is in the bag now: deposit again.
				trip.deposited = false;
				return;
			}
			trip.gearChecked = true;
		}

		if (job.degrime && runesStep())
		{
			return;
		}

		if (job.pouch && !trip.pouchReady)
		{
			pouchFillStep();
			return;
		}

		boolean full = Rs2Inventory.isFull();
		for (Job.Need need : job.loadout)
		{
			int have = Rs2Inventory.itemQuantity(need.id);
			if (have == need.qty || (full && have < need.qty))
			{
				// A full bag can't take more: go with what fits (PROCESS checks the inputs).
				continue;
			}
			if (have > need.qty)
			{
				Rs2Bank.depositAll(need.id);
				sleepUntil(() -> Rs2Inventory.itemQuantity(need.id) == 0, 2_500);
				return;
			}
			int missing = need.qty - have;
			int inBank = bankCount(need.id);
			if (inBank <= 0)
			{
				// The bank changed under us (or a count was stale): plan again.
				log.info("[HerbSweep] {} short of item {} in the bank, replanning", job.label, need.id);
				job = null;
				return;
			}
			boolean clicked = missing >= inBank ? Rs2Bank.withdrawAll(need.id) : Rs2Bank.withdrawX(need.id, missing);
			if (clicked)
			{
				sleepUntil(() -> Rs2Inventory.itemQuantity(need.id) > have, 3_000);
			}
			return;
		}

		Rs2Bank.closeBank();
		if (sleepUntil(() -> !Rs2Bank.isOpen(), 2_500))
		{
			status.trips++;
			bankReady = true;
		}
	}

	/**
	 * A deposit didn't land: the bank is full, or has no slot for an item it doesn't already hold.
	 * Retrying would click Deposit-All forever, so after {@link #DEPOSIT_ATTEMPTS} in a row the
	 * sweep stops and says which items wouldn't go in.
	 */
	private void depositFailed(Set<Integer> keep)
	{
		if (++depositFailures < DEPOSIT_ATTEMPTS)
		{
			return;
		}
		Set<String> stuck = new LinkedHashSet<>();
		for (Rs2ItemModel item : Rs2Inventory.all(i -> !keep.contains(i.getId())))
		{
			stuck.add(item.getName());
		}
		warnOnce("bank-full", "Bank is full: couldn't deposit " + (stuck.isEmpty() ? "the inventory" : String.join(", ", stuck))
			+ " after " + DEPOSIT_ATTEMPTS + " tries. Free some bank space, then press Start.");
		requestStop("Bank full: stopped.");
	}

	/** Tools the trip-start deposit leaves in the bag; everything else goes back to the bank. */
	private Set<Integer> keepIds(Job j)
	{
		Set<Integer> keep = new HashSet<>();
		if (j.kind == Job.Kind.GRIND)
		{
			keep.add(SweepItems.PESTLE_AND_MORTAR);
		}
		if (j.pouch)
		{
			for (int id : SweepItems.REAGENT_POUCHES)
			{
				keep.add(id);
			}
		}
		if (j.degrime)
		{
			for (int id : SweepItems.RUNE_POUCHES)
			{
				keep.add(id);
			}
			keep.add(SweepItems.NATURE_RUNE);
			keep.add(SweepItems.EARTH_RUNE);
		}
		return keep;
	}

	/** @return true when it used this tick */
	private boolean equipStep()
	{
		if (settings.goggles && !Rs2Equipment.isWearing(SweepItems.GOGGLES))
		{
			for (int id : SweepItems.GOGGLES)
			{
				if (bankCount(id) > 0)
				{
					Rs2Bank.withdrawAndEquip(id);
					sleepUntil(() -> Rs2Equipment.isWearing(SweepItems.GOGGLES), 3_000);
					return true;
				}
			}
			warnOnce("goggles", "Prescription goggles are on in the panel but none are in the bank: brewing without them.");
		}
		if (settings.amulet)
		{
			if (Rs2Equipment.isWearing(SweepItems.ALCHEMISTS_AMULET_UNCHARGED))
			{
				warnOnce("alch-empty", "Your alchemist's amulet is out of charges: recharge it by using amulets of chemistry on it. "
					+ "Swapping to another charged amulet for now.");
			}
			// Best first: a charged alchemist's amulet, then an amulet of chemistry.
			if (!Rs2Equipment.isWearing(SweepItems.ALCHEMISTS_AMULET))
			{
				if (bankCount(SweepItems.ALCHEMISTS_AMULET) > 0)
				{
					Rs2Bank.withdrawAndEquip(SweepItems.ALCHEMISTS_AMULET);
					sleepUntil(() -> Rs2Equipment.isWearing(SweepItems.ALCHEMISTS_AMULET), 3_000);
					return true;
				}
				if (!Rs2Equipment.isWearing(SweepItems.CHEMISTRY_AMULET))
				{
					if (bankCount(SweepItems.CHEMISTRY_AMULET) > 0)
					{
						Rs2Bank.withdrawAndEquip(SweepItems.CHEMISTRY_AMULET);
						sleepUntil(() -> Rs2Equipment.isWearing(SweepItems.CHEMISTRY_AMULET), 3_000);
						return true;
					}
					warnOnce("amulet", "No charged alchemist's amulet or amulet of chemistry in the bank: brewing without one.");
				}
			}
		}
		return false;
	}

	/** Puts Degrime runes in the inventory (rune pouch first, then loose runes). @return true when it used this tick */
	private boolean runesStep()
	{
		RuneFilter carried = RuneFilter.builder().includeBank(false).build();
		Map<Runes, Integer> missing = Rs2Magic.getMissingRunes(Rs2Spells.DEGRIME, 1, carried);
		if (missing.isEmpty())
		{
			return false;
		}
		if (!Rs2Inventory.hasRunePouch())
		{
			for (int id : SweepItems.RUNE_POUCHES)
			{
				if (bankCount(id) > 0)
				{
					Rs2Bank.withdrawOne(id);
					sleepUntil(Rs2Inventory::hasRunePouch, 2_500);
					return true;
				}
			}
		}
		int casts = Math.max(1, Math.min(60, (int) Math.ceil(bankCount(job.herb.grimyId) / (double) Math.max(1, job.count)) + 1));
		for (Map.Entry<Runes, Integer> e : missing.entrySet())
		{
			int runeId = e.getKey().getItemId();
			int inBank = bankCount(runeId);
			if (inBank <= 0)
			{
				break;
			}
			int perCast = Rs2Spells.DEGRIME.getRequiredRunes().getOrDefault(e.getKey(), e.getValue());
			int want = Math.min(inBank, perCast * casts);
			int before = Rs2Inventory.itemQuantity(runeId);
			if (Rs2Bank.withdrawX(runeId, want))
			{
				sleepUntil(() -> Rs2Inventory.itemQuantity(runeId) > before, 2_500);
			}
			return true;
		}
		// Not enough runes after all: clean by hand from here on.
		warnOnce("degrime-runes", "Out of runes for Degrime: cleaning by hand.");
		degrimeBroken = true;
		job = null;
		return true;
	}

	/**
	 * Wiki "Methods" cycle: withdraw the secondaries, Fill, keep exactly one in the bag. The pouch
	 * contents can't be read, so each step acts only on the inventory it sees.
	 */
	private void pouchFillStep()
	{
		int sec = job.pouchSecondaryId;
		if (!hasPouchInInventory())
		{
			for (int id : SweepItems.REAGENT_POUCHES)
			{
				if (bankCount(id) > 0)
				{
					Rs2Bank.withdrawOne(id);
					sleepUntil(this::hasPouchInInventory, 2_500);
					return;
				}
			}
			warnOnce("pouch-missing", "Reagent pouch is on in the panel but isn't in the inventory or bank: 14 a trip instead.");
			caps.pouch = false;
			job = null;
			return;
		}
		if (!trip.pouchWithdrawn)
		{
			int before = Rs2Inventory.itemQuantity(sec);
			int inBank = bankCount(sec);
			if (inBank <= 0)
			{
				job = null;
				return;
			}
			// Fill takes every one in the bag, so one always stays in the bank for the click.
			int want = Planner.pouchFillWithdrawal(inBank);
			if (want <= 0)
			{
				trip.pouchWithdrawn = true;
				trip.pouchFillDone = true;
				return;
			}
			if (Rs2Bank.withdrawX(sec, want) && sleepUntil(() -> Rs2Inventory.itemQuantity(sec) > before, 3_000))
			{
				trip.pouchWithdrawn = true;
			}
			return;
		}
		if (!trip.pouchFillDone)
		{
			int before = Rs2Inventory.itemQuantity(sec);
			if (clickPouchInBank("fill"))
			{
				// Moves nothing when the pouch already holds 26 of it, so a timeout is fine here.
				sleepUntil(() -> Rs2Inventory.itemQuantity(sec) < before, 2_400);
				caps.pouchMayHold.add(sec);
				trip.pouchFillDone = true;
			}
			else
			{
				warnOnce("pouch-fill", "Couldn't find Fill on the reagent pouch: 14 a trip instead.");
				caps.pouch = false;
				job = null;
			}
			return;
		}
		int left = Rs2Inventory.itemQuantity(sec);
		if (left == 0)
		{
			if (bankCount(sec) > 0)
			{
				Rs2Bank.withdrawOne(sec);
				sleepUntil(() -> Rs2Inventory.itemQuantity(sec) == 1, 2_500);
			}
			else
			{
				// Everything is in the pouch now: the planner empties it and finishes the plain way.
				job = null;
			}
			return;
		}
		if (left > 1)
		{
			Rs2Bank.depositX(sec, left - 1);
			sleepUntil(() -> Rs2Inventory.itemQuantity(sec) == 1, 2_500);
			return;
		}
		trip.pouchReady = true;
	}

	private void pouchEmptyStep()
	{
		if (!hasPouchInInventory())
		{
			for (int id : SweepItems.REAGENT_POUCHES)
			{
				if (bankCount(id) > 0)
				{
					Rs2Bank.withdrawOne(id);
					sleepUntil(this::hasPouchInInventory, 2_500);
					return;
				}
			}
			caps.pouchMayHold.clear();
			job = null;
			return;
		}
		// "Empty to bank" only shows with no compatible secondaries in the bag.
		Set<Integer> pouchOnly = new HashSet<>();
		for (int id : SweepItems.REAGENT_POUCHES)
		{
			pouchOnly.add(id);
		}
		if (Rs2Inventory.items(i -> !pouchOnly.contains(i.getId())).findAny().isPresent())
		{
			Rs2Bank.depositAllExcept(pouchOnly.toArray(new Integer[0]));
			if (sleepUntil(() -> Rs2Inventory.items(i -> !pouchOnly.contains(i.getId())).findAny().isEmpty(), 3_000))
			{
				depositFailures = 0;
			}
			else
			{
				depositFailed(pouchOnly);
			}
			return;
		}
		int epoch = Rs2Bank.getBankLiveEpoch();
		if (!clickPouchInBank("empty"))
		{
			warnOnce("pouch-empty", "Couldn't find Empty on the reagent pouch; its contents won't show in the bank counts.");
		}
		else
		{
			// Times out harmlessly when the pouch was already empty.
			sleepUntil(() -> Rs2Bank.getBankLiveEpoch() != epoch, 2_400);
		}
		caps.pouchMayHold.clear();
		job = null;
	}

	// ---------------------------------------------------------------- PROCESS

	private void processTick()
	{
		if (job == null)
		{
			processDone = true;
			return;
		}
		if (Rs2Bank.isOpen())
		{
			Rs2Bank.closeBank();
			sleepUntil(() -> !Rs2Bank.isOpen(), 2_000);
			return;
		}
		if (Rs2Dialogue.hasContinue())
		{
			Rs2Dialogue.clickContinue();
			sleepUntil(() -> !Rs2Dialogue.hasContinue(), 2_000);
			return;
		}
		if (job.kind == Job.Kind.CLEAN)
		{
			cleanTick();
		}
		else
		{
			makeTick();
		}
	}

	private void cleanTick()
	{
		int grimy = job.herb.grimyId;
		int before = Rs2Inventory.itemQuantity(grimy);
		if (before == 0)
		{
			processDone = true;
			return;
		}
		boolean ok;
		if (job.degrime && !degrimeBroken)
		{
			ok = Rs2Magic.cast(MagicAction.DEGRIME) && sleepUntil(() -> Rs2Inventory.itemQuantity(grimy) < before, 7_000);
			if (!ok && ++degrimeFailures >= 2)
			{
				degrimeBroken = true;
				warnOnce("degrime", "Degrime didn't clean anything twice (spellbook, Magic 70, A Kingdom Divided, runes?): cleaning by hand.");
			}
		}
		else
		{
			Rs2Inventory.cleanHerbs(InteractOrder.ZIGZAG);
			ok = waitWhileConsuming(() -> Rs2Inventory.itemQuantity(grimy));
		}
		int cleaned = before - Rs2Inventory.itemQuantity(grimy);
		status.herbsCleaned += Math.max(0, cleaned);
		noteProgress(cleaned > 0 || ok);
	}

	private void makeTick()
	{
		if (job.pouch && Rs2Inventory.hasItem(SweepItems.REAGENT_POUCH))
		{
			// The pouch only supplies secondaries while open.
			Rs2Inventory.interact(SweepItems.REAGENT_POUCH, "Open");
			sleepUntil(() -> Rs2Inventory.hasItem(SweepItems.REAGENT_POUCH_OPEN), 2_000);
			return;
		}
		if (!hasInputs())
		{
			processDone = true;
			return;
		}
		int before = Rs2Inventory.itemQuantity(job.onId);
		int secBefore = job.pouch ? Rs2Inventory.itemQuantity(job.pouchSecondaryId) : 0;
		if (!Rs2Inventory.combine(job.useId, job.onId))
		{
			noteProgress(false);
			return;
		}
		boolean reacted = sleepUntil(() -> Rs2Widget.isProductionWidgetOpen() || Rs2Inventory.itemQuantity(job.onId) < before, 3_000);
		boolean menu = reacted && Rs2Widget.isProductionWidgetOpen();
		if (menu)
		{
			// The make-X quantity sticks once set: click "All" only until it's proven to stick.
			if (!allQuantitySet)
			{
				Rs2Widget.clickWidget(InterfaceID.Skillmulti.ALL);
				humanGap();
			}
			Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
			sleepUntil(() -> !Rs2Widget.isProductionWidgetOpen(), 2_000);
			waitWhileConsuming(() -> Rs2Inventory.itemQuantity(job.onId));
		}
		else if (reacted)
		{
			// No make-X menu (e.g. super combat): one product per click, next click next tick.
			sleepUntil(() -> Rs2Inventory.itemQuantity(job.onId) < before, 1_800);
		}
		int made = before - Rs2Inventory.itemQuantity(job.onId);
		credit(made);
		noteGoggleSaves(made);
		if (menu)
		{
			// Made just one with more to go: the quantity wasn't "All", click it next time.
			allQuantitySet = !(made == 1 && hasInputs());
		}

		if (job.pouch && made <= secBefore && Rs2Inventory.itemQuantity(job.onId) > 0
			&& Rs2Inventory.itemQuantity(job.pouchSecondaryId) == 0)
		{
			// Only the one in the bag got used: the pouch didn't supply this secondary.
			caps.pouchRefused.add(job.pouchSecondaryId);
			warnOnce("pouch-refused:" + job.pouchSecondaryId, "The reagent pouch didn't supply "
				+ itemName(job.pouchSecondaryId) + ": 14 a trip for it.");
			processDone = true;
			return;
		}
		noteProgress(made > 0);
	}

	/**
	 * Secondaries the goggles saved. Plain trips bring exactly one secondary per product, so any
	 * left once the base runs out were saved. Pouch trips are worked out at the next Fill
	 * ({@link #notePouchFill}).
	 */
	private void noteGoggleSaves(int made)
	{
		if (made <= 0 || (job.kind != Job.Kind.BREW && job.kind != Job.Kind.UPGRADE))
		{
			return;
		}
		boolean baseUsedUp = Rs2Inventory.itemQuantity(job.onId) == 0;
		if (job.pouch)
		{
			lastMadeWithPouch = Math.max(0, lastMadeWithPouch) + made;
			// Only a make that ran out of unf (not secondaries) has a known starting pool.
			lastBagSecAfterMake = baseUsedUp ? Rs2Inventory.itemQuantity(job.pouchSecondaryId) : -1;
			return;
		}
		Job.Need sec = job.loadout.get(0);
		Job.Need base = job.loadout.get(1);
		if (baseUsedUp && sec.qty == base.qty && sec.id == job.useId)
		{
			int left = Rs2Inventory.itemQuantity(sec.id);
			if (left > 0 && left < base.qty)
			{
				status.secondariesSaved += left;
			}
		}
	}

	private boolean hasInputs()
	{
		if (Rs2Inventory.itemQuantity(job.useId) <= 0 || Rs2Inventory.itemQuantity(job.onId) <= 0)
		{
			return false;
		}
		for (Job.Need n : job.loadout)
		{
			if (n.id != job.useId && n.id != job.onId && Rs2Inventory.itemQuantity(n.id) <= 0)
			{
				return false;
			}
		}
		return true;
	}

	/** Waits while {@code remaining} keeps dropping; returns whether it dropped at all. */
	private boolean waitWhileConsuming(IntSupplier remaining)
	{
		int start = remaining.getAsInt();
		int last = start;
		while (last > 0 && isRunning() && !stopRequested && !Thread.currentThread().isInterrupted())
		{
			final int seen = last;
			if (!sleepUntil(() -> remaining.getAsInt() != seen, STALL_MS))
			{
				if (!Rs2Player.isAnimating())
				{
					break;
				}
				continue;
			}
			last = remaining.getAsInt();
		}
		return remaining.getAsInt() < start;
	}

	private void credit(int made)
	{
		if (made <= 0)
		{
			return;
		}
		switch (job.kind)
		{
			case GRIND:
				status.ground += made;
				break;
			case UNF:
				status.unfMade += made;
				break;
			default:
				status.potionsMade += made;
				break;
		}
	}

	/** Two attempts in a row with nothing consumed: give up on this job for the session. */
	private void noteProgress(boolean progressed)
	{
		if (progressed)
		{
			processStalls = 0;
			return;
		}
		if (++processStalls >= 2)
		{
			caps.failed.add(job.key);
			warnOnce("failed:" + job.key, job.label + " made no progress twice: skipping it this sweep.");
			processDone = true;
		}
	}

	// ---------------------------------------------------------------- observation helpers

	private void refreshCapabilities()
	{
		caps.level = Rs2Player.getBoostedSkillLevel(Skill.HERBLORE);
		boolean pouchOwned = hasPouchAnywhere();
		if (settings.pouch && !pouchOwned)
		{
			warnOnce("pouch-missing", "Reagent pouch is on in the panel but isn't in the inventory or bank: 14 a trip instead.");
		}
		caps.pouch = settings.pouch && pouchOwned && !warned.contains("pouch-fill");

		caps.degrime = false;
		caps.degrimeSlots = 0;
		if (settings.degrime && !degrimeBroken)
		{
			boolean spell = Rs2Spells.DEGRIME.hasRequirements();
			boolean runes = Rs2Magic.getMissingRunes(Rs2Spells.DEGRIME, 1, RuneFilter.builder().includeBank(true).build()).isEmpty();
			if (spell && runes)
			{
				caps.degrime = true;
				caps.degrimeSlots = degrimeSlots();
			}
			else
			{
				warnOnce("degrime-off", "Degrime unavailable (" + (spell ? "no runes" : "not on Arceuus or Magic below 70")
					+ "): cleaning by hand.");
			}
		}
	}

	/** Slots the Degrime runes will take: the rune pouch if it covers them, else one per loose rune type. */
	private int degrimeSlots()
	{
		RuneFilter pouchAndGear = RuneFilter.builder().includeInventory(false).includeBank(false).build();
		if (Rs2Inventory.hasRunePouch() && Rs2Magic.getMissingRunes(Rs2Spells.DEGRIME, 1, pouchAndGear).isEmpty())
		{
			return 1;
		}
		RuneFilter gearOnly = RuneFilter.builder().includeInventory(false).includeRunePouch(false).includeBank(false).build();
		return Rs2Magic.getMissingRunes(Rs2Spells.DEGRIME, 1, gearOnly).size();
	}

	private Planner.BankView bankView()
	{
		return new Planner.BankView()
		{
			@Override
			public int count(int itemId)
			{
				return bankCount(itemId) + Rs2Inventory.itemQuantity(itemId);
			}

			@Override
			public boolean isStackable(int itemId)
			{
				Rs2ItemModel row = Rs2Bank.get(i -> i.getId() == itemId);
				if (row != null)
				{
					return row.isStackable();
				}
				Rs2ItemModel inv = Rs2Inventory.get(itemId);
				if (inv != null)
				{
					return inv.isStackable();
				}
				return SweepItems.KNOWN_STACKABLE.contains(itemId);
			}
		};
	}

	private void publishCounts(Planner.BankView view)
	{
		Map<Integer, Integer> counts = new HashMap<>();
		for (int id : Planner.relevantItems())
		{
			counts.put(id, view.count(id));
		}
		status.bankCounts = Collections.unmodifiableMap(counts);
	}

	/**
	 * Bank quantity of exactly this item id. Not {@code Rs2Bank.count(id)}: when the id isn't in the
	 * bank that falls back to a same-name match, which would turn "empty bird nest" into any
	 * "Bird nest" (seeds, rings, eggs) and "charged alchemist's amulet" into an uncharged one.
	 * Every Rs2Bank withdraw here is guarded by this being > 0, so those calls hit the exact row.
	 */
	private static int bankCount(int itemId)
	{
		return Rs2Bank.getAll(i -> i.getId() == itemId).mapToInt(Rs2ItemModel::getQuantity).sum();
	}

	private boolean hasPouchInInventory()
	{
		return Rs2Inventory.hasItem(SweepItems.REAGENT_POUCHES);
	}

	private boolean hasPouchAnywhere()
	{
		if (hasPouchInInventory())
		{
			return true;
		}
		for (int id : SweepItems.REAGENT_POUCHES)
		{
			if (bankCount(id) > 0)
			{
				return true;
			}
		}
		return false;
	}

	/**
	 * Clicks the reagent pouch's bank-side option starting with {@code verb} ("fill" / "empty").
	 * With the bank open the pouch shows Fill or Empty (to bank) by itself, so the label is read
	 * from the widget rather than assumed.
	 */
	private boolean clickPouchInBank(String verb)
	{
		Rs2ItemModel pouch = Rs2Inventory.get(SweepItems.REAGENT_POUCHES);
		if (pouch == null)
		{
			return false;
		}
		int slot = pouch.getSlot();
		String action = Microbot.getClientThread().runOnClientThreadOptional(() ->
		{
			Widget items = Microbot.getClient().getWidget(InterfaceID.Bankside.ITEMS);
			if (items == null || items.getChildren() == null)
			{
				return null;
			}
			for (Widget child : items.getChildren())
			{
				if (child == null || child.getIndex() != slot || child.getActions() == null)
				{
					continue;
				}
				for (String a : child.getActions())
				{
					if (a != null && Text.removeTags(a).toLowerCase().startsWith(verb))
					{
						return Text.removeTags(a);
					}
				}
			}
			return null;
		}).orElse(null);
		return action != null && Rs2Inventory.interact(pouch, action);
	}

	private void updateXp()
	{
		if (!status.running || startXp < 0)
		{
			return;
		}
		int xp = currentXp();
		if (xp > 0)
		{
			status.xpGained = Math.max(0, xp - startXp);
		}
	}

	private static int currentXp()
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getClient().getSkillExperience(Skill.HERBLORE)).orElse(-1);
	}

	static String itemName(int id)
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getItemManager().getItemComposition(id).getName())
			.orElse("item " + id);
	}

	private void warnOnce(String key, String message)
	{
		if (warned.add(key))
		{
			Microbot.log("[Herb Sweep] " + message);
			List<String> list = new ArrayList<>(status.warnings);
			list.add(message);
			status.warnings = Collections.unmodifiableList(list);
		}
	}

	private static String label(State s)
	{
		switch (s)
		{
			case BANK:
				return "Banking";
			case PROCESS:
				return "Making";
			case DONE:
				return "Done";
			default:
				return "Idle";
		}
	}

	@Override
	public void shutdown()
	{
		super.shutdown();
		status.running = false;
		status.state = "Idle";
		job = null;
		trip = null;
		startRequested = false;
		stopRequested = false;
	}
}
