package net.runelite.client.plugins.microbot.cgprep.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;
import net.runelite.client.plugins.microbot.cgprep.data.Resource;
import org.junit.jupiter.api.Test;

class ArmourMaterialBalanceTest
{
	private static Ledger bag(int ore, int bark, int linum)
	{
		Ledger l = new Ledger();
		l.freeSlots = 10;
		l.have.put(Resource.ORE, ore);
		l.have.put(Resource.BARK, bark);
		l.have.put(Resource.LINUM, linum);
		return l;
	}

	private static Needs needs(int ore, int bark, int linum)
	{
		Needs n = new Needs();
		for (Resource r : Resource.values())
		{
			n.deficit.put(r, 0);
		}
		n.deficit.put(Resource.ORE, ore);
		n.deficit.put(Resource.BARK, bark);
		n.deficit.put(Resource.LINUM, linum);
		n.deficit.put(Resource.SHARDS, 360);
		n.deficit.put(Resource.RAW_FISH, 4);
		return n;
	}

	private static Map<Resource, Integer> known(int ore, int bark, int linum)
	{
		Map<Resource, Integer> m = new EnumMap<>(Resource.class);
		m.put(Resource.ORE, ore);
		m.put(Resource.BARK, bark);
		m.put(Resource.LINUM, linum);
		return m;
	}

	@Test
	void barkAndLinumPastWhatTheOreCanMatchAreNotWanted()
	{
		Map<Resource, Integer> k = known(0, 9, 9);
		Needs b = needs(7, 7, 7).armourBalanced(bag(6, 6, 6), r -> k.getOrDefault(r, 0));
		assertEquals(7, b.get(Resource.ORE));
		assertEquals(0, b.get(Resource.BARK));
		assertEquals(0, b.get(Resource.LINUM));
		assertEquals(360, b.get(Resource.SHARDS));
		assertEquals(4, b.get(Resource.RAW_FISH));
	}

	@Test
	void theScarceOreKeepsItsFullNeedSoItIsStillSearchedFor()
	{
		Map<Resource, Integer> k = known(0, 9, 9);
		Needs n = needs(7, 7, 7);
		Needs b = n.armourBalanced(bag(6, 6, 6), r -> k.getOrDefault(r, 0));
		assertEquals(n.get(Resource.ORE), b.get(Resource.ORE));
		assertTrue(PrepPlanner.armourMaterialsShort(b));
	}

	@Test
	void aKnownOreNodeLetsTheOthersMatchIt()
	{
		Map<Resource, Integer> k = known(3, 9, 9);
		Needs b = needs(7, 7, 7).armourBalanced(bag(6, 6, 6), r -> k.getOrDefault(r, 0));
		assertEquals(7, b.get(Resource.ORE));
		assertEquals(3, b.get(Resource.BARK));
		assertEquals(3, b.get(Resource.LINUM));
	}

	@Test
	void materialsAlreadyInTheBagCountTowardsTheMatch()
	{
		Map<Resource, Integer> k = known(0, 9, 9);
		Needs b = needs(7, 10, 13).armourBalanced(bag(6, 3, 0), r -> k.getOrDefault(r, 0));
		assertEquals(7, b.get(Resource.ORE));
		assertEquals(3, b.get(Resource.BARK));
		assertEquals(6, b.get(Resource.LINUM));
	}

	@Test
	void equallyShortMaterialsAreLeftAlone()
	{
		Map<Resource, Integer> k = known(0, 0, 0);
		Needs b = needs(7, 7, 7).armourBalanced(bag(6, 6, 6), r -> k.getOrDefault(r, 0));
		assertEquals(7, b.get(Resource.ORE));
		assertEquals(7, b.get(Resource.BARK));
		assertEquals(7, b.get(Resource.LINUM));
	}

	@Test
	void nodesThatCoverEverythingChangeNothing()
	{
		Map<Resource, Integer> k = known(9, 9, 9);
		Needs b = needs(7, 7, 7).armourBalanced(bag(6, 6, 6), r -> k.getOrDefault(r, 0));
		assertEquals(7, b.get(Resource.ORE));
		assertEquals(7, b.get(Resource.BARK));
		assertEquals(7, b.get(Resource.LINUM));
	}
}
