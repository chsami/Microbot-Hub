package net.runelite.client.plugins.microbot.automixology;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.automixology.data.Herb;
import net.runelite.client.plugins.microbot.automixology.data.OrderBook;
import net.runelite.client.plugins.microbot.automixology.data.Paste;
import net.runelite.client.plugins.microbot.automixology.data.PasteSource;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

class AutoMixologyRestockTest
{
	@Test
	void grimyHerbsFollowCleanHerbsWithinEachSourceOrder()
	{
		Herb herb = Herb.HARRALANDER;
		int clean = herb.cleanId();
		int grimy = herb.grimyId();
		int unf = herb.unfId();
		assertArrayEquals(new int[]{clean, grimy}, PasteSource.HERBS.itemIds(herb, true));
		assertArrayEquals(new int[]{clean, grimy, unf}, PasteSource.HERBS_THEN_UNF.itemIds(herb, true));
		assertArrayEquals(new int[]{unf, clean, grimy}, PasteSource.UNF_THEN_HERBS.itemIds(herb, true));
		assertArrayEquals(new int[]{unf}, PasteSource.UNF.itemIds(herb, true));
	}

	@Test
	void cleaningIsOptInAndGrimyItemsAreNeverRefinable()
	{
		assertFalse(new AutoMixologyConfig() {}.cleanGrimyHerbs());
		for (Herb herb : Herb.values())
		{
			assertFalse(Herb.isRefinable(herb.grimyId()));
			assertArrayEquals(new int[]{herb.cleanId(), herb.unfId()}, PasteSource.HERBS_THEN_UNF.itemIds(herb, false));
		}
	}

	@Test
	void restockClosesBankAndWaitsForAutomaticCleaningBeforeRefining() throws ReflectiveOperationException
	{
		AutoMixologyScript script = new AutoMixologyScript();
		Field config = AutoMixologyScript.class.getDeclaredField("config");
		config.setAccessible(true);
		AtomicBoolean cleaningEnabled = new AtomicBoolean(true);
		config.set(script, new AutoMixologyConfig()
		{
			@Override
			public boolean cleanGrimyHerbs()
			{
				return cleaningEnabled.get();
			}

			@Override
			public boolean quickRefine()
			{
				return false;
			}
		});
		Method restock = AutoMixologyScript.class.getDeclaredMethod("restock", AutoMixologyScript.Obs.class);
		restock.setAccessible(true);
		Field nextCleanAction = AutoMixologyScript.class.getDeclaredField("nextHerbCleanActionAt");
		nextCleanAction.setAccessible(true);
		Herb herb = Herb.HARRALANDER;
		int grimy = herb.grimyId();
		AtomicBoolean bankOpen = new AtomicBoolean(true);
		AtomicInteger grimyInBag = new AtomicInteger();

		try (MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class);
			MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
			MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
			MockedStatic<Global> global = mockStatic(Global.class))
		{
			bank.when(Rs2Bank::isOpen).thenAnswer(call -> bankOpen.get());
			bank.when(Rs2Bank::closeBank).thenAnswer(call -> bankOpen.getAndSet(false));
			bank.when(Rs2Bank::setWithdrawAsItem).thenReturn(true);
			bank.when(() -> Rs2Bank.count(grimy)).thenReturn(2);
			bank.when(() -> Rs2Bank.count(herb.unfId())).thenReturn(2);
			bank.when(() -> Rs2Bank.withdrawAll(grimy)).thenAnswer(call -> grimyInBag.compareAndSet(0, 2));
			inventory.when(() -> Rs2Inventory.hasItem(grimy)).thenAnswer(call -> grimyInBag.get() > 0);
			inventory.when(() -> Rs2Inventory.itemQuantity(grimy)).thenAnswer(call -> grimyInBag.get());
			inventory.when(() -> Rs2Inventory.interact(grimy, "Clean")).thenAnswer(call ->
				!bankOpen.get() && grimyInBag.getAndDecrement() > 0);
			player.when(() -> Rs2Player.getBoostedSkillLevel(Skill.HERBLORE)).thenReturn(60);
			player.when(() -> Rs2Player.isAnimating(1200)).thenReturn(true);
			global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenAnswer(call ->
				call.getArgument(0, BooleanSupplier.class).getAsBoolean());

			restock.invoke(script, observation(0)); // Withdraw the grimy batch.
			restock.invoke(script, observation(0)); // Close the bank.
			inventory.verify(() -> Rs2Inventory.interact(grimy, "Clean"), never());
			restock.invoke(script, observation(0)); // Start cleaning with one click.
			cleaningEnabled.set(false); // The next withdrawal uses the new setting.
			restock.invoke(script, observation(1)); // Wait with one clean herb and one grimy herb in the bag.
			assertEquals("Cleaning grimy harralander (1 left)", script.getStatus());
			grimyInBag.decrementAndGet(); // The game cleans the last herb without another click.
			restock.invoke(script, observation(2));
			assertEquals("Herbs cleaned", script.getStatus());
			nextCleanAction.setLong(script, 0); // Let the completion pause elapse.
			restock.invoke(script, observation(2));

			bank.verify(() -> Rs2Bank.withdrawAll(grimy));
			bank.verify(() -> Rs2Bank.withdrawAll(herb.unfId()), never());
			inventory.verify(() -> Rs2Inventory.interact(grimy, "Clean"));
			assertEquals(0, grimyInBag.get());
			assertEquals("Refining (2 left)", script.getStatus());
		}
	}

	private static AutoMixologyScript.Obs observation(int refinables)
	{
		return new AutoMixologyScript.Obs(true, OrderBook.EMPTY, Map.of(Paste.MOX, 0, Paste.AGA, 2000, Paste.LYE, 2000),
			Map.of(), new int[3], null, Map.of(), Map.of(), 0, refinables, 0, false, 26, -1, 0, false, false);
	}
}
