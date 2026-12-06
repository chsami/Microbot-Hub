package net.runelite.client.plugins.microbot.graardor.cycle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One north-south door-altar lane in Graardor's room.
 *
 * Built from the wiki tile markers (region 11347, plane 2):
 *  - "Shoot-Altar" = south end (red): shoot, then red-X the ALTAR, run NORTH.
 *  - "A" (red)     = shoot here while running NORTH (towards the altar).
 *  - "Shoot-Door"  = north end (green): shoot, then red-X the DOOR, run SOUTH.
 *  - "D" (green)   = shoot here while running SOUTH (towards the door).
 *
 * Spacing on both lanes: 42 A48 A54 | 57 D51 D45 | 42 -> 6, 6, 3 tiles per leg.
 */
public final class Lane
{
	public enum Dir
	{
		NORTH, // towards the altar
		SOUTH; // towards the door

		public Dir flip()
		{
			return this == NORTH ? SOUTH : NORTH;
		}
	}

	public static final int REGION = 11347;
	public static final int PLANE = 2;

	/** First kill: start on its Shoot-Door (the NW corner). */
	public static final Lane WEST = build("West", 48);
	/** Later kills: start on its Shoot-Altar (southernmost tile). */
	public static final Lane MIDDLE = build("Middle", 54);

	public final String name;
	public final int x;
	public final int plane;
	public final Tile southEnd; // Shoot-Altar
	public final Tile northEnd; // Shoot-Door
	/** Shoot tiles while running NORTH, ordered south -> north (incl. both ends). */
	public final List<Tile> northMarks;
	/** Shoot tiles while running SOUTH, ordered north -> south (incl. both ends). */
	public final List<Tile> southMarks;

	private Lane(String name, int x, int plane, List<Integer> redYs, List<Integer> greenYs, int southY, int northY)
	{
		this.name = name;
		this.x = x;
		this.plane = plane;
		this.southEnd = new Tile(x, southY, plane);
		this.northEnd = new Tile(x, northY, plane);

		List<Tile> n = new ArrayList<>();
		n.add(southEnd);
		for (int y : redYs)
		{
			n.add(new Tile(x, y, plane));
		}
		n.add(northEnd);
		this.northMarks = Collections.unmodifiableList(n);

		List<Tile> s = new ArrayList<>();
		s.add(northEnd);
		for (int y : greenYs)
		{
			s.add(new Tile(x, y, plane));
		}
		s.add(southEnd);
		this.southMarks = Collections.unmodifiableList(s);
	}

	private static Lane build(String name, int regionX)
	{
		int baseX = (REGION >> 8) << 6;
		int baseY = (REGION & 0xFF) << 6;
		return at(name, new Tile(baseX + regionX, baseY + 42, PLANE));
	}

	/**
	 * The same 6-6-3 lane with its Shoot-Altar (south end) on {@code southEnd}: the Graardor lanes,
	 * and the practice lane laid wherever the player stands during the kill-count grind.
	 */
	public static Lane at(String name, Tile southEnd)
	{
		int y0 = southEnd.y;
		List<Integer> red = new ArrayList<>();   // "A", ascending
		red.add(y0 + 6);
		red.add(y0 + 12);
		List<Integer> green = new ArrayList<>(); // "D", descending
		green.add(y0 + 9);
		green.add(y0 + 3);
		return new Lane(name, southEnd.x, southEnd.plane, red, green, y0, y0 + 15);
	}

	/** The direction we were running when we shot on {@code mark} (null if it isn't a mark). */
	public Dir dirOfShot(Tile mark)
	{
		if (northEnd.equals(mark))
		{
			return Dir.NORTH;
		}
		if (southEnd.equals(mark))
		{
			return Dir.SOUTH;
		}
		if (northMarks.contains(mark))
		{
			return Dir.NORTH;
		}
		if (southMarks.contains(mark))
		{
			return Dir.SOUTH;
		}
		return null;
	}

	public List<Tile> marks(Dir d)
	{
		return d == Dir.NORTH ? northMarks : southMarks;
	}

	/** The end tile we're running towards. */
	public Tile endTile(Dir d)
	{
		return d == Dir.NORTH ? northEnd : southEnd;
	}

	public boolean isEnd(Tile t)
	{
		return southEnd.equals(t) || northEnd.equals(t);
	}

	public boolean onLane(Tile t)
	{
		return t != null && t.x == x && t.plane == plane && t.y >= southEnd.y && t.y <= northEnd.y;
	}

	/** Signed progress along d: larger = further ahead. */
	public static int progress(Tile t, Dir d)
	{
		return d == Dir.NORTH ? t.y : -t.y;
	}

	/**
	 * The first shoot mark at or ahead of {@code from} when running {@code d}; null if past the end.
	 */
	public Tile nextMark(Tile from, Dir d)
	{
		for (Tile m : marks(d))
		{
			if (progress(m, d) >= progress(from, d))
			{
				return m;
			}
		}
		return null;
	}

	/** The mark after {@code mark} in direction d (null at the end tile). */
	public Tile markAfter(Tile mark, Dir d)
	{
		List<Tile> ms = marks(d);
		int i = ms.indexOf(mark);
		return i < 0 || i + 1 >= ms.size() ? null : ms.get(i + 1);
	}

	@Override
	public String toString()
	{
		return name + " lane x=" + x;
	}
}
