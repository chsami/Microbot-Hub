package net.runelite.client.plugins.microbot.herbsweep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.herbsweep.data.Grindable;
import net.runelite.client.plugins.microbot.herbsweep.data.Herb;
import net.runelite.client.plugins.microbot.herbsweep.data.Potion;
import net.runelite.client.plugins.microbot.herbsweep.data.SweepItems;
import net.runelite.client.plugins.microbot.herbsweep.data.Upgrade;
import net.runelite.client.plugins.microbot.herbsweep.plan.Job;
import net.runelite.client.plugins.microbot.herbsweep.plan.Planner;
import net.runelite.client.plugins.microbot.herbsweep.plan.SweepSettings;
import org.junit.jupiter.api.Test;

class HerbSweepPlannerTest
{
	private static final class Bank implements Planner.BankView
	{
		final Map<Integer, Integer> counts = new HashMap<>();
		final Set<Integer> stackable = new HashSet<>(SweepItems.KNOWN_STACKABLE);

		Bank with(int id, int n)
		{
			counts.put(id, n);
			return this;
		}

		@Override
		public int count(int itemId)
		{
			return counts.getOrDefault(itemId, 0);
		}

		@Override
		public boolean isStackable(int itemId)
		{
			return stackable.contains(itemId);
		}
	}

	private static SweepSettings only(Herb herb, String product)
	{
		SweepSettings s = new SweepSettings();
		s.herbs.put(herb.name(), new SweepSettings.HerbChoice(true, product));
		return s;
	}

	private static Planner.Capabilities caps(int level)
	{
		Planner.Capabilities c = new Planner.Capabilities();
		c.level = level;
		return c;
	}

	@Test
	void cleansThenUnfThenBrews()
	{
		SweepSettings s = only(Herb.RANARR, Potion.PRAYER.name());
		Bank bank = new Bank().with(ItemID.UNIDENTIFIED_RANARR, 40).with(ItemID.VIAL_WATER, 100).with(ItemID.SNAPE_GRASS, 100);

		Job clean = Planner.next(s, caps(99), bank).job;
		assertEquals(Job.Kind.CLEAN, clean.kind);
		assertEquals(28, clean.count);

		bank.with(ItemID.UNIDENTIFIED_RANARR, 0).with(ItemID.RANARR_WEED, 40);
		Job unf = Planner.next(s, caps(99), bank).job;
		assertEquals(Job.Kind.UNF, unf.kind);
		assertEquals(14, unf.count);
		assertEquals(ItemID.RANARR_WEED, unf.useId);
		assertEquals(ItemID.VIAL_WATER, unf.onId);

		bank.with(ItemID.RANARR_WEED, 0).with(ItemID.RANARRVIAL, 40);
		Job brew = Planner.next(s, caps(99), bank).job;
		assertEquals(Job.Kind.BREW, brew.kind);
		assertEquals(ItemID.SNAPE_GRASS, brew.useId);
		assertEquals(14, brew.count);
	}

	@Test
	void noSecondaryStillMakesUnfThenMovesOn()
	{
		SweepSettings s = only(Herb.RANARR, Potion.PRAYER.name());
		s.herbs.put(Herb.GUAM.name(), new SweepSettings.HerbChoice(true, SweepSettings.CLEAN_ONLY));
		Bank bank = new Bank().with(ItemID.RANARR_WEED, 10).with(ItemID.VIAL_WATER, 100).with(ItemID.UNIDENTIFIED_TORSTOL, 5);

		Job unf = Planner.next(s, caps(99), bank).job;
		assertEquals(Job.Kind.UNF, unf.kind);

		bank.with(ItemID.RANARR_WEED, 0).with(ItemID.RANARRVIAL, 10);
		Planner.Result r = Planner.next(s, caps(99), bank);
		assertNull(r.job, "no snape grass and nothing else ticked: sweep done, not stuck");
		assertTrue(r.skipped.stream().anyMatch(x -> x.contains("Prayer potion")));
	}

	@Test
	void sweepsHerbsLowLevelFirstAndSkipsOff()
	{
		SweepSettings s = only(Herb.TORSTOL, SweepSettings.UNF_ONLY);
		s.herbs.put(Herb.GUAM.name(), new SweepSettings.HerbChoice(true, SweepSettings.UNF_ONLY));
		s.herbs.put(Herb.IRIT.name(), new SweepSettings.HerbChoice(false, SweepSettings.UNF_ONLY));
		Bank bank = new Bank().with(ItemID.TORSTOL, 5).with(ItemID.GUAM_LEAF, 5).with(ItemID.IRIT_LEAF, 5).with(ItemID.VIAL_WATER, 50);

		assertEquals(ItemID.GUAM_LEAF, Planner.next(s, caps(99), bank).job.useId);
		s.order = SweepSettings.ORDER_HIGH_FIRST;
		assertEquals(ItemID.TORSTOL, Planner.next(s, caps(99), bank).job.useId);
	}

	@Test
	void levelTooLowToBrewIsSkipped()
	{
		SweepSettings s = only(Herb.TOADFLAX, Potion.SARADOMIN_BREW.name());
		Bank bank = new Bank().with(ItemID.TOADFLAXVIAL, 10).with(ItemID.CRUSHED_BIRD_NEST, 10);
		Planner.Result r = Planner.next(s, caps(70), bank);
		assertNull(r.job);
		assertTrue(r.skipped.stream().anyMatch(x -> x.contains("81")));
	}

	@Test
	void coconutMilkChainUsesItsOwnUnf()
	{
		SweepSettings s = only(Herb.TOADFLAX, Potion.ANTIDOTE_PLUS.name());
		Bank bank = new Bank().with(ItemID.TOADFLAX, 10).with(ItemID.VIAL_COCONUT_MILK, 10).with(ItemID.VIAL_WATER, 10);
		Job unf = Planner.next(s, caps(99), bank).job;
		assertEquals(ItemID.VIAL_COCONUT_MILK, unf.onId);
	}

	@Test
	void reagentPouchMakes26()
	{
		SweepSettings s = only(Herb.RANARR, Potion.PRAYER.name());
		Planner.Capabilities c = caps(99);
		c.pouch = true;
		Bank bank = new Bank().with(ItemID.RANARRVIAL, 100).with(ItemID.SNAPE_GRASS, 100);
		Job j = Planner.next(s, c, bank).job;
		assertTrue(j.pouch);
		assertEquals(26, j.count);
		assertEquals(ItemID.SNAPE_GRASS, j.pouchSecondaryId);
	}

	@Test
	void reagentPouchEmptiedBeforeASmallRest()
	{
		SweepSettings s = only(Herb.RANARR, Potion.PRAYER.name());
		Planner.Capabilities c = caps(99);
		c.pouch = true;
		c.pouchMayHold.add(ItemID.SNAPE_GRASS);
		Bank bank = new Bank().with(ItemID.RANARRVIAL, 30).with(ItemID.SNAPE_GRASS, 3);
		assertEquals(Job.Kind.POUCH_EMPTY, Planner.next(s, c, bank).job.kind);

		c.pouchMayHold.clear();
		Job plain = Planner.next(s, c, bank).job;
		assertFalse(plain.pouch);
		assertEquals(3, plain.count);
	}

	@Test
	void stackableSecondaryFillsTheBag()
	{
		SweepSettings s = only(Herb.DWARF_WEED, Potion.ANCIENT_BREW.name());
		Bank bank = new Bank().with(ItemID.DWARFWEEDVIAL, 100).with(ItemID.NIHIL_DUST, 500);
		Planner.Capabilities c = caps(99);
		c.pouch = true;
		Job j = Planner.next(s, c, bank).job;
		assertFalse(j.pouch, "stackables never use the pouch");
		assertEquals(27, j.count);
	}

	@Test
	void perDoseUpgradeTakesMatchingSecondaries()
	{
		SweepSettings s = new SweepSettings();
		s.upgrades.add(Upgrade.STAMINA.name());
		Bank bank = new Bank().with(ItemID._3DOSE2ENERGY, 50).with(ItemID.AMYLASE, 30);
		Job j = Planner.next(s, caps(99), bank).job;
		assertEquals(Job.Kind.UPGRADE, j.kind);
		assertEquals(10, j.count, "30 amylase / 3 per (3)-dose");
		assertEquals(30, j.loadout.get(0).qty);
	}

	@Test
	void superCombatNeedsAllFourDoseBases()
	{
		SweepSettings s = new SweepSettings();
		s.upgrades.add(Upgrade.SUPER_COMBAT.name());
		Bank bank = new Bank().with(ItemID._4DOSE2ATTACK, 20).with(ItemID._4DOSE2STRENGTH, 20).with(ItemID.TORSTOLVIAL, 20);
		assertNull(Planner.next(s, caps(99), bank).job, "no super defence(4)");

		bank.with(ItemID._4DOSE2DEFENSE, 20);
		Job j = Planner.next(s, caps(99), bank).job;
		assertNotNull(j);
		assertEquals(7, j.count);
		assertEquals(ItemID.TORSTOLVIAL, j.useId, "torstol unf is accepted when there's no torstol");
	}

	@Test
	void degrimeLeavesRoomForRunes()
	{
		SweepSettings s = only(Herb.GUAM, SweepSettings.CLEAN_ONLY);
		Planner.Capabilities c = caps(99);
		c.degrime = true;
		c.degrimeSlots = 2;
		Job j = Planner.next(s, c, new Bank().with(ItemID.UNIDENTIFIED_GUAM, 500)).job;
		assertTrue(j.degrime);
		assertEquals(26, j.count);
	}

	@Test
	void nothingIsGroundUnlessTicked()
	{
		SweepSettings s = SweepSettings.defaults();
		assertTrue(s.grinds.isEmpty(), "grinding must be opt-in");
		s.herbs.put(Herb.GUAM.name(), new SweepSettings.HerbChoice(true, SweepSettings.CLEAN_ONLY));
		Bank bank = new Bank().with(ItemID.UNICORN_HORN, 40).with(SweepItems.PESTLE_AND_MORTAR, 1).with(ItemID.UNIDENTIFIED_GUAM, 40);
		assertEquals(Job.Kind.CLEAN, Planner.next(s, caps(99), bank).job.kind, "untouched horns: straight to the herbs");
	}

	@Test
	void grindsFirstWithAPestle()
	{
		SweepSettings s = SweepSettings.defaults();
		s.grinds.add(Grindable.UNICORN_HORN.name());
		s.herbs.put(Herb.GUAM.name(), new SweepSettings.HerbChoice(true, SweepSettings.CLEAN_ONLY));
		Bank bank = new Bank().with(ItemID.UNICORN_HORN, 40).with(ItemID.UNIDENTIFIED_GUAM, 40);
		assertEquals(Job.Kind.CLEAN, Planner.next(s, caps(99), bank).job.kind, "no pestle: grinding skipped");
		bank.with(SweepItems.PESTLE_AND_MORTAR, 1);
		Job g = Planner.next(s, caps(99), bank).job;
		assertEquals(Job.Kind.GRIND, g.kind);
		assertEquals(27, g.count);
	}

	@Test
	void failedJobIsSkipped()
	{
		SweepSettings s = only(Herb.GUAM, SweepSettings.UNF_ONLY);
		Planner.Capabilities c = caps(99);
		Bank bank = new Bank().with(ItemID.GUAM_LEAF, 10).with(ItemID.VIAL_WATER, 10);
		Job j = Planner.next(s, c, bank).job;
		c.failed.add(j.key);
		assertNull(Planner.next(s, c, bank).job);
	}

	/**
	 * Whole pouch trips, the way the script runs them: withdraw {@link Planner#pouchFillWithdrawal},
	 * Fill (moves all of it, up to 26 in the pouch), withdraw one more if the bag is empty, then
	 * make. 1.0.1 withdrew everything when the bank had 26 or fewer, Fill took the lot, the bag was
	 * empty and it filled/emptied the pouch forever. Every pouch trip must now brew.
	 */
	@Test
	void pouchTripsAlwaysKeepOneToClickAndTheSweepFinishes()
	{
		for (int secondaries = 1; secondaries <= 90; secondaries++)
		{
			for (int unf : new int[]{5, 26, 27, 60, 200})
			{
				simulatePouchSweep(secondaries, unf);
			}
		}
	}

	private static void simulatePouchSweep(int startSecondaries, int startUnf)
	{
		SweepSettings s = only(Herb.RANARR, Potion.PRAYER.name());
		Planner.Capabilities c = caps(99);
		c.pouch = true;
		int bankSec = startSecondaries;
		int pouch = 0;
		int unf = startUnf;
		String where = "start " + startSecondaries + " snape grass, " + startUnf + " unf";

		for (int trip = 0; trip < 200; trip++)
		{
			Bank bank = new Bank().with(ItemID.RANARRVIAL, unf).with(ItemID.SNAPE_GRASS, bankSec);
			Job j = Planner.next(s, c, bank).job;
			if (j == null && !c.pouchMayHold.isEmpty())
			{
				// HerbSweepScript.plan(): nothing left to make -> "Empty reagent pouch to bank" first.
				bankSec += pouch;
				pouch = 0;
				c.pouchMayHold.clear();
				continue;
			}
			if (j == null)
			{
				assertTrue(unf == 0 || bankSec + pouch == 0, where + ": finished with work left");
				assertEquals(0, pouch, where + ": secondaries left hidden in the pouch");
				return;
			}
			if (j.kind == Job.Kind.POUCH_EMPTY)
			{
				bankSec += pouch;
				pouch = 0;
				c.pouchMayHold.clear();
				// The script empties again at the end, so a final empty with nothing to make is fine.
				continue;
			}
			assertEquals(Job.Kind.BREW, j.kind, where);
			int bag;
			if (j.pouch)
			{
				int w = Planner.pouchFillWithdrawal(bankSec);
				assertTrue(w < bankSec, where + ": nothing left in the bank for the click");
				w = Math.max(0, w);
				bankSec -= w;
				int moved = Math.min(w, Planner.POUCH_BATCH - pouch);
				pouch += moved;
				bag = w - moved;
				c.pouchMayHold.add(ItemID.SNAPE_GRASS);
				if (bag == 0)
				{
					bankSec -= 1;
					bag = 1;
				}
				else
				{
					bankSec += bag - 1;
					bag = 1;
				}
				int n = Math.min(j.count, Math.min(unf, bag + pouch));
				assertTrue(n >= 1, where + ": a pouch trip made nothing");
				unf -= n;
				int fromBag = Math.min(bag, n);
				pouch -= n - fromBag;
				bankSec += bag - fromBag;
			}
			else
			{
				int n = j.count;
				bankSec -= n;
				unf -= n;
			}
			assertTrue(bankSec >= 0 && pouch >= 0 && unf >= 0, where + ": went negative");
		}
		throw new AssertionError(where + ": sweep didn't finish in 200 trips");
	}

	/**
	 * Pouch trip bank sequence against a model of the pouch, for every amount the pouch may still
	 * hold (leftovers and goggle saves) and every bank stock: Fill's leftover is observed, then
	 * {@link Planner#toOne} must leave exactly one secondary in the bag. 1.1.0 sent Deposit-All
	 * before Fill's result showed and left 2+ whenever the pouch wasn't empty.
	 */
	@Test
	void afterFillExactlyOneSecondaryStaysInTheBag()
	{
		for (int held = 0; held <= Planner.POUCH_BATCH; held++)
		{
			for (int inBank = 2; inBank <= 60; inBank++)
			{
				int w = Planner.pouchFillWithdrawal(inBank);
				int bank = inBank - w;
				int moved = Math.min(w, Planner.POUCH_BATCH - held);
				int bag = w - moved;
				switch (Planner.toOne(bag))
				{
					case WITHDRAW_ONE:
						assertTrue(bank >= 1, "nothing left to withdraw: held " + held + ", bank " + inBank);
						bag += 1;
						break;
					case DEPOSIT_ONE:
						bag -= 1;
						break;
					case DEPOSIT_ALL_WITHDRAW_ONE:
						bank += bag - 1;
						bag = 1;
						break;
					default:
						break;
				}
				assertEquals(1, bag, "held " + held + ", bank " + inBank);
			}
		}
	}

	@Test
	void goggleSavesFromThePouchArithmetic()
	{
		// Pouch topped to 26 + 1 in the bag; 26 potions; goggles saved 3: 4 left, 1 of them in the bag.
		assertEquals(3, Planner.goggleSaves(3, 1, 26));
		// No saves: the one left over sits in the pouch.
		assertEquals(0, Planner.goggleSaves(1, 0, 26));
		// Doesn't add up (pouch wasn't really full before): no count.
		assertEquals(-1, Planner.goggleSaves(0, 0, 26));
	}
}
