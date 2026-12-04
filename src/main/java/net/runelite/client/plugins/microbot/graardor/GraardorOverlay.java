package net.runelite.client.plugins.microbot.graardor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Polygon;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.client.plugins.microbot.graardor.cycle.CycleController;
import net.runelite.client.plugins.microbot.graardor.cycle.Lane;
import net.runelite.client.plugins.microbot.graardor.cycle.Tile;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

/** The lane marks in the scene: red = shoot running north (A), green = running south (D), cyan = next. */
public class GraardorOverlay extends Overlay
{
	private static final Color RED = new Color(255, 0, 0, 160);
	private static final Color GREEN = new Color(29, 255, 0, 160);
	private static final Color NEXT = new Color(0, 230, 255, 230);

	private final Client client;
	private final GraardorConfig config;
	private volatile Driver driver;

	@Inject
	GraardorOverlay(Client client, GraardorConfig config)
	{
		this.client = client;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
	}

	void setDriver(Driver driver)
	{
		this.driver = driver;
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		Driver d = driver;
		if (d == null || !config.showOverlay() || client.getTopLevelWorldView() == null)
		{
			return null;
		}
		Snap s = d.last;
		CycleController ctl = d.controller();
		Tile next = ctl.phase() == CycleController.Phase.IDLE || ctl.phase() == CycleController.Phase.HANDOFF ? null : ctl.nextMark();
		if (s != null && s.inRoom)
		{
			drawLane(g, Lane.WEST, next);
			drawLane(g, Lane.MIDDLE, next);
		}
		Lane p = d.practiceLane();
		if (p != null && d.mode == GraardorConfig.Mode.PRACTICE)
		{
			drawLane(g, p, next);
		}
		return null;
	}

	private void drawLane(Graphics2D g, Lane lane, Tile next)
	{
		for (Tile t : lane.northMarks)
		{
			draw(g, t, lane.northEnd.equals(t) ? GREEN : RED, label(lane, t), next);
		}
		for (Tile t : lane.southMarks)
		{
			if (!lane.isEnd(t))
			{
				draw(g, t, GREEN, "D", next);
			}
		}
	}

	private static String label(Lane lane, Tile t)
	{
		if (lane.northEnd.equals(t))
		{
			return "Shoot-Door";
		}
		if (lane.southEnd.equals(t))
		{
			return "Shoot-Altar";
		}
		return "A";
	}

	private void draw(Graphics2D g, Tile t, Color c, String text, Tile next)
	{
		net.runelite.api.coords.WorldPoint at0 = Room.instance(client, Room.wp(t));
		LocalPoint lp = LocalPoint.fromWorld(client.getTopLevelWorldView(), at0);
		if (lp == null || at0.getPlane() != client.getTopLevelWorldView().getPlane())
		{
			return;
		}
		Polygon poly = Perspective.getCanvasTilePoly(client, lp);
		if (poly == null)
		{
			return;
		}
		boolean isNext = t.equals(next);
		OverlayUtil.renderPolygon(g, poly, isNext ? NEXT : c, new Color(0, 0, 0, isNext ? 60 : 20), new BasicStroke(isNext ? 3f : 1.5f));
		Point at = Perspective.getCanvasTextLocation(client, g, lp, text, 0);
		if (at != null)
		{
			OverlayUtil.renderTextLocation(g, at, text, isNext ? NEXT : Color.WHITE);
		}
	}
}
