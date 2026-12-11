package net.runelite.client.plugins.microbot.automixology;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.util.concurrent.ThreadLocalRandom;
import net.runelite.api.GameObject;
import net.runelite.api.MenuAction;
import net.runelite.api.TileObject;
import net.runelite.api.WorldView;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.TileObjectType;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;

/**
 * Repeated clicks on one object (the refiner) at almost the same spot.
 *
 * {@code query().interact()} picks a fresh random point anywhere on the clickbox every time, so a
 * fast spam swings the mouse all over the object. This picks one anchor point inside the object's
 * clickbox and clicks within 1 px of it (a 3x3 box), the way a hand resting on the mouse would.
 * A new anchor is picked when the object changes or the anchor is no longer on it (camera moved,
 * an interface now covers it).
 *
 * Same menu entry as {@code Rs2TileObjectModel.click()} with its first option. Script thread only.
 */
final class SpamClicker
{
	private int objectId = -1;
	private Point anchor;

	void reset()
	{
		objectId = -1;
		anchor = null;
	}

	/**
	 * Moves the pointer onto this object's click spot along a natural-mouse path, without clicking, if
	 * it isn't within 2 px of it already. Call it before a quick click so the click doesn't snap the
	 * pointer across the screen. False if the object isn't clickable.
	 */
	boolean hoverOnto(int id)
	{
		Rs2TileObjectModel obj = Microbot.getRs2TileObjectCache().query().withId(id).nearest();
		if (obj == null)
		{
			return false;
		}
		Shape shape = Microbot.getClientThread().runOnClientThreadOptional(obj.getTileObject()::getClickbox).orElse(null);
		if (shape == null)
		{
			return false;
		}
		Rectangle clear = Rs2UiHelper.clearClickArea(shape.getBounds());
		if (clear == null || Rs2UiHelper.isFallbackRectangle(clear))
		{
			return false;
		}
		updateAnchor(id, shape, clear);
		if (anchor == null)
		{
			return false;
		}
		if (!isNearAnchor())
		{
			Microbot.getNaturalMouse().moveTo(anchor.x, anchor.y);
		}
		return true;
	}

	/** The pointer is within 2 px of the click spot. */
	boolean isNearAnchor()
	{
		Point mouse = Microbot.getMouse().getMousePosition();
		return anchor != null && mouse != null && mouse.distance(anchor) <= 2.0;
	}

	private void updateAnchor(int id, Shape shape, Rectangle clear)
	{
		if (id != objectId || anchor == null || !shape.contains(anchor) || !clear.contains(anchor))
		{
			// The pointer is usually already on the object (it just used a potion on it): stay right there.
			Point mouse = Microbot.getMouse().getMousePosition();
			anchor = mouse != null && shape.contains(mouse) && clear.contains(mouse) ? new Point(mouse) : pickAnchor(shape, clear);
			objectId = id;
		}
	}

	/**
	 * One click on the nearest object with this id. False if it isn't there or isn't clickable.
	 *
	 * @param quick false: glide onto the spot along a natural-mouse path (first click of a burst);
	 *              true: click where the pointer already is, give or take the 1 px jitter, with a
	 *              short press (~90-190 ms per click in all, so a fast rhythm is possible)
	 */
	boolean click(int id, boolean quick)
	{
		Rs2TileObjectModel obj = Microbot.getRs2TileObjectCache().query().withId(id).nearest();
		if (obj == null)
		{
			return false;
		}
		TileObject tileObject = obj.getTileObject();
		WorldView worldView = obj.getWorldView();
		Shape shape = Microbot.getClientThread().runOnClientThreadOptional(tileObject::getClickbox).orElse(null);
		if (shape == null || worldView == null)
		{
			return false;
		}
		Rectangle clear = Rs2UiHelper.clearClickArea(shape.getBounds());
		if (clear == null || Rs2UiHelper.isFallbackRectangle(clear))
		{
			return false;
		}
		updateAnchor(id, shape, clear);
		if (anchor == null)
		{
			return false;
		}

		int param0 = obj.getLocalLocation().getSceneX();
		int param1 = obj.getLocalLocation().getSceneY();
		if (obj.getTileObjectType() == TileObjectType.GAME && tileObject instanceof GameObject)
		{
			GameObject go = (GameObject) tileObject;
			if (go.sizeX() > 1)
			{
				param0 -= go.sizeX() / 2;
			}
			if (go.sizeY() > 1)
			{
				param1 -= go.sizeY() / 2;
			}
		}

		NewMenuEntry entry = new NewMenuEntry()
			.param0(param0)
			.param1(param1)
			.opcode(MenuAction.GAME_OBJECT_FIRST_OPTION.getId())
			.identifier(obj.getId())
			.itemId(-1)
			.option("")
			.target(obj.getName())
			.setWorldViewId(worldView.getId())
			.gameObject(tileObject);
		if (quick && !isNearAnchor())
		{
			// Something moved the pointer (you, antiban): glide back first instead of snapping.
			Microbot.getNaturalMouse().moveTo(anchor.x, anchor.y);
		}
		Rectangle spot = new Rectangle(anchor.x - 1, anchor.y - 1, 3, 3);
		if (quick)
		{
			Microbot.doInvokeQuick(entry, spot);
		}
		else
		{
			Microbot.doInvoke(entry, spot);
		}
		return true;
	}

	/** A point well inside the clickbox: near its middle, on the object's shape, clear of interfaces. */
	private static Point pickAnchor(Shape shape, Rectangle clear)
	{
		Rectangle b = shape.getBounds();
		ThreadLocalRandom r = ThreadLocalRandom.current();
		for (int i = 0; i < 40; i++)
		{
			int x = (int) Math.round(b.getCenterX() + r.nextGaussian() * b.width / 8.0);
			int y = (int) Math.round(b.getCenterY() + r.nextGaussian() * b.height / 8.0);
			Point p = new Point(x, y);
			// the 3x3 box around it must be on the object too
			if (shape.contains(x - 1, y - 1) && shape.contains(x + 1, y + 1) && clear.contains(p))
			{
				return p;
			}
		}
		net.runelite.api.Point fallback = Rs2UiHelper.getClickingPoint(clear, true);
		return fallback == null ? null : new Point(fallback.getX(), fallback.getY());
	}
}
