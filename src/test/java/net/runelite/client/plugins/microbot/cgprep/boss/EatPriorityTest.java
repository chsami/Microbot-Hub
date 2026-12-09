package net.runelite.client.plugins.microbot.cgprep.boss;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class EatPriorityTest
{
	private static FightObs obs(int hp)
	{
		FightObs o = new FightObs();
		o.tick = 100;
		o.px = 6;
		o.py = 11;
		o.hp = hp;
		o.hpMax = 94;
		o.prayer = 60;
		o.prayerMax = 80;
		o.protMagic = true;
		o.weapon = Style.RANGED;
		o.bossProtects = Style.RANGED;
		o.fish = 10;
		o.bossPresent = true;
		o.bx = 4;
		o.by = 4;
		return o;
	}

	private static FightPlan plan(boolean eatFirst)
	{
		FightPlan p = new FightPlan();
		p.protect = Style.MAGIC;
		p.weapon = Style.MAGIC;
		p.eat = true;
		p.eatFirst = eatFirst;
		return p;
	}

	private static int index(List<Click> clicks, Click.Type type)
	{
		for (int i = 0; i < clicks.size(); i++)
		{
			if (clicks.get(i).type == type)
			{
				return i;
			}
		}
		return -1;
	}

	@Test
	void hardEatGoesBeforeWieldAndAttack()
	{
		FightPlan p = plan(true);
		p.attack = true;
		List<Click> clicks = new PlanExecutor().clicks(p, obs(18), 100, 6);
		assertEquals(Click.Type.EAT, clicks.get(0).type);
		assertTrue(index(clicks, Click.Type.WIELD) > 0);
		assertTrue(index(clicks, Click.Type.ATTACK) > 0);
	}

	@Test
	void hardEatGoesBeforeAPlannerWalk()
	{
		FightPlan p = plan(true);
		p.moveX = 8;
		p.moveY = 11;
		List<Click> clicks = new PlanExecutor().clicks(p, obs(18), 100, 6);
		assertEquals(Click.Type.EAT, clicks.get(0).type);
		assertTrue(index(clicks, Click.Type.MOVE) > 0);
	}

	@Test
	void hardEatSurvivesAOneClickCap()
	{
		FightPlan p = plan(true);
		p.attack = true;
		List<Click> clicks = new PlanExecutor().clicks(p, obs(18), 100, 1);
		assertEquals(1, clicks.size());
		assertEquals(Click.Type.EAT, clicks.get(0).type);
	}

	@Test
	void anEscapeStillGoesFirstThenTheEatBeforeTheWeapon()
	{
		FightPlan p = plan(true);
		p.moveX = 8;
		p.moveY = 11;
		p.urgent = true;
		List<Click> clicks = new PlanExecutor().clicks(p, obs(18), 100, 6);
		assertEquals(Click.Type.MOVE, clicks.get(0).type);
		assertEquals(1, index(clicks, Click.Type.EAT));
		assertTrue(index(clicks, Click.Type.WIELD) > 1);
	}

	@Test
	void softEatKeepsItsPlaceAfterTheAttack()
	{
		FightPlan p = plan(false);
		p.attack = true;
		List<Click> clicks = new PlanExecutor().clicks(p, obs(60), 100, 6);
		assertTrue(index(clicks, Click.Type.EAT) > index(clicks, Click.Type.ATTACK));
		assertTrue(index(clicks, Click.Type.EAT) > index(clicks, Click.Type.WIELD));
	}

	@Test
	void eatIsClickedOnce()
	{
		FightPlan p = plan(true);
		p.moveX = 8;
		p.moveY = 11;
		p.urgent = true;
		List<Click> clicks = new PlanExecutor().clicks(p, obs(18), 100, 6);
		assertEquals(1, clicks.stream().filter(c -> c.type == Click.Type.EAT).count());
		p.urgent = false;
		clicks = new PlanExecutor().clicks(p, obs(18), 100, 6);
		assertEquals(1, clicks.stream().filter(c -> c.type == Click.Type.EAT).count());
	}

	@Test
	void brainMarksTheEatAsFirstAtOrBelowTheThreshold()
	{
		BrainConfig c = new BrainConfig();
		c.eatBelow = 55;
		c.eatBelowSoft = 67;
		FightModel m = new FightModel();
		m.update(obs(18));
		FightPlan p = new HunllefBrain(c, new java.util.Random(1)).decide(m);
		assertTrue(p.eat);
		assertTrue(p.eatFirst);
	}
}
