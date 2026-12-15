package net.runelite.client.plugins.microbot.accountstarter.run;

import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Area;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.GameObject;
import net.runelite.api.Menu;
import net.runelite.api.MenuEntry;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;

/**
 * The house world click, ported from Anvil Smither's clickLikeAPlayer and Herbi Hunter's lead: one natural-mouse trip to
 * a point inside the target's real outline, wait for the game's own left click to be the wanted option on the wanted
 * identifier, press in place. Resting on it already: press without moving. Aims again up to 3 times; the client's own
 * click is the fallback. The caller keeps its own success/failure handling and its one click per action.
 */
@Slf4j
final class HumanClick {
    private static final int ATTEMPTS = 2;
    private static final int MAX_LEAD_PX = 16;
    /** Running scrolls the scene at roughly 0.1-0.2 px/ms; above this it is not a slide. */
    private static final double MAX_SCROLL_PX_PER_MS = 1.0;
    private static final long PRESS_LEAD_MS = 60;
    /** A move past this is a stall, not mouse speed; real trips take 150-340 ms. */
    private static final long MOVE_SAMPLE_MAX_MS = 600;
    /** A zero-length move (already there) is not mouse speed. */
    private static final long MOVE_SAMPLE_MIN_MS = 40;
    private static final int HUMAN_DWELL_MIN_MS = 90;
    private static final int HUMAN_DWELL_MAX_MS = 150;
    private static volatile long travelMs = 250;

    private HumanClick() {}

    /** What the cursor can rest on, for telling "on the target, option is in the right-click menu" from "on something else". */
    enum Kind { NPC, OBJECT, ITEM }

    /** The id the game puts on an NPC's menu entry is its index; its params are 0, so none are checked. */
    static boolean npc(Rs2NpcModel npc, String action) {
        return click(Kind.NPC, () -> hull(npc), npc::isMoving, action, npc.getIndex(), -1, -1, npc::getWorldLocation,
                () -> npc.click(action));
    }

    /** Params are the object's scene tile, as Rs2TileObjectModel.click sends them: a neighbour with the same id does not count. */
    static boolean object(Rs2TileObjectModel object, String action) {
        int x = -1, y = -1;
        LocalPoint lp = object.getLocalLocation();
        if (lp != null) {
            x = lp.getSceneX();
            y = lp.getSceneY();
            if (object.getTileObject() instanceof GameObject) {
                GameObject go = (GameObject) object.getTileObject();
                x = sceneCoord(x, go.sizeX());
                y = sceneCoord(y, go.sizeY());
            }
        }
        return click(Kind.OBJECT, object::getClickbox, () -> false, action, object.getId(), x, y, object::getWorldLocation,
                () -> object.click(action));
    }

    /** A ground item has no outline of its own: its tile's polygon is where the game hit-tests it. */
    static boolean groundItem(Rs2TileItemModel item, String action) {
        return groundItem(item, action, true);
    }

    /** When {@code allowRightClick} is false, only left-clicks if the item is already on top of its pile. */
    static boolean groundItem(Rs2TileItemModel item, String action, boolean allowRightClick) {
        LocalPoint lp = item.getLocalLocation();
        int x = lp == null ? -1 : lp.getSceneX(), y = lp == null ? -1 : lp.getSceneY();
        return click(Kind.ITEM, () -> Rs2Camera.getCanvasTilePoly(item.getLocalLocation()).orElse(null), () -> false, action,
                item.getId(), x, y, item::getWorldLocation, () -> item.click(action), allowRightClick);
    }

    /** A multi-tile object's menu params are its south-west scene tile, not its centre. */
    static int sceneCoord(int centreScene, int size) {
        return size > 1 ? centreScene - size / 2 : centreScene;
    }

    /** The entry is for the wanted scene tile; a want of -1 (NPCs) matches any. */
    static boolean onTile(int entryP0, int entryP1, int wantX, int wantY) {
        return wantX < 0 || (entryP0 == wantX && entryP1 == wantY);
    }

    /** The cursor rests on this target, whatever the left click does: its id (a pile: its tile) under an entry of its kind. Pure. */
    static boolean cursorOn(Kind kind, String entryType, int entryId, int p0, int p1, int id, int wantX, int wantY) {
        if (entryType == null) return false;
        switch (kind) {
            case NPC: return entryType.startsWith("NPC_") && entryId == id;
            case OBJECT: return entryType.startsWith("GAME_OBJECT_") && entryId == id && onTile(p0, p1, wantX, wantY);
            default: return entryType.startsWith("GROUND_ITEM_") && onTile(p0, p1, wantX, wantY);
        }
    }

    private static Shape hull(Rs2NpcModel npc) {
        return Microbot.getClientThread().runOnClientThreadOptional(npc::getConvexHull).orElse(null);
    }

    private static boolean click(Kind kind, Supplier<? extends Shape> shape, BooleanSupplier moving, String action, int id,
                                 int wantX, int wantY, Supplier<WorldPoint> at, BooleanSupplier fallback) {
        return click(kind, shape, moving, action, id, wantX, wantY, at, fallback, true);
    }

    private static boolean click(Kind kind, Supplier<? extends Shape> shape, BooleanSupplier moving, String action, int id,
                                 int wantX, int wantY, Supplier<WorldPoint> at, BooleanSupplier fallback, boolean allowRightClick) {
        closeMenu();
        // Already resting on it: press (or open its menu) where it is. Aiming again was a visible shuffle before every such click.
        NewMenuEntry resting = topMenuEntry();
        if (does(resting, action, id, wantX, wantY)) return press(resting);
        if (underCursor(kind, id, wantX, wantY)) {
            if (!allowRightClick) return false;
            if (chooseFromMenu(action, id, wantX, wantY)) return true;
        }
        boolean turned = false;
        int maxAttempts = allowRightClick ? ATTEMPTS : 1;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            // Only lead on the first trip; a correction aims straight at where the target actually is now.
            boolean leadNow = attempt == 0 && moving.getAsBoolean();
            java.awt.Point aim = aim(shape, leadNow);
            if (aim == null && !turned) {
                // Off screen or covered: one eased turn, not the client's fast one.
                turned = true;
                faceGently(at.get());
                aim = aim(shape, leadNow);
            }
            if (aim == null) {
                log.debug("{}: no clear point on it", action);
                return false;
            }
            long start = System.currentTimeMillis();
            // The natural mouse walks the cursor there; getMouse().move() is the single step it is built from.
            Microbot.getNaturalMouse().moveTo(aim.x, aim.y);
            long took = System.currentTimeMillis() - start;
            if (took >= MOVE_SAMPLE_MIN_MS && took <= MOVE_SAMPLE_MAX_MS) travelMs = (travelMs * 3 + took) / 4;
            Global.sleep(Rs2Random.between(50, 85));
            long begin = System.currentTimeMillis();
            long dwellMs = Rs2Random.between(HUMAN_DWELL_MIN_MS, HUMAN_DWELL_MAX_MS);
            long until = begin + Rs2Random.between(300, 440);
            NewMenuEntry top = topMenuEntry();
            boolean below = false;   // the target is under the cursor but not the top entry (Attack under Walk here)
            while (!does(top, action, id, wantX, wantY) && !below && System.currentTimeMillis() < until) {
                Global.sleep(Rs2Random.between(10, 16));   // under a client frame
                top = topMenuEntry();
                below = System.currentTimeMillis() - begin >= dwellMs && underCursor(kind, id, wantX, wantY);
            }
            if (does(top, action, id, wantX, wantY)) return press(top);
            // On the target but the option is not the left click (Bait, Claim, Light, a pile's other item, a lower Attack): the right-click menu
            if (below || underCursor(kind, id, wantX, wantY)) {
                if (!allowRightClick) return false;
                if (chooseFromMenu(action, id, wantX, wantY)) return true;
            }
            log.debug("{}: the cursor was not on it ({}), aiming again", action, top == null ? "nothing" : top.getOption());
        }
        if (!allowRightClick) return false;
        log.debug("{}: could not get it under the cursor, using the client's click", action);
        return fallback.getAsBoolean();
    }

    /** One eased turn towards a tile so its outline comes on screen (Anvil Smither's faceGently). */
    private static void faceGently(WorldPoint target) {
        if (target == null) return;
        int degrees = Rs2Camera.angleToTile(target);   // 0 = east, counter-clockwise
        int yaw = (int) Math.round(((degrees - 90 + 360) % 360) * 2048 / 360.0);   // camera: 0 = north, 512 = west
        Rs2Camera.setYaw((((yaw + Rs2Random.between(-80, 80)) % 2048) + 2048) % 2048);
        Global.sleep(Rs2Random.between(200, 340));
    }

    /** A point inside the target now, led ahead of it when it is moving, kept to the clear scene view. Null when none. */
    private static java.awt.Point aim(Supplier<? extends Shape> shape, boolean moving) {
        Area clear = clearView();
        Shape s = within(shape.get(), clear);
        if (s == null) return null;
        if (!moving) return pointInside(s);
        Rectangle before = s.getBounds();
        long t0 = System.currentTimeMillis();
        Global.sleep(Rs2Random.between(60, 90));   // over a few frames: two quantise to a pixel
        Shape now = within(shape.get(), clear);
        if (now == null) return null;
        long dt = System.currentTimeMillis() - t0;
        java.awt.Point in = pointInside(now);
        if (in == null) return null;
        Rectangle after = now.getBounds();
        java.awt.Point led = lead(in, centre(before), centre(after), dt, travelMs + PRESS_LEAD_MS);
        int maxLead = Math.min(MAX_LEAD_PX, Math.max(4, Math.min(after.width, after.height) / 2));
        int dx = led.x - in.x, dy = led.y - in.y;
        double dist = Math.hypot(dx, dy);
        if (dist > maxLead) {
            double scale = maxLead / dist;
            led = new java.awt.Point(in.x + (int) Math.round(dx * scale), in.y + (int) Math.round(dy * scale));
        }
        return clear.contains(led) ? led : in;
    }

    /** The scene view with every open panel, the chat box and the minimap taken out; all the clear strips, not just the biggest. */
    private static Area clearView() {
        Rectangle view = Rs2UiHelper.sceneViewportBounds();
        Area clear = new Area(view == null ? new Rectangle() : view);
        for (Rectangle r : Rs2UiHelper.visibleSceneOverlayBounds()) clear.subtract(new Area(r));
        return clear;
    }

    /** The part of the outline inside the clear view, or null when nothing is left. */
    static Shape within(Shape outline, Shape clear) {
        if (outline == null || clear == null || clear.getBounds().isEmpty()) return null;
        Area part = new Area(outline);
        part.intersect(new Area(clear));
        return part.isEmpty() ? null : part;
    }

    private static java.awt.Point centre(Rectangle r) {
        return new java.awt.Point((int) Math.round(r.getCenterX()), (int) Math.round(r.getCenterY()));
    }

    private static boolean press(NewMenuEntry entry) {
        java.awt.Point at = Microbot.getMouse().getMousePosition();
        Microbot.getMouse().click(new Point(at.x, at.y), entry);
        return true;
    }

    // ---- Right-click options -----------------------------------------------------------------------

    /** The menu's header ("Choose Option") and row heights, in pixels. */
    static final int MENU_HEADER_PX = 19;
    static final int MENU_ROW_PX = 15;

    /** The row of a menu entry, entries listed bottom-up as the client keeps them; trimmed to its middle. Pure. */
    static Rectangle menuRow(int menuX, int menuY, int menuWidth, int entryCount, int entryIndex) {
        int row = entryCount - 1 - entryIndex;
        return new Rectangle(menuX + 6, menuY + MENU_HEADER_PX + row * MENU_ROW_PX + 4,
                Math.max(1, Math.min(menuWidth - 12, 60)), MENU_ROW_PX - 8);
    }

    /**
     * Right-click where the cursor rests on the target, wait for the menu, carry the natural mouse onto the wanted row
     * and click it. When the row is not there, the cursor leaves the menu and it closes.
     */
    private static boolean chooseFromMenu(String action, int id, int wantX, int wantY) {
        java.awt.Point at = Microbot.getMouse().getMousePosition();
        Global.sleep(Rs2Random.between(40, 120));
        Microbot.getMouse().click(new Point(at.x, at.y), true);
        if (!Global.sleepUntil(HumanClick::menuOpen, 800)) return false;
        Rectangle row = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Menu m = Microbot.getClient().getMenu();
            MenuEntry[] entries = m.getMenuEntries();
            for (int i = entries.length - 1; i >= 0; i--) {
                MenuEntry e = entries[i];
                if (e.getOption() != null && leftClickDoes(e.getOption(), e.getIdentifier(), action, id)
                        && onTile(e.getParam0(), e.getParam1(), wantX, wantY)) {
                    return menuRow(m.getMenuX(), m.getMenuY(), m.getMenuWidth(), entries.length, i);
                }
            }
            return null;
        }).orElse(null);
        if (row == null) {
            log.debug("{}: not in the right-click menu", action);
            closeMenu();
            return false;
        }
        Global.sleep(Rs2Random.between(150, 380));   // reading the menu
        java.awt.Point aim = pointInside(row);
        if (aim == null) {
            closeMenu();
            return false;
        }
        Microbot.getNaturalMouse().moveTo(aim.x, aim.y);
        if (!menuOpen()) return false;   // the trip strayed off the menu and it closed
        Global.sleep(Rs2Random.between(40, 110));
        Microbot.getMouse().click(new Point(aim.x, aim.y), false);
        return true;
    }

    private static boolean menuOpen() {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getClient().isMenuOpen()).orElse(false);
    }

    /** What a left click would do right now. A copy: the client reuses its entry objects. */
    private static NewMenuEntry topMenuEntry() {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            MenuEntry[] entries = Microbot.getClient().getMenu().getMenuEntries();
            if (entries.length == 0) return null;
            MenuEntry e = entries[entries.length - 1];
            return new NewMenuEntry(e.getOption(), e.getParam0(), e.getParam1(), e.getType().getId(),
                    e.getIdentifier(), e.getItemId(), e.getTarget()).worldViewId(e.getWorldViewId());
        }).orElse(null);
    }

    private static boolean does(NewMenuEntry top, String action, int id, int wantX, int wantY) {
        return top != null && leftClickDoes(top.getOption(), top.getIdentifier(), action, id)
                && onTile(top.getParam0(), top.getParam1(), wantX, wantY);
    }

    /** The target is under the cursor anywhere in the menu, not just on top. */
    private static boolean underCursor(Kind kind, int id, int wantX, int wantY) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            for (MenuEntry e : Microbot.getClient().getMenu().getMenuEntries()) {
                if (e.getType() != null && cursorOn(kind, e.getType().name(), e.getIdentifier(), e.getParam0(), e.getParam1(), id, wantX, wantY)) return true;
            }
            return false;
        }).orElse(false);
    }

    /** A point just outside the menu, inside the canvas: right, left, below, then above. Null when the menu fills the canvas. Pure. */
    static java.awt.Point outsideMenu(Rectangle menu, Rectangle canvas) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int gap = 12 + rnd.nextInt(20);
        int y = menu.y + rnd.nextInt(Math.max(1, menu.height)), x = menu.x + rnd.nextInt(Math.max(1, menu.width));
        java.awt.Point[] candidates = {new java.awt.Point(menu.x + menu.width + gap, y), new java.awt.Point(menu.x - gap, y),
                new java.awt.Point(x, menu.y + menu.height + gap), new java.awt.Point(x, menu.y - gap)};
        for (java.awt.Point p : candidates) {
            if (canvas.contains(p) && !menu.contains(p)) return p;
        }
        return null;
    }

    /** Leave an open menu by moving the cursor clear of it, and wait for it to close. */
    private static void closeMenu() {
        if (!menuOpen()) return;
        java.awt.Point out = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Menu m = Microbot.getClient().getMenu();
            return outsideMenu(new Rectangle(m.getMenuX(), m.getMenuY(), m.getMenuWidth(), m.getMenuHeight()),
                    new Rectangle(0, 0, Microbot.getClient().getCanvasWidth(), Microbot.getClient().getCanvasHeight()));
        }).orElse(null);
        if (out == null) return;
        Microbot.getNaturalMouse().moveTo(out.x, out.y);
        Global.sleepUntil(() -> !menuOpen(), 800);
    }

    /** id -1 = any target with that action. Tags in the option are ignored. */
    static boolean leftClickDoes(String topOption, int topId, String action, int id) {
        if (topOption == null || action == null) return false;
        return strip(topOption).equalsIgnoreCase(strip(action)) && (id == -1 || topId == id);
    }

    private static String strip(String s) {
        return s.replaceAll("<[^>]*>", "").trim();
    }

    /**
     * Where the cursor lands on a target: scattered about its middle the way a hand does, a sixth of its size either way.
     * A point on a thin edge reads "Walk here"; the caller aims again.
     */
    static java.awt.Point pointInside(Shape outline) {
        Rectangle r = outline.getBounds();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int i = 0; i < 40; i++) {
            int x = (int) Math.round(r.getCenterX() + rnd.nextGaussian() * r.width / 8.0);
            int y = (int) Math.round(r.getCenterY() + rnd.nextGaussian() * r.height / 8.0);
            if (outline.contains(x, y)) return new java.awt.Point(x, y);
        }
        return null;
    }

    /** Where a target that slid from {@code before} to {@code after} in dtMs will be when the cursor arrives. A jump faster than any walk is not led. */
    static java.awt.Point lead(java.awt.Point aim, java.awt.Point before, java.awt.Point after, long dtMs, long travelMs) {
        if (dtMs <= 0) return aim;
        double vx = (after.x - before.x) / (double) dtMs, vy = (after.y - before.y) / (double) dtMs;
        if (Math.hypot(vx, vy) > MAX_SCROLL_PX_PER_MS) return aim;
        return new java.awt.Point(aim.x + (int) Math.round(vx * travelMs), aim.y + (int) Math.round(vy * travelMs));
    }
}
