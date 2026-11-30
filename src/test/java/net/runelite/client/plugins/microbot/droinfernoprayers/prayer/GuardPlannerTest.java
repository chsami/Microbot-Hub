package net.runelite.client.plugins.microbot.droinfernoprayers.prayer;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardPlannerTest
{
	private static Threat t(Guard guard, int tick, int weight)
	{
		return new Threat("mob", guard, tick, weight);
	}

	@Test
	void nothingDueMeansNoOverhead()
	{
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(t(Guard.RANGE, 13, 46)), 11, Guard.RANGE);
		assertEquals(Guard.NONE, d.guard());
		assertNull(d.answered());
	}

	@Test
	void onlyTheAttackCheckedNextTickIsAnswered()
	{
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(t(Guard.MAGIC, 12, 70), t(Guard.RANGE, 11, 46)), 11, Guard.NONE);
		assertEquals(Guard.RANGE, d.guard());
		assertFalse(d.conflict());
	}

	@Test
	void sameTickStylesProtectTheHeavierHit()
	{
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(t(Guard.RANGE, 11, 46), t(Guard.MAGIC, 11, 70)), 11, Guard.RANGE);
		assertEquals(Guard.MAGIC, d.guard());
		assertTrue(d.conflict());
	}

	@Test
	void equalWeightsKeepTheOverheadAlreadyUp()
	{
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(t(Guard.MAGIC, 11, 18), t(Guard.RANGE, 11, 18)), 11, Guard.RANGE);
		assertEquals(Guard.RANGE, d.guard());
	}

	@Test
	void knownRangerDueNextTickBeatsAnUnknownMager()
	{
		Threat ranger = new Threat("ranger", Guard.RANGE, 11, 46);
		Threat mager = new Threat("mager", Guard.MAGIC, 11, 70, true);
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(mager, ranger), 11, Guard.MAGIC);
		assertEquals(Guard.RANGE, d.guard());
		assertSame(ranger, d.answered());
		assertTrue(d.conflict());
	}

	@Test
	void betweenGuessesTheHeavierHitWins()
	{
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(
			new Threat("ranger", Guard.RANGE, 11, 46, true), new Threat("mager", Guard.MAGIC, 11, 70, true)), 11, Guard.RANGE);
		assertEquals(Guard.MAGIC, d.guard());
	}

	@Test
	void scanAloneShowsItsOverhead()
	{
		Threat scan = Threat.scan("blob", Guard.MAGIC, 11, 29, false);
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(scan), 11, Guard.NONE);
		assertEquals(Guard.MAGIC, d.guard());
		assertSame(scan, d.answered());
		assertFalse(d.conflict());
	}

	@Test
	void scanKeepsMissilesAlreadyUp()
	{
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(Threat.scan("blob", Guard.MAGIC, 11, 29, false)), 11, Guard.RANGE);
		assertEquals(Guard.RANGE, d.guard());
	}

	@Test
	void scanIsSatisfiedByARangedOrMagicAttackOnTheSameTick()
	{
		Threat bat = t(Guard.RANGE, 11, 19);
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(Threat.scan("blob", Guard.MAGIC, 11, 29, false), bat), 11, Guard.NONE);
		assertEquals(Guard.RANGE, d.guard());
		assertSame(bat, d.answered());
		assertFalse(d.conflict());
	}

	@Test
	void scanAgainstAMeleeAttackProtectsTheHeavierHit()
	{
		Threat scan = Threat.scan("blob", Guard.MAGIC, 11, 29, false);
		GuardPlanner.Decision heavy = GuardPlanner.decide(List.of(scan, t(Guard.MELEE, 11, 49)), 11, Guard.NONE);
		assertEquals(Guard.MELEE, heavy.guard());
		assertTrue(heavy.conflict());
		GuardPlanner.Decision light = GuardPlanner.decide(List.of(scan, t(Guard.MELEE, 11, 4)), 11, Guard.NONE);
		assertEquals(Guard.MAGIC, light.guard());
		assertTrue(light.conflict());
	}

	@Test
	void passedAttacksAreIgnored()
	{
		GuardPlanner.Decision d = GuardPlanner.decide(List.of(t(Guard.MAGIC, 10, 70)), 11, Guard.MAGIC);
		assertEquals(Guard.NONE, d.guard());
		assertEquals(Guard.MAGIC, GuardPlanner.upcoming(List.of(t(Guard.MAGIC, 14, 70)), 11).guard());
	}
}
