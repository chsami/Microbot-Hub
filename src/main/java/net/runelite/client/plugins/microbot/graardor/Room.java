package net.runelite.client.plugins.microbot.graardor;

import java.util.Collection;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.graardor.cycle.Lane;
import net.runelite.client.plugins.microbot.graardor.cycle.Tile;

/**
 * Graardor's room. It IS an instance (0.1.0 log: inside, the player stood at ~12656,7673): every
 * tile is converted to the template (real-world) coordinates the lanes are written in, and back to
 * instance coordinates for clicks and drawing. Outside an instance both are the same.
 * The bounding box is generous (lanes are x 2864/2870, y 5354-5369; the Big door is on the west
 * wall at 2863,5354, the Bandos altar north at 2870,5371).
 */
public final class Room
{
	public static final String GRAARDOR = "General Graardor";
	public static final String STRONGSTACK = "Sergeant Strongstack"; // melee
	public static final String STEELWILL = "Sergeant Steelwill";     // magic
	public static final String GRIMSPIKE = "Sergeant Grimspike";     // ranged

	private static final int MIN_X = 2864;
	private static final int MAX_X = 2878;
	private static final int MIN_Y = 5350;
	private static final int MAX_Y = 5373;

	private Room()
	{
	}

	public static boolean inRoom(WorldPoint wp)
	{
		return wp != null && wp.getPlane() == Lane.PLANE
			&& wp.getX() >= MIN_X && wp.getX() <= MAX_X && wp.getY() >= MIN_Y && wp.getY() <= MAX_Y;
	}

	/** The tile you stand on outside (west of) the Big door, or next to it. */
	public static boolean outsideDoor(WorldPoint wp)
	{
		return wp != null && wp.getPlane() == Lane.PLANE && wp.getX() >= 2856 && wp.getX() <= 2863
			&& wp.getY() >= 5350 && wp.getY() <= 5358;
	}

	/** The Big door (template), on the west wall at the Shoot-Altar row. */
	public static final WorldPoint DOOR = new WorldPoint(2863, 5354, 2);

	/** Can a player stand on this template tile? Client thread. */
	public static boolean walkable(Client client, WorldPoint template)
	{
		WorldPoint raw = instance(client, template);
		if (client.getTopLevelWorldView() == null || raw == null)
		{
			return false;
		}
		LocalPoint lp = LocalPoint.fromWorld(client.getTopLevelWorldView(), raw);
		net.runelite.api.CollisionData[] maps = client.getTopLevelWorldView().getCollisionMaps();
		if (lp == null || maps == null || raw.getPlane() >= maps.length || maps[raw.getPlane()] == null)
		{
			return false;
		}
		int f = maps[raw.getPlane()].getFlags()[lp.getSceneX()][lp.getSceneY()];
		int block = net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_FULL | net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_OBJECT
			| net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_FLOOR;
		return (f & block) == 0 && inRoom(template);
	}

	/** Can a player stand on this tile (anywhere, not just the room)? Client thread. */
	public static boolean standable(Client client, WorldPoint template)
	{
		WorldPoint raw = instance(client, template);
		if (client.getTopLevelWorldView() == null || raw == null)
		{
			return false;
		}
		LocalPoint lp = LocalPoint.fromWorld(client.getTopLevelWorldView(), raw);
		net.runelite.api.CollisionData[] maps = client.getTopLevelWorldView().getCollisionMaps();
		if (lp == null || maps == null || raw.getPlane() >= maps.length || maps[raw.getPlane()] == null)
		{
			return false;
		}
		int f = maps[raw.getPlane()].getFlags()[lp.getSceneX()][lp.getSceneY()];
		int block = net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_FULL | net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_OBJECT
			| net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_FLOOR;
		return (f & block) == 0;
	}

	public static boolean isMinion(String name)
	{
		return STRONGSTACK.equals(name) || STEELWILL.equals(name) || GRIMSPIKE.equals(name);
	}

	/** An actor's TRUE (server) tile in template coordinates. Client thread. */
	public static WorldPoint template(Client client, Actor a)
	{
		return a == null ? null : template(client, a.getWorldLocation());
	}

	/** An instance world point -> template coordinates (unchanged outside instances). Client thread. */
	public static WorldPoint template(Client client, WorldPoint raw)
	{
		if (raw == null || client.getTopLevelWorldView() == null || !client.getTopLevelWorldView().isInstance())
		{
			return raw;
		}
		LocalPoint lp = LocalPoint.fromWorld(client.getTopLevelWorldView(), raw);
		return lp == null ? raw : WorldPoint.fromLocalInstance(client, lp);
	}

	/** Template coordinates -> where that tile is in the loaded instance (unchanged outside). Client thread. */
	public static WorldPoint instance(Client client, WorldPoint template)
	{
		if (template == null || client.getTopLevelWorldView() == null || !client.getTopLevelWorldView().isInstance())
		{
			return template;
		}
		Collection<WorldPoint> all = WorldPoint.toLocalInstance(client.getTopLevelWorldView(), template);
		return all == null || all.isEmpty() ? template : all.iterator().next();
	}

	public static Tile tile(WorldPoint wp)
	{
		return wp == null ? null : new Tile(wp.getX(), wp.getY(), wp.getPlane());
	}

	public static WorldPoint wp(Tile t)
	{
		return new WorldPoint(t.x, t.y, t.plane);
	}
}
