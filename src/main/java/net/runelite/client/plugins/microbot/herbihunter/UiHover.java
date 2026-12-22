package net.runelite.client.plugins.microbot.herbihunter;

import java.awt.Rectangle;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.runelite.api.MenuEntry;
import net.runelite.api.Point;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;

/**
 * A click on an interface button: move into it, rest a reaction, see what the game offers there, then press once.
 * Never repeats itself; a false return means nothing was pressed.
 */
final class UiHover
{
    private final IntSupplier reactionMs;
    private final Supplier<MenuEntry> topEntry;

    UiHover(IntSupplier reactionMs, Supplier<MenuEntry> topEntry)
    {
        this.reactionMs = reactionMs;
        this.topEntry = topEntry;
    }

    /**
     * @param expectedTop the menu text the game must show under the cursor, or null where the click is not the
     *                    left-click default (the entry itself carries the intended action)
     */
    boolean click(NewMenuEntry entry, Rectangle bounds, String expectedTop)
    {
        return click(entry, bounds, expectedTop, () -> true);
    }

    /** As above, and presses only if {@code stillValid} holds after the reaction pause. */
    boolean click(NewMenuEntry entry, Rectangle bounds, String expectedTop, BooleanSupplier stillValid)
    {
        if (bounds == null || bounds.isEmpty() || !Rs2UiHelper.isRectangleWithinCanvas(bounds)) return false;
        Point p = Rs2UiHelper.getClickingPoint(bounds, true);
        Microbot.getNaturalMouse().moveTo(p.getX(), p.getY());
        Global.sleep(reactionMs.getAsInt());
        java.awt.Point at = Microbot.getMouse().getMousePosition();
        if (at == null || !bounds.contains(at)) return false;
        if (!stillValid.getAsBoolean()) return false;
        MenuEntry top = topEntry.get();
        if (!HerbiboarRules.optionMatches(expectedTop, top == null ? null : top.getOption())) return false;
        Microbot.getMouse().click(new Point(at.x, at.y), entry);
        return true;
    }
}
