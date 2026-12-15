package net.runelite.client.plugins.microbot.automixology;

import java.awt.Rectangle;
import java.awt.Shape;
import java.util.ArrayList;
import java.util.List;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Puts the camera where every lab object the plugin clicks is on screen at once, so no click ever
 * has to turn the camera first (that's what {@code interact()} does when an object is off screen,
 * and it costs a second or more each time).
 *
 * Near top-down pitch, then zoom out step by step until levers, vessel, the three stations and the
 * conveyor are all visible and clear of interfaces (the hopper and refiner by the bank are only used
 * when restocking, and from the stations they sit behind the chatbox). Script thread only.
 */
final class LabCamera
{
	private static final Logger log = LoggerFactory.getLogger(LabCamera.class);

	static final int[] KEY_OBJECTS = {
		ObjectID.MM_LAB_SWITCH_MOX, ObjectID.MM_LAB_SWITCH_AGA, ObjectID.MM_LAB_SWITCH_LYE,
		ObjectID.MM_LAB_VESSEL,
		ObjectID.MM_LAB_MACHINE_AGITATOR, ObjectID.MM_LAB_MACHINE_RETORT, ObjectID.MM_LAB_MACHINE_ALEMBIC,
		ObjectID.MM_LAB_CONVEYOR,
	};

	private static final int PITCH = 383;     // legacy max: nearly top-down
	private static final int ZOOM_STEP = 40;   // lower zoom value = further out
	private static final int MAX_STEPS = 6;

	private LabCamera()
	{
	}

	/** Objects from {@link #KEY_OBJECTS} not fully clickable on screen right now (by id). */
	static List<Integer> notVisible()
	{
		List<Integer> missing = new ArrayList<>();
		for (int id : KEY_OBJECTS)
		{
			if (!visible(id))
			{
				missing.add(id);
			}
		}
		return missing;
	}

	/**
	 * Sets pitch and zoom so everything is on screen. Returns true when it is. Leaves the camera
	 * alone when everything already is.
	 */
	static boolean setUp()
	{
		List<Integer> missing = notVisible();
		if (missing.isEmpty())
		{
			return true;
		}
		int startZoom = Rs2Camera.getZoom();
		int initialMissing = missing.size();
		if (Rs2Camera.getPitch() < PITCH - 5)
		{
			Rs2Camera.setPitch(PITCH);
			Global.sleep(250);
			missing = notVisible();
		}
		int zoom = Rs2Camera.getZoom();
		for (int i = 0; i < MAX_STEPS && !missing.isEmpty(); i++)
		{
			int target = zoom - ZOOM_STEP;
			Rs2Camera.setZoom(target);
			Global.sleepUntil(() -> Rs2Camera.getZoom() != target + ZOOM_STEP, 600);
			Global.sleep(120);
			int now = Rs2Camera.getZoom();
			if (now >= zoom)
			{
				break; // at the zoom-out limit
			}
			zoom = now;
			missing = notVisible();
		}
		if (!missing.isEmpty() && missing.size() >= initialMissing)
		{
			// Zooming out didn't help: the check can't see something (or the lab doesn't fit); put the zoom back.
			Rs2Camera.setZoom(startZoom);
		}
		log.info("[AutoMixology] CAMERA pitch {} zoom {} -> {}: {}", Rs2Camera.getPitch(), startZoom, Rs2Camera.getZoom(),
			missing.isEmpty() ? "all lab objects on screen" : "still off screen: " + missing + " (" + why(missing.get(0)) + ")");
		return missing.isEmpty();
	}

	private static boolean visible(int id)
	{
		return why(id) == null;
	}

	/** Null if the object is clickable on screen, else the reason (for the log). */
	private static String why(int id)
	{
		Rs2TileObjectModel obj = Microbot.getRs2TileObjectCache().query().withId(id).nearest();
		if (obj == null)
		{
			return id + " not found";
		}
		Shape shape = Microbot.getClientThread().runOnClientThreadOptional(obj.getTileObject()::getClickbox).orElse(null);
		if (shape == null)
		{
			return id + " has no clickbox (off screen)";
		}
		Rectangle b = shape.getBounds();
		if (b.isEmpty())
		{
			return id + " empty clickbox";
		}
		// clearClickArea: the largest part of the clickbox inside the game view and clear of interfaces.
		Rectangle clear = Rs2UiHelper.clearClickArea(b);
		if (clear == null || clear.isEmpty() || Rs2UiHelper.isFallbackRectangle(clear))
		{
			return id + " covered or outside the view, box " + b;
		}
		if ((long) clear.width * clear.height < 0.3 * (long) b.width * b.height)
		{
			return id + " mostly covered, box " + b + " clear " + clear;
		}
		return null;
	}
}
