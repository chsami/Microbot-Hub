package net.runelite.client.plugins.microbot.graardor.input;

import java.awt.Rectangle;
import java.awt.Shape;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.MenuAction;
import net.runelite.api.ObjectComposition;
import net.runelite.api.Scene;
import net.runelite.api.Tile;
import net.runelite.api.TileObject;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;

/**
 * The clicks the Graardor plugin sends, built on CG Prep's {@link QuickClicks} (menu entries +
 * where they are on screen) and {@link HumanInput} (natural-mouse travel, Fitts timing, one
 * gesture under Microbot's input lock). Every method returns whether the click actually went out
 * (false: target not on screen, a real mouse in use, input lock busy). Call from the fight thread.
 * Tiles passed in are TEMPLATE coordinates (Graardor's room is an instance); they're converted to
 * the loaded instance here.
 */
public final class FightInput
{
	private final Client client;
	private final HumanInput human = new HumanInput();
	/** INSTANT: Microbot.doInvokeQuick (cursor jumps). NATURAL: the cursor travels there. */
	private volatile boolean natural = true;

	public FightInput(Client client)
	{
		this.client = client;
	}

	public void setNatural(boolean natural)
	{
		this.natural = natural;
	}

	public boolean attack(int npcIndex) throws InterruptedException
	{
		return send(QuickClicks.attack(client, npcIndex));
	}

	/** "Walk here" on a tile in the 3D view (false if it isn't on screen). */
	public boolean walk(WorldPoint template) throws InterruptedException
	{
		WorldPoint raw = toInstance(template);
		QuickClicks.Target t = QuickClicks.walk(client, raw);
		if (t != null)
		{
			return send(t);
		}
		// not on screen (0.2.0 log: the run to the door end was skipped): walk by the minimap instead
		lastWalkMinimap = true;
		return net.runelite.client.plugins.microbot.util.walker.Rs2Walker.walkMiniMap(raw);
	}

	/** The last walk() went by the minimap (target off screen). */
	public volatile boolean lastWalkMinimap;

	private WorldPoint toInstance(WorldPoint template)
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() -> instancePoint(template)).orElse(template);
	}

	/** Client thread. */
	private WorldPoint instancePoint(WorldPoint template)
	{
		if (template == null || client.getTopLevelWorldView() == null || !client.getTopLevelWorldView().isInstance())
		{
			return template;
		}
		java.util.Collection<WorldPoint> all = WorldPoint.toLocalInstance(client.getTopLevelWorldView(), template);
		return all == null || all.isEmpty() ? template : all.iterator().next();
	}

	/** Client thread: an instance point back to template coordinates (for the log). */
	private WorldPoint templatePoint(WorldPoint raw)
	{
		if (raw == null || client.getTopLevelWorldView() == null || !client.getTopLevelWorldView().isInstance())
		{
			return raw;
		}
		LocalPoint lp = LocalPoint.fromWorld(client.getTopLevelWorldView(), raw);
		return lp == null ? raw : WorldPoint.fromLocalInstance(client, lp);
	}

	public boolean prayer(Rs2PrayerEnum p) throws InterruptedException
	{
		if (!human.ensureTab(InputTiming.Tab.PRAYER))
		{
			return false;
		}
		return send(QuickClicks.prayer(client, p));
	}

	/** An inventory item's named action (e.g. "Release" for a moonlight moth). */
	public boolean use(int slot, int itemId, String action) throws InterruptedException
	{
		if (!human.ensureTab(InputTiming.Tab.INVENTORY))
		{
			return false;
		}
		return send(QuickClicks.item(client, slot, itemId, action));
	}

	public boolean drink(int slot, int itemId) throws InterruptedException
	{
		if (!human.ensureTab(InputTiming.Tab.INVENTORY))
		{
			return false;
		}
		return send(QuickClicks.item(client, slot, itemId, "Drink"));
	}

	/** The quick-prayer orb next to the minimap (no tab needed). */
	public boolean quickPrayers() throws InterruptedException
	{
		QuickClicks.Target t = Microbot.getClientThread().runOnClientThreadOptional(() ->
		{
			net.runelite.api.widgets.Widget w = client.getWidget(net.runelite.api.gameval.InterfaceID.Orbs.PRAYERBUTTON);
			if (w == null || w.isHidden())
			{
				return null;
			}
			QuickClicks.Target x = new QuickClicks.Target();
			x.entry = new NewMenuEntry().option("Quick-prayers").target("").param0(-1)
				.param1(net.runelite.api.gameval.InterfaceID.Orbs.PRAYERBUTTON).opcode(MenuAction.CC_OP.getId()).identifier(1).itemId(-1);
			Rectangle r = w.getBounds();
			x.rect = r == null || r.width <= 6 ? r : new Rectangle(r.x + 3, r.y + 3, r.width - 6, r.height - 6);
			return x;
		}).orElse(null);
		return send(t);
	}

	/** The run orb next to the minimap. */
	public boolean runOrb() throws InterruptedException
	{
		QuickClicks.Target t = Microbot.getClientThread().runOnClientThreadOptional(() ->
		{
			net.runelite.api.widgets.Widget w = client.getWidget(net.runelite.api.gameval.InterfaceID.Orbs.RUNBUTTON);
			if (w == null || w.isHidden())
			{
				return null;
			}
			QuickClicks.Target x = new QuickClicks.Target();
			x.entry = new NewMenuEntry().option("Toggle Run").target("").param0(-1)
				.param1(net.runelite.api.gameval.InterfaceID.Orbs.RUNBUTTON).opcode(MenuAction.CC_OP.getId()).identifier(1).itemId(-1);
			Rectangle r = w.getBounds();
			x.rect = r == null || r.width <= 6 ? r : new Rectangle(r.x + 3, r.y + 3, r.width - 6, r.height - 6);
			return x;
		}).orElse(null);
		return send(t);
	}

	public boolean eat(int slot, int itemId) throws InterruptedException
	{
		if (!human.ensureTab(InputTiming.Tab.INVENTORY))
		{
			return false;
		}
		return send(QuickClicks.item(client, slot, itemId, "Eat"));
	}

	/** Wield / Wear / Equip, whichever the item has. */
	public boolean wear(int slot, int itemId) throws InterruptedException
	{
		if (!human.ensureTab(InputTiming.Tab.INVENTORY))
		{
			return false;
		}
		for (String a : new String[]{"Wield", "Wear", "Equip"})
		{
			QuickClicks.Target t = QuickClicks.item(client, slot, itemId, a);
			if (t != null)
			{
				return send(t);
			}
		}
		return false;
	}

	/** Turn the special attack bar on (Microbot's own toggle; not timing-critical, minion phase only). */
	public boolean specOn()
	{
		return net.runelite.client.plugins.microbot.util.combat.Rs2Combat.getSpecState()
			|| net.runelite.client.plugins.microbot.util.combat.Rs2Combat.setSpecState(true);
	}

	/** "Take" a ground item on a template tile. */
	public boolean take(int itemId, String name, WorldPoint template) throws InterruptedException
	{
		QuickClicks.Target t = Microbot.getClientThread().runOnClientThreadOptional(() ->
		{
			WorldPoint raw = instancePoint(template);
			LocalPoint lp = client.getTopLevelWorldView() == null ? null : LocalPoint.fromWorld(client.getTopLevelWorldView(), raw);
			if (lp == null)
			{
				return null;
			}
			java.awt.Polygon poly = net.runelite.api.Perspective.getCanvasTilePoly(client, lp);
			if (poly == null || !Rs2UiHelper.isRectangleWithinViewport(poly.getBounds()))
			{
				return null;
			}
			QuickClicks.Target x = new QuickClicks.Target();
			x.entry = new NewMenuEntry().option("Take").target(name == null ? "" : name).identifier(itemId).itemId(-1)
				.type(MenuAction.GROUND_ITEM_THIRD_OPTION).param0(lp.getSceneX()).param1(lp.getSceneY())
				.worldViewId(client.getTopLevelWorldView().getId());
			x.shape = poly;
			x.rect = poly.getBounds();
			return x;
		}).orElse(null);
		return send(t);
	}

	/**
	 * The red-X click: the object's FIRST action on the nearest object called {@code name} within
	 * {@code radius} tiles of {@code near}. Returns a short description of what was clicked, or
	 * null if nothing was found / sent.
	 */
	public String redX(String name, WorldPoint near, int radius) throws InterruptedException
	{
		return objectAction(name, near, radius, null);
	}

	/** Is the named object within {@code radius} of {@code near}? (no click) */
	public boolean hasObject(String name, WorldPoint near, int radius)
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() -> find(name, instancePoint(near), radius, null) != null).orElse(false);
	}

	/**
	 * Clicks an object's option containing {@code contains} (case-insensitive; null = its first
	 * option), e.g. "private" on the Big door. Null if the object or the option isn't there.
	 */
	public String objectAction(String name, WorldPoint near, int radius, String contains) throws InterruptedException
	{
		Found f = Microbot.getClientThread().runOnClientThreadOptional(() -> find(name, instancePoint(near), radius, contains)).orElse(null);
		if (f == null)
		{
			return null;
		}
		if (f.offscreen)
		{
			// off screen: send the menu entry directly (the cursor can't travel to it)
			return QuickClicks.sendQuick(f.target) ? f.describe + " (off screen, sent directly)" : null;
		}
		return send(f.target) ? f.describe : null;
	}

	/** Every named object within {@code radius} of {@code near}, for the start-of-session log. */
	public String listObjects(WorldPoint near, int radius)
	{
		return Microbot.getClientThread().runOnClientThreadOptional(() ->
		{
			StringBuilder b = new StringBuilder();
			forEachObject(instancePoint(near), radius, (o, comp) ->
			{
				WorldPoint w = templatePoint(o.getWorldLocation());
				b.append(comp.getName()).append('#').append(o.getId()).append('@').append(w.getX()).append(',').append(w.getY())
					.append(" ").append(java.util.Arrays.toString(comp.getActions())).append("; ");
			});
			return b.toString();
		}).orElse("");
	}

	private boolean send(QuickClicks.Target t) throws InterruptedException
	{
		if (t == null)
		{
			return false;
		}
		if (natural && (deadlineMs <= 0 || System.currentTimeMillis() < deadlineMs - 220))
		{
			human.deadlineMs = deadlineMs;
			try
			{
				return human.click(t);
			}
			finally
			{
				human.deadlineMs = 0;
			}
		}
		if (natural)
		{
			lateQuick++;
		}
		return QuickClicks.sendQuick(t);
	}

	/**
	 * A click that must land this tick (the cycle's move / attack / red-X): if there's no time left for
	 * the cursor to travel, the menu entry is sent directly. 0 = no deadline.
	 */
	public volatile long deadlineMs;
	/** How many deadline clicks went out directly (no time for the cursor). */
	public volatile int lateQuick;

	// ------------------------------------------------------------------ objects (client thread)

	private static final class Found
	{
		QuickClicks.Target target;
		String describe;
		boolean offscreen;
	}

	private interface ObjVisitor
	{
		void visit(TileObject o, ObjectComposition comp);
	}

	private Found find(String name, WorldPoint near, int radius, String contains)
	{
		TileObject[] best = new TileObject[1];
		ObjectComposition[] bestComp = new ObjectComposition[1];
		int[] bestD = {Integer.MAX_VALUE};
		forEachObject(near, radius, (o, comp) ->
		{
			if (!name.equalsIgnoreCase(comp.getName()) || firstAction(comp) == null)
			{
				return;
			}
			int d = o.getWorldLocation().distanceTo2D(near);
			if (d < bestD[0])
			{
				bestD[0] = d;
				best[0] = o;
				bestComp[0] = comp;
			}
		});
		TileObject o = best[0];
		if (o == null)
		{
			return null;
		}
		ObjectComposition comp = bestComp[0];
		int idx = 0;
		if (contains != null)
		{
			idx = -1;
			String[] acts = comp.getActions();
			for (int i = 0; acts != null && i < acts.length && i < 5; i++)
			{
				if (acts[i] != null && acts[i].toLowerCase().contains(contains.toLowerCase()))
				{
					idx = i;
					break;
				}
			}
			if (idx < 0)
			{
				return null;
			}
		}
		String action = comp.getActions()[idx];
		MenuAction[] ops = {MenuAction.GAME_OBJECT_FIRST_OPTION, MenuAction.GAME_OBJECT_SECOND_OPTION, MenuAction.GAME_OBJECT_THIRD_OPTION,
			MenuAction.GAME_OBJECT_FOURTH_OPTION, MenuAction.GAME_OBJECT_FIFTH_OPTION};
		LocalPoint lp = o.getLocalLocation();
		if (lp == null)
		{
			return null;
		}
		int x = lp.getSceneX();
		int y = lp.getSceneY();
		if (o instanceof GameObject)
		{
			net.runelite.api.Point min = ((GameObject) o).getSceneMinLocation();
			if (min != null)
			{
				x = min.getX();
				y = min.getY();
			}
		}
		QuickClicks.Target t = new QuickClicks.Target();
		t.entry = new NewMenuEntry().option(action).target(comp.getName()).identifier(o.getId()).itemId(-1)
			.type(ops[idx]).param0(x).param1(y).gameObject(o)
			.worldViewId(client.getTopLevelWorldView().getId());
		Shape hull = o.getClickbox();
		t.shape = hull;
		Rectangle box = Rs2UiHelper.getObjectClickbox(o);
		t.rect = box == null || Rs2UiHelper.isFallbackRectangle(box) ? (hull == null ? null : hull.getBounds()) : box;
		Found f = new Found();
		if (t.rect == null || !Rs2UiHelper.isRectangleWithinViewport(t.rect))
		{
			f.offscreen = true;
			t.rect = Rs2UiHelper.getDefaultRectangle();
			t.shape = null;
		}
		f.target = t;
		WorldPoint w = templatePoint(o.getWorldLocation());
		f.describe = action + " " + comp.getName() + "#" + o.getId() + "@" + w.getX() + "," + w.getY();
		return f;
	}

	private void forEachObject(WorldPoint near, int radius, ObjVisitor v)
	{
		if (client.getTopLevelWorldView() == null)
		{
			return;
		}
		Scene scene = client.getTopLevelWorldView().getScene();
		Tile[][][] tiles = scene == null ? null : scene.getTiles();
		if (tiles == null || near.getPlane() >= tiles.length)
		{
			return;
		}
		LocalPoint c = LocalPoint.fromWorld(client.getTopLevelWorldView(), near);
		if (c == null)
		{
			return;
		}
		Tile[][] plane = tiles[near.getPlane()];
		for (int sx = c.getSceneX() - radius; sx <= c.getSceneX() + radius; sx++)
		{
			for (int sy = c.getSceneY() - radius; sy <= c.getSceneY() + radius; sy++)
			{
				if (sx < 0 || sy < 0 || sx >= plane.length || sy >= plane[sx].length || plane[sx][sy] == null)
				{
					continue;
				}
				Tile tile = plane[sx][sy];
				if (tile.getGameObjects() != null)
				{
					for (GameObject g : tile.getGameObjects())
					{
						visit(g, v);
					}
				}
				visit(tile.getWallObject(), v);
				visit(tile.getDecorativeObject(), v);
				visit(tile.getGroundObject(), v);
			}
		}
	}

	private void visit(TileObject o, ObjVisitor v)
	{
		if (o == null)
		{
			return;
		}
		ObjectComposition comp = client.getObjectDefinition(o.getId());
		if (comp != null && comp.getImpostorIds() != null)
		{
			ObjectComposition imp = comp.getImpostor();
			comp = imp == null ? comp : imp;
		}
		if (comp != null && comp.getName() != null && !"null".equals(comp.getName()))
		{
			v.visit(o, comp);
		}
	}

	private static String firstAction(ObjectComposition comp)
	{
		String[] a = comp.getActions();
		return a == null || a.length == 0 || a[0] == null ? null : a[0];
	}
}
