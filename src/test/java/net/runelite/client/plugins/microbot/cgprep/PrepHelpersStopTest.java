package net.runelite.client.plugins.microbot.cgprep;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import net.runelite.client.plugins.microbot.cgprep.actions.BrewChain;
import org.junit.jupiter.api.Test;

class PrepHelpersStopTest
{
	@Test
	void forcedEntryIntoTheBossRoomStopsThePotionChain()
	{
		CgPrepScript script = new CgPrepScript(mock(CgPrepConfig.class));
		BrewChain chain = runningChain();
		script.brewChain = chain;
		try
		{
			script.onTransition(CgState.PREP, CgState.BOSS, "In the boss room");
			assertFalse(chain.active());
		}
		finally
		{
			chain.shutdown();
		}
	}

	@Test
	void stateChangesOutsidePrepLeaveThePotionChainAlone()
	{
		CgPrepScript script = new CgPrepScript(mock(CgPrepConfig.class));
		BrewChain chain = runningChain();
		script.brewChain = chain;
		try
		{
			script.onTransition(CgState.OUTSIDE, CgState.PREP, "Run in progress");
			assertTrue(chain.active());
		}
		finally
		{
			chain.shutdown();
		}
	}

	private static BrewChain runningChain()
	{
		BrewChain chain = new BrewChain();
		chain.plan(null, 2, 2, 0, 0, 40, true, 3, 2);
		chain.start("test");
		assertTrue(chain.active());
		return chain;
	}
}
