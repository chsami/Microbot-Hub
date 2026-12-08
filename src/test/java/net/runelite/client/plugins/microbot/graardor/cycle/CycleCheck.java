package net.runelite.client.plugins.microbot.graardor.cycle;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;

/**
 * Offline check of CycleController against a tick-level model of our own player
 * (run 2 tiles/tick along the lane, a click is processed one tick after it's sent,
 * the bow fires on the processing tick if 4 ticks have passed since the last shot).
 * Graardor's behaviour is NOT modelled beyond "alive" and scripted hits: that's what
 * the Entry 1 recording is for.
 *
 * Run: plain main(), no JUnit (the Hub test folder doesn't compile per-plugin).
 */
public final class CycleCheck
{
	private static int failures;

	public static void main(String[] args)
	{
		lanesMatchMarkers();
		cleanCycle(Lane.MIDDLE, Lane.MIDDLE.southEnd, "middle row, shoot on spawn");
		cleanCycle(Lane.WEST, Lane.WEST.northEnd, "west row first kill");
		lostAttackClickRecovers();
		walkClickTooEarlyIsCaught();
		repeatedDesyncsHandOff();
		practiceLaneSameShape();
		shadowSyncFollowsThePlayer();
		attackOnShotTickIsADesync();
		System.out.println(failures == 0 ? "ALL CHECKS PASSED" : failures + " CHECK(S) FAILED");
		if (failures > 0)
		{
			System.exit(1);
		}
	}

	// ---------------------------------------------------------------- checks

	static void lanesMatchMarkers()
	{
		// Ground markers: region 11347, regionX 48 (west) / 54 (middle), regionY 42..57, z 2.
		Tile shootAltarWest = Tile.fromRegion(11347, 48, 42, 2);
		Tile shootDoorMiddle = Tile.fromRegion(11347, 54, 57, 2);
		check("west Shoot-Altar", Lane.WEST.southEnd.equals(shootAltarWest), Lane.WEST.southEnd + " vs " + shootAltarWest);
		check("middle Shoot-Door", Lane.MIDDLE.northEnd.equals(shootDoorMiddle), Lane.MIDDLE.northEnd + " vs " + shootDoorMiddle);
		check("west x", Lane.WEST.x == 2864, "x=" + Lane.WEST.x);
		check("middle x", Lane.MIDDLE.x == 2870, "x=" + Lane.MIDDLE.x);
		check("north marks", ys(Lane.MIDDLE.northMarks).equals("5354,5360,5366,5369"), ys(Lane.MIDDLE.northMarks));
		check("south marks", ys(Lane.MIDDLE.southMarks).equals("5369,5363,5357,5354"), ys(Lane.MIDDLE.southMarks));
	}

	static void cleanCycle(Lane lane, Tile start, String name)
	{
		Sim s = new Sim(lane, start);
		s.spawnTick = 3;
		s.run(120);
		List<Integer> gaps = s.shotGaps();
		boolean all4 = !gaps.isEmpty() && gaps.stream().allMatch(g -> g == 4);
		check(name + ": every shot 4 ticks apart", all4, "gaps " + gaps);
		check(name + ": no desync", s.c.recoveries() == 0, s.c.lastDesync());
		check(name + ": >= 25 shots in 120 ticks", s.shotTicks.size() >= 25, s.shotTicks.size() + " shots");
		Set<Integer> ysShot = new HashSet<>();
		for (Tile t : s.shotTiles)
		{
			ysShot.add(t.y);
		}
		check(name + ": shots only on marks", ysShot.size() == 6 && s.shotTiles.stream().allMatch(t -> t.x == lane.x), "ys " + ysShot);
		check(name + ": red-X alternates door/altar", s.redXAlternates(), s.redX.toString());
		check(name + ": brew windows exist", s.invWindows > 0, "windows " + s.invWindows);
	}

	static void lostAttackClickRecovers()
	{
		Sim s = new Sim(Lane.MIDDLE, Lane.MIDDLE.southEnd);
		s.spawnTick = 3;
		s.dropAttackOnce = 20; // first ATTACK sent at or after tick 20 is lost
		s.graardorHitAfterArrive = 3; // his hit lands 3 ticks after we stand on the end tile
		s.run(140);
		check("lost click: one recovery", s.c.recoveries() == 1, "recoveries " + s.c.recoveries() + ", " + s.c.lastDesync());
		check("lost click: back in cycle", s.c.phase() == CycleController.Phase.RUN || s.c.phase() == CycleController.Phase.FIRED, "phase " + s.c.phase());
		List<Integer> gaps = s.shotGapsAfter(s.recoveredTick);
		check("lost click: 4-tick shots after recovery", !gaps.isEmpty() && gaps.stream().allMatch(g -> g == 4), "gaps " + gaps);
		check("lost click: prayed melee then quick prayers", s.prayedMelee && s.quickAfterRecovery, "melee " + s.prayedMelee + " quick " + s.quickAfterRecovery);
	}

	static void walkClickTooEarlyIsCaught()
	{
		// A human-style mistake: the move click replaces the attack (no shot fires).
		Sim s = new Sim(Lane.MIDDLE, Lane.MIDDLE.southEnd);
		s.spawnTick = 3;
		s.walkOverridesAttackAt = 30;
		s.graardorHitAfterArrive = 2;
		s.run(100);
		check("early move: detected as desync", s.c.recoveries() >= 1 && s.c.lastDesync().contains("no shot"), s.c.lastDesync());
	}

	static void repeatedDesyncsHandOff()
	{
		Sim s = new Sim(Lane.MIDDLE, Lane.MIDDLE.southEnd);
		s.spawnTick = 3;
		s.dropEveryAttackFrom = 15;
		s.graardorHitAfterArrive = 2;
		s.run(200);
		check("repeated desync: hands off", s.c.phase() == CycleController.Phase.HANDOFF, "phase " + s.c.phase() + ", " + s.c.lastDesync());
	}

	static void practiceLaneSameShape()
	{
		Lane p = Lane.at("Practice", new Tile(3000, 3000, 0));
		check("practice lane: north marks", ys(p.northMarks).equals("3000,3006,3012,3015"), ys(p.northMarks));
		check("practice lane: south marks", ys(p.southMarks).equals("3015,3009,3003,3000"), ys(p.southMarks));
		Sim s = new Sim(p, p.southEnd);
		s.spawnTick = 1;
		s.run(80);
		List<Integer> gaps = s.shotGaps();
		check("practice lane: clean 4-tick cycle", !gaps.isEmpty() && gaps.stream().allMatch(g -> g == 4) && s.c.recoveries() == 0, "gaps " + gaps);
	}

	static void shadowSyncFollowsThePlayer()
	{
		Lane l = Lane.MIDDLE;
		CycleController c = new CycleController(2, 15);
		Tile a1 = l.northMarks.get(1); // A, heading north
		CycleController.Decision d = c.syncOnShot(l, a1, 100);
		check("shadow: A shot -> walk north", d != null && d.action == CycleController.Action.WALK && l.northEnd.equals(d.walkTo), String.valueOf(d));
		d = c.syncOnShot(l, l.northEnd, 112);
		check("shadow: Shoot-Door shot -> red-X door", d != null && d.action == CycleController.Action.RED_X_DOOR, String.valueOf(d));
		check("shadow: then heading south to D", c.dir() == Lane.Dir.SOUTH && c.nextMark().equals(l.southMarks.get(1)), c.dir() + " " + c.nextMark());
		// predicted attack: 3 ticks later, standing on the D mark
		CycleController.Obs o = new CycleController.Obs();
		o.tick = 115;
		o.trueTile = l.southMarks.get(1);
		o.graardorAlive = true;
		d = c.onTick(o);
		check("shadow: predicts ATTACK on the next mark", d.action == CycleController.Action.ATTACK, String.valueOf(d));
		check("shadow: off-mark shot ignored", c.syncOnShot(l, new Tile(l.x + 1, l.southEnd.y, l.plane), 200) == null, "synced");
	}

	/** 0.2.0 log t8271 / t8277: Graardor attacked on our shot tick and the bot didn't notice. */
	static void attackOnShotTickIsADesync()
	{
		Lane l = Lane.WEST;
		// on the Shoot-Door end: shot + his punch on the same tick -> red-X the door right away
		CycleController c = new CycleController(2, 15);
		c.syncOnShot(l, l.northMarks.get(2), 100); // shot on A@5366, heading to Shoot-Door
		CycleController.Obs o = obs(103, l.northEnd);
		CycleController.Decision d = c.onTick(o); // on Shoot-Door, weapon ready -> ATTACK
		check("end tile: attack sent", d.action == CycleController.Action.ATTACK, String.valueOf(d));
		o = obs(104, l.northEnd);
		o.shotStarted = true;
		o.graardorAttacked = true;
		d = c.onTick(o);
		check("end tile: his hit on the shot tick -> red-X now", d.action == CycleController.Action.RED_X_DOOR
			&& c.phase() == CycleController.Phase.RUN && c.recoveries() == 1, d + " " + c.phase());
		// mid-lane: shot + punch on a D mark -> recovery to the nearer end with Protect from Melee
		c = new CycleController(2, 15);
		c.syncOnShot(l, l.northEnd, 200); // heading south, next D@5363
		Tile dmark = l.southMarks.get(1);
		c.onTick(obs(203, dmark));
		o = obs(204, dmark);
		o.shotStarted = true;
		o.graardorAttacked = true;
		d = c.onTick(o);
		check("mid-lane: his hit on the shot tick -> recover", c.phase() == CycleController.Phase.RECOVER_MOVE
			&& d.prayer == CycleController.PrayerIntent.PROTECT_MELEE, d + " " + c.phase());
	}

	static CycleController.Obs obs(int tick, Tile at)
	{
		CycleController.Obs o = new CycleController.Obs();
		o.tick = tick;
		o.trueTile = at;
		o.graardorAlive = true;
		return o;
	}

	// ---------------------------------------------------------------- tick model

	static final class Sim
	{
		final Lane lane;
		final CycleController c = new CycleController(2, 15);
		Tile pos;
		Integer targetY;        // walking target (null = standing)
		boolean attackQueued;
		int lastFire = -1000;
		CycleController.Decision pending;
		int spawnTick;
		int dropAttackOnce = -1;
		int dropEveryAttackFrom = -1;
		int walkOverridesAttackAt = -1;
		int graardorHitAfterArrive = -1;
		int arrivedRecoverTick = -1;
		int recoveredTick = -1;
		boolean prayedMelee, quickAfterRecovery;
		int invWindows;
		final List<Integer> shotTicks = new ArrayList<>();
		final List<Tile> shotTiles = new ArrayList<>();
		final List<CycleController.Action> redX = new ArrayList<>();

		Sim(Lane lane, Tile start)
		{
			this.lane = lane;
			this.pos = new Tile(lane.x, (lane.southEnd.y + lane.northEnd.y) / 2, lane.plane);
			c.start(lane, start);
		}

		void run(int ticks)
		{
			for (int t = 1; t <= ticks; t++)
			{
				boolean shot = serverTick(t);
				CycleController.Obs o = new CycleController.Obs();
				o.tick = t;
				o.trueTile = pos;
				o.shotStarted = shot;
				o.graardorAlive = t >= spawnTick;
				CycleController.Phase before = c.phase();
				if (c.phase() == CycleController.Phase.RECOVER_WAIT && arrivedRecoverTick < 0)
				{
					arrivedRecoverTick = t;
				}
				o.graardorHitLanded = arrivedRecoverTick > 0 && graardorHitAfterArrive > 0
					&& t == arrivedRecoverTick + graardorHitAfterArrive;
				CycleController.Decision d = c.onTick(o);
				if (before == CycleController.Phase.RECOVER_WAIT && c.phase() == CycleController.Phase.RUN)
				{
					recoveredTick = t;
					arrivedRecoverTick = -1;
				}
				if (c.phase() == CycleController.Phase.RECOVER_WAIT && before == CycleController.Phase.RECOVER_MOVE)
				{
					arrivedRecoverTick = t;
				}
				if (d.prayer == CycleController.PrayerIntent.PROTECT_MELEE)
				{
					prayedMelee = true;
				}
				if (d.prayer == CycleController.PrayerIntent.QUICK_PRAYERS && recoveredTick > 0)
				{
					quickAfterRecovery = true;
				}
				if (d.inventoryWindow)
				{
					invWindows++;
				}
				if (d.action == CycleController.Action.RED_X_ALTAR || d.action == CycleController.Action.RED_X_DOOR)
				{
					if (c.phase() == CycleController.Phase.RUN && recoveredTick != t)
					{
						redX.add(d.action);
					}
				}
				if (d.action == CycleController.Action.ATTACK)
				{
					boolean dropOnce = dropAttackOnce > 0 && t >= dropAttackOnce;
					boolean dropAlways = dropEveryAttackFrom > 0 && t >= dropEveryAttackFrom;
					if (dropOnce || dropAlways)
					{
						if (dropOnce)
						{
							dropAttackOnce = -1;
						}
						d = new CycleController.Decision(); // click lost
					}
					else if (walkOverridesAttackAt > 0 && t >= walkOverridesAttackAt)
					{
						walkOverridesAttackAt = -1;
						CycleController.Decision w = new CycleController.Decision();
						w.action = CycleController.Action.WALK;
						w.walkTo = lane.northEnd;
						d = w; // the later click wins
					}
				}
				pending = d;
			}
		}

		/** Apply last tick's click, then move/fire. Returns true if we fired this tick. */
		boolean serverTick(int t)
		{
			if (pending != null)
			{
				switch (pending.action)
				{
					case ATTACK:
						attackQueued = true;
						targetY = null;
						break;
					case WALK:
						attackQueued = false;
						targetY = pending.walkTo.y;
						break;
					case RED_X_DOOR: // far south, never reached in a clean cycle
						attackQueued = false;
						targetY = lane.southEnd.y - 20;
						break;
					case RED_X_ALTAR: // far north
						attackQueued = false;
						targetY = lane.northEnd.y + 20;
						break;
					default:
				}
				pending = null;
			}
			if (attackQueued)
			{
				if (t - lastFire >= 4)
				{
					lastFire = t;
					shotTicks.add(t);
					shotTiles.add(pos);
					attackQueued = false; // the controller moves us next tick anyway
					return true;
				}
				return false;
			}
			if (targetY != null && targetY != pos.y)
			{
				int step = Math.max(-2, Math.min(2, targetY - pos.y));
				pos = new Tile(pos.x, pos.y + step, pos.plane);
			}
			return false;
		}

		List<Integer> shotGaps()
		{
			return shotGapsAfter(-1);
		}

		List<Integer> shotGapsAfter(int fromTick)
		{
			List<Integer> g = new ArrayList<>();
			Integer prev = null;
			for (int t : shotTicks)
			{
				if (t < fromTick)
				{
					continue;
				}
				if (prev != null)
				{
					g.add(t - prev);
				}
				prev = t;
			}
			return g;
		}

		boolean redXAlternates()
		{
			for (int i = 1; i < redX.size(); i++)
			{
				if (redX.get(i) == redX.get(i - 1))
				{
					return false;
				}
			}
			return redX.size() >= 4;
		}
	}

	// ---------------------------------------------------------------- helpers

	static String ys(List<Tile> ts)
	{
		StringBuilder b = new StringBuilder();
		for (Tile t : ts)
		{
			if (b.length() > 0)
			{
				b.append(',');
			}
			b.append(t.y);
		}
		return b.toString();
	}

	static void check(String name, boolean ok, String detail)
	{
		System.out.println((ok ? "ok   " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
		if (!ok)
		{
			failures++;
		}
	}
}
