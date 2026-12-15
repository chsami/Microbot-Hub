package net.runelite.client.plugins.microbot.herbsweep.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.herbsweep.data.Grindable;
import net.runelite.client.plugins.microbot.herbsweep.data.Herb;
import net.runelite.client.plugins.microbot.herbsweep.data.Potion;
import net.runelite.client.plugins.microbot.herbsweep.data.SweepItems;
import net.runelite.client.plugins.microbot.herbsweep.data.Upgrade;

/**
 * Picks the next bank trip from what's available. Pure: no game calls, so it is unit-tested
 * ({@code HerbSweepPlannerTest}) and re-run on every bank visit; the sweep's progress lives in
 * the bank, not in the script.
 * <p>
 * Order: grind the ticked secondaries, then each ticked herb (clean, unf, potion) in sweep order,
 * then the ticked upgrades top to bottom. A herb whose secondary is missing is cleaned and made
 * into unf, then skipped with a reason.
 */
public final class Planner
{
	public static final int INVENTORY = 28;
	/** Below this many secondaries in the bank a normal 14-a-trip run finishes them; no pouch. */
	public static final int POUCH_MIN_SECONDARIES = 15;
	/** Pouch trip: pouch + 1 secondary + 26 unf. */
	public static final int POUCH_BATCH = 26;
	private static final int PLAIN_BATCH = 14;

	/** What the bank (plus the inventory, which is about to be deposited) holds. */
	public interface BankView
	{
		int count(int itemId);

		boolean isStackable(int itemId);
	}

	/** What the player can do right now; filled in by the script from observed state. */
	public static final class Capabilities
	{
		public int level = 1;
		/** Degrime castable: spellbook, Magic level and runes (pouch, staff or bank) all checked. */
		public boolean degrime;
		/** Inventory slots the Degrime runes take (rune pouch, or loose nature / earth stacks). */
		public int degrimeSlots;
		/** Reagent pouch switched on and owned (inventory or bank). */
		public boolean pouch;
		public Set<Integer> pouchRefused = new HashSet<>();
		/** Secondaries filled into the pouch this session; it may still hold some. */
		public Set<Integer> pouchMayHold = new HashSet<>();
		/** Jobs that stalled twice this session (e.g. a level the table got wrong). */
		public Set<String> failed = new HashSet<>();
		/** Item names for skip reasons. */
		public IntFunction<String> itemNames = id -> "item " + id;
	}

	public static final class Result
	{
		/** Null when the sweep is finished. */
		public final Job job;
		/** Human-readable reasons work was skipped, in sweep order. */
		public final List<String> skipped;

		Result(Job job, List<String> skipped)
		{
			this.job = job;
			this.skipped = Collections.unmodifiableList(skipped);
		}
	}

	private Planner()
	{
	}

	public static Result next(SweepSettings s, Capabilities caps, BankView bank)
	{
		List<String> skipped = new ArrayList<>();

		for (Grindable g : Grindable.values())
		{
			if (!s.grindOn(g) || bank.count(g.rawId) <= 0)
			{
				continue;
			}
			String key = "GRIND:" + g.name();
			if (caps.failed.contains(key))
			{
				skipped.add(g.displayName + ": grinding stalled earlier, skipped");
				continue;
			}
			if (bank.count(SweepItems.PESTLE_AND_MORTAR) <= 0)
			{
				skipped.add(g.displayName + ": no pestle and mortar");
				continue;
			}
			int raw = bank.count(g.rawId);
			int n = bank.isStackable(g.rawId) ? raw : Math.min(INVENTORY - 1, raw);
			return done(Job.builder(Job.Kind.GRIND, key, "Grind " + g.displayName)
				.use(SweepItems.PESTLE_AND_MORTAR, g.rawId)
				.count(n)
				.loadout(List.of(new Job.Need(SweepItems.PESTLE_AND_MORTAR, 1), new Job.Need(g.rawId, n)))
				.build(), skipped);
		}

		for (Herb herb : herbOrder(s))
		{
			if (!s.choice(herb).enabled)
			{
				continue;
			}
			Job job = herbJob(s, caps, bank, herb, skipped);
			if (job != null)
			{
				return done(job, skipped);
			}
		}

		for (Upgrade u : Upgrade.values())
		{
			if (!s.upgradeOn(u))
			{
				continue;
			}
			Job job = upgradeJob(caps, bank, u, skipped);
			if (job != null)
			{
				return done(job, skipped);
			}
		}
		return new Result(null, skipped);
	}

	public static List<Herb> herbOrder(SweepSettings s)
	{
		List<Herb> herbs = new ArrayList<>(List.of(Herb.values()));
		Comparator<Herb> byLevel = Comparator.comparingInt(h -> h.unfLevel);
		herbs.sort(SweepSettings.ORDER_HIGH_FIRST.equals(s.order) ? byLevel.reversed() : byLevel);
		return herbs;
	}

	private static Job herbJob(SweepSettings s, Capabilities caps, BankView bank, Herb herb, List<String> skipped)
	{
		Potion potion = s.potionFor(herb);
		String name = herb.displayName;

		// 1. Clean every grimy one we can.
		if (herb.hasGrimy() && bank.count(herb.grimyId) > 0)
		{
			String key = "CLEAN:" + herb.name();
			if (caps.level < herb.cleanLevel)
			{
				skipped.add(name + ": cleaning needs Herblore " + herb.cleanLevel);
			}
			else if (!caps.failed.contains(key))
			{
				boolean degrime = caps.degrime;
				int slots = INVENTORY - (degrime ? caps.degrimeSlots : 0);
				int n = Math.min(slots, bank.count(herb.grimyId));
				return Job.builder(Job.Kind.CLEAN, key, "Clean " + name)
					.onId(herb.grimyId)
					.count(n)
					.loadout(List.of(new Job.Need(herb.grimyId, n)))
					.herb(herb, degrime)
					.build();
			}
		}
		if (s.cleanOnly(herb))
		{
			return null;
		}

		// 2. Clean herb + vessel -> unf (the vessel the chosen potion needs; water otherwise).
		int vessel = potion != null ? potion.vesselId : ItemID.VIAL_WATER;
		int unf = potion != null ? potion.unfId : herb.unfId;
		int unfLevel = potion != null ? potion.unfLevel : herb.unfLevel;
		int clean = bank.count(herb.cleanId);
		if (clean > 0)
		{
			String key = "UNF:" + herb.name() + ":" + unf;
			if (caps.level < unfLevel)
			{
				skipped.add(name + ": unfinished potion needs Herblore " + unfLevel);
			}
			else if (bank.count(vessel) <= 0)
			{
				skipped.add(name + ": no " + vesselName(vessel) + " for the unfinished potions");
			}
			else if (!caps.failed.contains(key))
			{
				int n = Math.min(PLAIN_BATCH, Math.min(clean, bank.count(vessel)));
				return Job.builder(Job.Kind.UNF, key, (potion != null && vessel != ItemID.VIAL_WATER ? potion.displayName + " " : name + " ") + "(unf)")
					.use(herb.cleanId, vessel)
					.count(n)
					.loadout(List.of(new Job.Need(herb.cleanId, n), new Job.Need(vessel, n)))
					.build();
			}
		}
		if (potion == null)
		{
			return null;
		}

		// 3. Unf + secondary -> potion.
		int unfCount = bank.count(unf);
		if (unfCount <= 0)
		{
			return null;
		}
		String key = "BREW:" + potion.name();
		if (caps.level < potion.level)
		{
			skipped.add(potion.displayName + ": needs Herblore " + potion.level);
			return null;
		}
		if (caps.failed.contains(key))
		{
			skipped.add(potion.displayName + ": stalled earlier, skipped");
			return null;
		}
		return brewJob(caps, bank, Job.Kind.BREW, key, potion.displayName, unf, unfCount,
			new int[]{potion.secondaryId}, 1, new int[0], skipped);
	}

	private static Job upgradeJob(Capabilities caps, BankView bank, Upgrade u, List<String> skipped)
	{
		if (caps.level < u.level)
		{
			if (anyBase(bank, u))
			{
				skipped.add(u.displayName + ": needs Herblore " + u.level);
			}
			return null;
		}
		String keyBase = "UPGRADE:" + u.name();
		boolean sawBase = false;
		for (int dose = 4; dose >= 1; dose--)
		{
			int base = u.baseByDose[dose - 1];
			if (base <= 0 || bank.count(base) <= 0)
			{
				continue;
			}
			sawBase = true;
			String key = keyBase + ":" + dose;
			if (caps.failed.contains(key))
			{
				continue;
			}
			int per = u.shape == Upgrade.Shape.PER_DOSE ? u.amount * dose : u.amount;
			int[] extra = u == Upgrade.SUPER_COMBAT ? Upgrade.SUPER_COMBAT_EXTRA_BASES : new int[0];
			String label = u.displayName + (u.shape == Upgrade.Shape.PER_DOSE ? " (" + dose + ")" : "");
			Job job = brewJob(caps, bank, Job.Kind.UPGRADE, key, label, base, bank.count(base),
				u.secondaryIds, per, extra, null);
			if (job != null)
			{
				return job;
			}
		}
		if (sawBase)
		{
			skipped.add(u.displayName + ": not enough " + secondaryNames(caps, u.secondaryIds)
				+ (u == Upgrade.SUPER_COMBAT ? " or 4-dose supers" : ""));
		}
		return null;
	}

	/**
	 * Base item (unf or potion) + secondary. Picks the first secondary the bank has enough of for
	 * one product, then sizes the trip: 26 with the reagent pouch, a full stack's worth when the
	 * secondary stacks, else half an inventory.
	 */
	private static Job brewJob(Capabilities caps, BankView bank, Job.Kind kind, String key, String label,
		int base, int baseCount, int[] secondaries, int per, int[] extraBases, List<String> skipped)
	{
		int secondary = -1;
		int secCount = 0;
		for (int id : secondaries)
		{
			if (bank.count(id) >= per)
			{
				secondary = id;
				secCount = bank.count(id);
				break;
			}
		}
		int primary = secondaries[0];
		if (secondary < 0)
		{
			if (caps.pouch && caps.pouchMayHold.contains(primary))
			{
				return pouchEmpty(primary);
			}
			if (skipped != null)
			{
				skipped.add(label + ": no " + secondaryNames(caps, secondaries) + ", skipped");
			}
			return null;
		}

		int extrasAvailable = Integer.MAX_VALUE;
		for (int id : extraBases)
		{
			extrasAvailable = Math.min(extrasAvailable, bank.count(id));
		}
		if (extrasAvailable <= 0)
		{
			return null;
		}

		boolean stackable = bank.isStackable(secondary);
		int maxBySecondary = secCount / per;
		int maxProducts = Math.min(baseCount, Math.min(maxBySecondary, extrasAvailable));
		int basesPerProduct = 1 + extraBases.length;

		// A pouch fill needs a decent stack in the bank; a small rest goes the plain way, after
		// pulling back whatever the pouch still holds of it.
		boolean pouchEligible = caps.pouch && !stackable && per == 1 && extraBases.length == 0
			&& !caps.pouchRefused.contains(secondary) && !SweepItems.POUCH_REFUSES.contains(secondary);
		if (pouchEligible && caps.pouchMayHold.contains(secondary) && secCount < POUCH_MIN_SECONDARIES)
		{
			return pouchEmpty(secondary);
		}
		if (pouchEligible && secCount >= POUCH_MIN_SECONDARIES)
		{
			int n = Math.min(POUCH_BATCH, baseCount);
			return Job.builder(kind, key, label)
				.use(secondary, base)
				.count(n)
				.pouch(secondary)
				.loadout(List.of(new Job.Need(secondary, 1), new Job.Need(base, n)))
				.build();
		}

		int n;
		if (stackable)
		{
			n = Math.min(maxProducts, (INVENTORY - 1) / basesPerProduct);
		}
		else
		{
			n = Math.min(maxProducts, INVENTORY / (basesPerProduct + per));
		}
		if (n <= 0)
		{
			return null;
		}
		List<Job.Need> loadout = new ArrayList<>();
		loadout.add(new Job.Need(secondary, n * per));
		loadout.add(new Job.Need(base, n));
		for (int id : extraBases)
		{
			loadout.add(new Job.Need(id, n));
		}
		return Job.builder(kind, key, label)
			.use(secondary, base)
			.count(n)
			.loadout(loadout)
			.build();
	}

	/**
	 * How many of the secondary to withdraw before Fill. Fill moves every one in the bag into the
	 * pouch, so one always stays in the bank: it's withdrawn after Fill and used on the first unf
	 * (an unf can't be used on the pouch itself).
	 */
	public static int pouchFillWithdrawal(int inBank)
	{
		return Math.min(POUCH_BATCH, inBank - 1);
	}

	/** What to click after Fill to leave exactly one secondary in the bag. */
	public enum ToOne
	{
		NOTHING,
		WITHDRAW_ONE,
		DEPOSIT_ONE,
		DEPOSIT_ALL_WITHDRAW_ONE
	}

	/** Fewest clicks, given the leftover Fill left in the bag (observed, so every slot is current). */
	public static ToOne toOne(int leftAfterFill)
	{
		if (leftAfterFill == 1)
		{
			return ToOne.NOTHING;
		}
		if (leftAfterFill == 0)
		{
			return ToOne.WITHDRAW_ONE;
		}
		return leftAfterFill == 2 ? ToOne.DEPOSIT_ONE : ToOne.DEPOSIT_ALL_WITHDRAW_ONE;
	}

	/**
	 * Secondaries the goggles saved on the last pouch make, when the fill before it topped the
	 * pouch to 26 (so that make started with 26 + 1 in the bag). {@code heldBefore} = what the
	 * pouch held at this fill (26 - moved, known when Fill left some behind); {@code bagAfterMake}
	 * = secondaries in the bag when that make ran out of unf. -1 when it doesn't add up.
	 */
	public static int goggleSaves(int heldBefore, int bagAfterMake, int made)
	{
		int saved = heldBefore + bagAfterMake - (POUCH_BATCH + 1 - made);
		return saved >= 0 && saved <= made ? saved : -1;
	}

	private static Job pouchEmpty(int secondary)
	{
		return Job.builder(Job.Kind.POUCH_EMPTY, "POUCH_EMPTY:" + secondary, "Empty reagent pouch to bank")
			.onId(secondary)
			.build();
	}

	private static boolean anyBase(BankView bank, Upgrade u)
	{
		for (int id : u.baseByDose)
		{
			if (id > 0 && bank.count(id) > 0)
			{
				return true;
			}
		}
		return false;
	}

	/** Every item whose bank count the panel shows or the planner reads. */
	public static Set<Integer> relevantItems()
	{
		Set<Integer> ids = new LinkedHashSet<>();
		for (Herb h : Herb.values())
		{
			if (h.hasGrimy())
			{
				ids.add(h.grimyId);
			}
			ids.add(h.cleanId);
			ids.add(h.unfId);
		}
		for (Potion p : Potion.values())
		{
			ids.add(p.vesselId);
			ids.add(p.unfId);
			ids.add(p.secondaryId);
		}
		for (Upgrade u : Upgrade.values())
		{
			for (int id : u.baseByDose)
			{
				if (id > 0)
				{
					ids.add(id);
				}
			}
			for (int id : u.secondaryIds)
			{
				ids.add(id);
			}
		}
		for (int id : Upgrade.SUPER_COMBAT_EXTRA_BASES)
		{
			ids.add(id);
		}
		for (Grindable g : Grindable.values())
		{
			ids.add(g.rawId);
			ids.add(g.productId);
		}
		ids.add(SweepItems.PESTLE_AND_MORTAR);
		return ids;
	}

	private static String vesselName(int vessel)
	{
		if (vessel == ItemID.VIAL_COCONUT_MILK)
		{
			return "coconut milk";
		}
		if (vessel == ItemID.VIAL_BLOOD)
		{
			return "vials of blood";
		}
		return "vials of water";
	}

	private static String secondaryNames(Capabilities caps, int[] ids)
	{
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < ids.length; i++)
		{
			if (i > 0)
			{
				sb.append(" / ");
			}
			sb.append(caps.itemNames.apply(ids[i]));
		}
		return sb.toString();
	}

	private static Result done(Job job, List<String> skipped)
	{
		return new Result(job, skipped);
	}
}
