package net.runelite.client.plugins.microbot.graardor.cycle;

/**
 * Door-altar cycle as a pure, per-game-tick state machine. No RuneLite / Microbot types:
 * the plugin captures an {@link Obs} on GameTick, calls {@link #onTick}, and an executor
 * turns the returned {@link Decision} into clicks. Checked offline by CycleCheck.
 *
 * Timing model (a click sent during tick T is processed by the server at T+1):
 *  - On tick T our TRUE tile is on the next mark and >= 3 ticks have passed since the last
 *    shot -> ATTACK (fires at T+1, i.e. exactly 4 ticks after the previous shot).
 *  - On the tick our attack animation starts (the arrow has left) -> MOVE. Mid-lane: walk to
 *    the lane end ahead. At an end tile: red-X the far object (Shoot-Door -> DOOR, Shoot-Altar
 *    -> ALTAR) and reverse. Moving any earlier would replace the attack.
 *  - Anything off-schedule -> DESYNC -> RECOVER (guide procedure): walk to the nearer end tile,
 *    Protect from Melee, wait for Graardor's hit to land, red-X on that tick, carry on.
 */
public final class CycleController
{
	public enum Phase
	{
		IDLE,
		APPROACH,      // walking to the start tile
		WAIT_SPAWN,    // on the start tile, Graardor not up yet
		RUN,           // running to the next mark
		FIRED,         // ATTACK sent, waiting for our attack anim
		RECOVER_MOVE,  // walking to an end tile after a desync
		RECOVER_WAIT,  // on the end tile, Protect from Melee, waiting for his hit to land
		HANDOFF,       // gave up: the user (or BAIL logic) takes over
		DONE           // Graardor dead
	}

	public enum Action
	{
		NONE, ATTACK, WALK, RED_X_ALTAR, RED_X_DOOR
	}

	public enum PrayerIntent
	{
		NONE, PROTECT_MELEE, QUICK_PRAYERS
	}

	/** What the plugin observed on this game tick. */
	public static final class Obs
	{
		public int tick;
		public Tile trueTile;
		/** Our attack animation started this tick (the arrow left). */
		public boolean shotStarted;
		public boolean graardorAlive;
		/** Graardor started an attack animation on us this tick. */
		public boolean graardorAttacked;
		/** Graardor's footprint is next to us (melee reach). */
		public boolean graardorInReach;
		/** A Graardor hit landed on us this tick (recovery trigger). */
		public boolean graardorHitLanded;
	}

	/** What to do this tick. At most one world/NPC click + one prayer click. */
	public static final class Decision
	{
		public Action action = Action.NONE;
		public Tile walkTo;
		public PrayerIntent prayer = PrayerIntent.NONE;
		/** A brew / restore may be sipped this tick without breaking the cycle. */
		public boolean inventoryWindow;
		public String note = "";

		@Override
		public String toString()
		{
			return action + (walkTo != null ? "->" + walkTo : "")
				+ (prayer != PrayerIntent.NONE ? " +" + prayer : "")
				+ (inventoryWindow ? " [inv ok]" : "")
				+ (note.isEmpty() ? "" : " (" + note + ")");
		}
	}

	// tuning
	private final int maxRecoveriesPerKill;
	private final int recoverHitTimeoutTicks;

	// state
	private Lane lane;
	private Lane.Dir dir;
	private Phase phase = Phase.IDLE;
	private Tile startTile;
	private Tile nextMark;
	private Tile recoverTile;
	private int lastShotTick = -1000;
	private int attackSentTick = -1000;
	private int moveSentTick = -1000;
	private int expectedTicksToMark;
	private boolean lastMoveRedX;
	private boolean quickPrayersPending;
	private int recoverWaitSince;
	private int recoveries;
	private int shots;
	private String lastDesync = "";

	public CycleController(int maxRecoveriesPerKill, int recoverHitTimeoutTicks)
	{
		this.maxRecoveriesPerKill = maxRecoveriesPerKill;
		this.recoverHitTimeoutTicks = recoverHitTimeoutTicks;
	}

	/**
	 * Start a kill from an end tile of {@code lane}.
	 * West first kill: {@code lane.northEnd} (spam-click the NW corner, shoot, red-X the door).
	 * Middle later kills: {@code lane.southEnd} (shoot on spawn, red-X the altar).
	 */
	public void start(Lane lane, Tile endTile)
	{
		if (!lane.isEnd(endTile))
		{
			throw new IllegalArgumentException("start tile must be a lane end: " + endTile);
		}
		this.lane = lane;
		this.startTile = endTile;
		// We "arrive" at the end tile running towards it, so the first shot there flips us.
		this.dir = endTile.equals(lane.northEnd) ? Lane.Dir.NORTH : Lane.Dir.SOUTH;
		this.nextMark = endTile;
		this.phase = Phase.APPROACH;
		this.lastShotTick = -1000;
		this.attackSentTick = -1000;
		this.moveSentTick = -1000;
		this.lastMoveRedX = false;
		this.quickPrayersPending = false;
		this.recoveries = 0;
		this.shots = 0;
		this.lastDesync = "";
	}

	/**
	 * Re-enter the cycle from wherever we are (control handed back mid-kill, or a forced desync):
	 * the guide's recovery from the nearer end tile. Returns this tick's decision.
	 */
	public Decision resumeWithRecovery(Lane lane, Obs o, String why)
	{
		this.lane = lane;
		this.recoveries = 0;
		this.phase = Phase.RUN;
		return desync(o, why);
	}

	public Decision onTick(Obs o)
	{
		Decision d = new Decision();
		if (phase == Phase.IDLE || phase == Phase.HANDOFF || phase == Phase.DONE)
		{
			return d;
		}
		if (!o.graardorAlive && phase != Phase.APPROACH && phase != Phase.WAIT_SPAWN)
		{
			phase = Phase.DONE;
			d.note = "Graardor dead after " + shots + " shots";
			return d;
		}

		switch (phase)
		{
			case APPROACH:
				if (startTile.equals(o.trueTile))
				{
					phase = Phase.WAIT_SPAWN;
					return onTick(o); // may shoot this very tick
				}
				d.action = Action.WALK;
				d.walkTo = startTile;
				d.note = "approach start";
				return d;

			case WAIT_SPAWN:
				if (!startTile.equals(o.trueTile))
				{
					phase = Phase.APPROACH;
					d.action = Action.WALK;
					d.walkTo = startTile;
					d.note = "pushed off start";
					return d;
				}
				if (!o.graardorAlive)
				{
					d.note = "waiting for spawn";
					return d;
				}
				d.prayer = PrayerIntent.QUICK_PRAYERS; // executor sends it only if not already on
				phase = Phase.RUN;
				return run(o, d);

			case RUN:
				return run(o, d);

			case FIRED:
				return fired(o, d);

			case RECOVER_MOVE:
				return recoverMove(o, d);

			case RECOVER_WAIT:
				return recoverWait(o, d);

			default:
				return d;
		}
	}

	private Decision run(Obs o, Decision d)
	{
		if (o.graardorAttacked || o.graardorInReach)
		{
			return desync(o, o.graardorAttacked ? "Graardor attacked" : "Graardor in reach");
		}
		if (o.trueTile.equals(nextMark))
		{
			if (o.tick - lastShotTick >= 3)
			{
				d.action = Action.ATTACK;
				attackSentTick = o.tick;
				phase = Phase.FIRED;
				d.note = "on " + markName(nextMark);
				return d;
			}
			d.note = "on mark, weapon not ready (" + (o.tick - lastShotTick) + ")";
			return d;
		}
		boolean onLaneX = o.trueTile.x == lane.x && o.trueTile.plane == lane.plane;
		if (onLaneX && Lane.progress(o.trueTile, dir) > Lane.progress(nextMark, dir))
		{
			return desync(o, "ran past " + markName(nextMark));
		}
		if (moveSentTick > 0 && o.tick - moveSentTick > expectedTicksToMark + 1)
		{
			return desync(o, "late to " + markName(nextMark) + " (at " + o.trueTile + ")");
		}
		if (quickPrayersPending && o.tick > moveSentTick)
		{
			d.prayer = PrayerIntent.QUICK_PRAYERS;
			quickPrayersPending = false;
		}
		// Guide: sip only on legs that didn't start with a red-X, and never on the click ticks.
		d.inventoryWindow = !lastMoveRedX && o.tick > moveSentTick;
		return d;
	}

	/**
	 * Shadow mode: the PLAYER just shot on {@code at} (tick {@code tick}). Re-sync to that shot and
	 * return the move the bot would send now. Null (and no change) if {@code at} isn't a mark.
	 */
	public Decision syncOnShot(Lane lane, Tile at, int tick)
	{
		Lane.Dir d = lane.dirOfShot(at);
		if (d == null)
		{
			return null;
		}
		if (this.lane != lane)
		{
			this.lane = lane;
			this.recoveries = 0;
		}
		this.dir = d;
		this.nextMark = at;
		Obs o = new Obs();
		o.tick = tick;
		o.trueTile = at;
		o.shotStarted = true;
		o.graardorAlive = true;
		phase = Phase.FIRED;
		return fired(o, new Decision());
	}

	private Decision fired(Obs o, Decision d)
	{
		if (o.graardorAttacked)
		{
			// 0.2.0 log: he attacked on our shot ticks for a whole kill and this branch never looked
			return desync(o, "Graardor attacked on the shot tick");
		}
		if (o.shotStarted)
		{
			lastShotTick = o.tick;
			shots++;
			Tile shotAt = nextMark;
			if (shotAt.equals(lane.endTile(dir)))
			{
				// End tile: red-X the far object and reverse.
				d.action = shotAt.equals(lane.northEnd) ? Action.RED_X_DOOR : Action.RED_X_ALTAR;
				dir = dir.flip();
				nextMark = lane.markAfter(shotAt, dir);
				lastMoveRedX = true;
			}
			else
			{
				d.action = Action.WALK;
				d.walkTo = lane.endTile(dir);
				nextMark = lane.markAfter(shotAt, dir);
				lastMoveRedX = false;
			}
			moveSentTick = o.tick;
			expectedTicksToMark = (shotAt.distanceTo(nextMark) + 1) / 2;
			phase = Phase.RUN;
			d.note = "shot " + shots + " at " + markName(shotAt) + ", next " + markName(nextMark);
			return d;
		}
		if (o.tick - attackSentTick >= 1)
		{
			return desync(o, "no shot after Attack");
		}
		return d;
	}

	private Decision desync(Obs o, String why)
	{
		lastDesync = "t" + o.tick + " " + why;
		recoveries++;
		Decision d = new Decision();
		if (recoveries > maxRecoveriesPerKill)
		{
			phase = Phase.HANDOFF;
			d.note = "HANDOFF: " + recoveries + " desyncs this kill, last: " + why;
			return d;
		}
		recoverTile = o.trueTile.distanceTo(lane.southEnd) <= o.trueTile.distanceTo(lane.northEnd)
			? lane.southEnd : lane.northEnd;
		phase = Phase.RECOVER_MOVE;
		if (o.graardorAttacked && recoverTile.equals(o.trueTile))
		{
			// Already on an end tile and his attack is this tick (a punch lands the same tick as the
			// animation): that IS the hit the recovery waits for. Red-X now, not on a later hitsplat.
			Decision now = landed(o, new Decision());
			now.note = "DESYNC: " + why + " on " + markName(recoverTile) + ", red-X on his hit";
			return now;
		}
		d.prayer = PrayerIntent.PROTECT_MELEE;
		d.note = "DESYNC: " + why + " -> recover at " + markName(recoverTile);
		if (!recoverTile.equals(o.trueTile))
		{
			d.action = Action.WALK;
			d.walkTo = recoverTile;
		}
		return d;
	}

	private Decision recoverMove(Obs o, Decision d)
	{
		if (recoverTile.equals(o.trueTile))
		{
			phase = Phase.RECOVER_WAIT;
			recoverWaitSince = o.tick;
			return recoverWait(o, d);
		}
		d.action = Action.WALK;
		d.walkTo = recoverTile;
		d.prayer = PrayerIntent.PROTECT_MELEE;
		d.note = "recover: to " + markName(recoverTile);
		return d;
	}

	private Decision recoverWait(Obs o, Decision d)
	{
		if (!recoverTile.equals(o.trueTile))
		{
			phase = Phase.RECOVER_MOVE;
			return recoverMove(o, d);
		}
		d.prayer = PrayerIntent.PROTECT_MELEE;
		if (o.graardorHitLanded)
		{
			return landed(o, d);
		}
		if (o.tick - recoverWaitSince > recoverHitTimeoutTicks)
		{
			phase = Phase.HANDOFF;
			d.note = "HANDOFF: no Graardor hit within " + recoverHitTimeoutTicks + " ticks";
			return d;
		}
		d.note = "recover: waiting for his hit";
		return d;
	}

	/** His hit landed while we stand on the recovery end tile: red-X away, shoot from the next mark. */
	private Decision landed(Obs o, Decision d)
	{
		d.action = recoverTile.equals(lane.northEnd) ? Action.RED_X_DOOR : Action.RED_X_ALTAR;
		dir = recoverTile.equals(lane.northEnd) ? Lane.Dir.SOUTH : Lane.Dir.NORTH;
		nextMark = lane.markAfter(recoverTile, dir);
		lastShotTick = -1000;
		moveSentTick = o.tick;
		expectedTicksToMark = (recoverTile.distanceTo(nextMark) + 1) / 2;
		lastMoveRedX = true;
		quickPrayersPending = true;
		phase = Phase.RUN;
		d.prayer = PrayerIntent.NONE;
		d.note = "recovered: hit landed, back in cycle";
		return d;
	}

	private String markName(Tile t)
	{
		if (t == null)
		{
			return "?";
		}
		if (t.equals(lane.northEnd))
		{
			return "Shoot-Door";
		}
		if (t.equals(lane.southEnd))
		{
			return "Shoot-Altar";
		}
		return (lane.northMarks.contains(t) ? "A" : "D") + "@" + t.y;
	}

	public Phase phase()
	{
		return phase;
	}

	public Lane lane()
	{
		return lane;
	}

	public Lane.Dir dir()
	{
		return dir;
	}

	public Tile nextMark()
	{
		return nextMark;
	}

	public int shots()
	{
		return shots;
	}

	public int recoveries()
	{
		return recoveries;
	}

	public String lastDesync()
	{
		return lastDesync;
	}

	/** Stop clicking (user took over). */
	public void handOff(String why)
	{
		phase = Phase.HANDOFF;
		lastDesync = why;
	}
}
