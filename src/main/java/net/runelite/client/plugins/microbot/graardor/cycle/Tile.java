package net.runelite.client.plugins.microbot.graardor.cycle;

/**
 * A world tile. Pure (no RuneLite types) so the cycle logic can be checked offline.
 * The plugin converts WorldPoint <-> Tile at the edge.
 */
public final class Tile
{
	public final int x;
	public final int y;
	public final int plane;

	public Tile(int x, int y, int plane)
	{
		this.x = x;
		this.y = y;
		this.plane = plane;
	}

	/** RuneLite ground-marker format: regionId + region-local x/y. */
	public static Tile fromRegion(int regionId, int regionX, int regionY, int plane)
	{
		int baseX = (regionId >> 8) << 6;
		int baseY = (regionId & 0xFF) << 6;
		return new Tile(baseX + regionX, baseY + regionY, plane);
	}

	/** Chebyshev distance in tiles (same plane assumed). */
	public int distanceTo(Tile o)
	{
		return Math.max(Math.abs(x - o.x), Math.abs(y - o.y));
	}

	@Override
	public boolean equals(Object o)
	{
		if (!(o instanceof Tile))
		{
			return false;
		}
		Tile t = (Tile) o;
		return x == t.x && y == t.y && plane == t.plane;
	}

	@Override
	public int hashCode()
	{
		return (x * 31 + y) * 31 + plane;
	}

	@Override
	public String toString()
	{
		return x + "," + y + "," + plane;
	}
}
