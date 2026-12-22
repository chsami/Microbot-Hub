package net.runelite.client.plugins.microbot.herbihunter;

import java.awt.Rectangle;
import java.util.Optional;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.EnumID;
import net.runelite.api.MenuAction;
import net.runelite.api.ScriptID;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;

import static net.runelite.client.plugins.microbot.util.Global.sleepUntil;
import static net.runelite.client.plugins.microbot.util.Global.sleepUntilNotNull;

/**
 * The Herblore potion store inside the bank (Mastering Mixology unlock). Reads come from the client's own scripts, the
 * same ones RuneLite's bank tags plugin uses; every press goes through {@link UiHover}.
 */
@Slf4j
final class PotionStorage
{
    private static final int STORAGE_TAB = 15;
    private static final int CHILDREN_PER_POTION = 5; // withdraw row, then the dose picker, then three display children
    private static final int WAIT_MS = 3000;

    private final UiHover ui;

    PotionStorage(UiHover ui)
    {
        this.ui = ui;
    }

    /** Where a potion family sits: the enum that lists its four dose items, and its position in the store. */
    private static final class Family
    {
        final int enumId;
        final int index;

        Family(int enumId, int index)
        {
            this.enumId = enumId;
            this.index = index;
        }
    }

    /** Doses held in the store for the family of this item: 0 when locked or not stored, -1 when it cannot be read. */
    int storedDoses(int anyDoseItemId)
    {
        return onClient(c -> {
            if (c.getVarbitValue(VarbitID.MM_POTION_STORAGE_UNLOCKED) == 0) return 0;
            Family f = family(c, anyDoseItemId);
            if (f == null) return c.getEnum(EnumID.POTIONSTORE_POTIONS) == null ? -1 : 0;
            return scriptInt(c, ScriptID.POTIONSTORE_DOSES, f.enumId);
        }).orElse(-1);
    }

    /**
     * Takes up to {@code wanted} full potions out (a last part-potion if that is all there is). True when the inventory
     * gained them. The view is left as it ended: the caller puts the regular bank back with {@link #showRegularBank()}.
     */
    boolean withdraw(int[] doseIdsLowestFirst, int wanted)
    {
        if (doseIdsLowestFirst.length != 4 || wanted <= 0) return false;
        int stored = storedDoses(doseIdsLowestFirst[0]);
        if (stored <= 0) return false;
        int doses = Math.min(4, stored);
        int potions = doses == 4 ? Math.min(wanted, stored / 4) : 1;
        int itemId = doseIdsLowestFirst[doses - 1];
        Family f = onClient(c -> family(c, itemId)).orElse(null);
        if (f == null || !show(true)) return false;
        boolean ok = selectDoses(f, doses);
        int remaining = potions;
        while (ok && remaining > 0)
        {
            int take = remaining >= 10 ? 10 : remaining >= 5 ? 5 : 1;
            int before = Rs2Inventory.itemQuantity(itemId);
            if (!pressRow(f, 0, "Withdraw-" + take, itemId, true)
                    || !sleepUntil(() -> Rs2Inventory.itemQuantity(itemId) - before >= take, WAIT_MS))
            {
                log.warn("Potion Storage: Withdraw-{} of item {} did not land", take, itemId);
                ok = false;
            }
            remaining -= take;
        }
        // The full potions are out and the request has room: the last part-bottle (1-3 doses) too.
        int partial = stored % 4;
        if (ok && doses == 4 && wanted > potions && partial > 0) {
            int partialItem = doseIdsLowestFirst[partial - 1];
            int before = Rs2Inventory.itemQuantity(partialItem);
            ok = selectDoses(f, partial) && pressRow(f, 0, "Withdraw-1", partialItem, true)
                    && sleepUntil(() -> Rs2Inventory.itemQuantity(partialItem) > before, WAIT_MS);
        }
        return ok;
    }

    boolean storageShown()
    {
        return onClient(c -> bankVisible(c) && isOpen(c)).orElse(false);
    }

    boolean showRegularBank()
    {
        return show(false);
    }

    private boolean selectDoses(Family f, int doses)
    {
        if (selected(f) == doses) return true;
        if (!pressRow(f, 1, doses + " Dose", -1, false)) return false;
        return sleepUntil(() -> selected(f) == doses, WAIT_MS);
    }

    private int selected(Family f)
    {
        return onClient(c -> scriptInt(c, ScriptID.POTIONSTORE_WITHDRAW_DOSES, f.enumId)).orElse(-1);
    }

    /** Presses one action of a potion's row child (0 = withdraw row, 1 = dose picker), scrolling it into view first. */
    private boolean pressRow(Family f, int which, String option, int itemId, boolean withItem)
    {
        Object[] found = sleepUntilNotNull(() -> onClient(c -> rowAction(c, f, which, option)).orElse(null), WAIT_MS);
        if (found == null) return false;
        NewMenuEntry entry = (NewMenuEntry) found[0];
        Rectangle box = (Rectangle) found[1];
        if (withItem) entry.itemId(itemId);
        // After the reaction pause the same row, action and place, or no press.
        return ui.click(entry, box, null, () -> {
            Object[] again = onClient(c -> rowAction(c, f, which, option)).orElse(null);
            return again != null && box.equals(again[1]) && ((NewMenuEntry) again[0]).getParam0() == entry.getParam0()
                    && ((NewMenuEntry) again[0]).getIdentifier() == entry.getIdentifier();
        });
    }

    /** {entry, bounds} once the child is fully inside the list; scrolls toward it and returns null until then. */
    private static Object[] rowAction(Client c, Family f, int which, String option)
    {
        if (!bankVisible(c) || !isOpen(c)) return null;
        Widget items = c.getWidget(InterfaceID.Bankmain.POTIONSTORE_ITEMS);
        if (!visible(items)) return null;
        Widget[] kids = items.getChildren() != null ? items.getChildren() : items.getDynamicChildren();
        int idx = f.index * CHILDREN_PER_POTION + which;
        if (kids == null || idx >= kids.length || kids[idx] == null) return null;
        Widget child = kids[idx];
        String[] actions = child.getActions();
        int op = 0;
        for (int i = 0; actions != null && i < actions.length; i++)
        {
            if (actions[i] != null && option.equalsIgnoreCase(actions[i].trim()))
            {
                op = i + 1;
                break;
            }
        }
        if (op == 0) return null;
        Rectangle view = items.getBounds();
        Rectangle box = child.getBounds();
        if (view == null || box == null) return null;
        if (!view.contains(box))
        {
            int maxScroll = Math.max(0, items.getScrollHeight() - view.height);
            int to = Math.max(0, Math.min(maxScroll, child.getRelativeY() - (view.height - child.getHeight()) / 2));
            items.setScrollY(to);
            c.runScript(ScriptID.UPDATE_SCROLLBAR, InterfaceID.Bankmain.POTIONSTORE_SCROLLBAR,
                    InterfaceID.Bankmain.POTIONSTORE_ITEMS, to);
            return null; // bounds are only fresh on the next frame
        }
        NewMenuEntry entry = new NewMenuEntry()
                .option(actions[op - 1].trim())
                .target(child.getName() == null ? "" : child.getName())
                .identifier(op)
                .type(op >= 6 ? MenuAction.CC_OP_LOW_PRIORITY : MenuAction.CC_OP)
                .param0(idx)
                .param1(items.getId())
                .itemId(-1);
        return new Object[]{entry, box};
    }

    /** Shows the potion store (true) or the regular bank (false). */
    private boolean show(boolean storage)
    {
        if (onClient(c -> bankVisible(c) && isOpen(c) == storage).orElse(false)) return true;
        if (storage) expandSideTab();
        Object[] button = onClient(c -> {
            Widget b = c.getWidget(InterfaceID.Bankmain.POTIONSTORE_BUTTON);
            if (!bankVisible(c) || !visible(b)) return null;
            NewMenuEntry e = new NewMenuEntry().option("Potion store").target("").identifier(1).type(MenuAction.CC_OP)
                    .param0(-1).param1(b.getId()).itemId(-1);
            return new Object[]{e, b.getBounds()};
        }).orElse(null);
        if (button == null) return false;
        Rectangle buttonBox = (Rectangle) button[1];
        // After the pause: the same button, and the view still not the one wanted.
        if (!ui.click((NewMenuEntry) button[0], buttonBox, null, () -> buttonBox.equals(onClient(c -> {
            Widget b = c.getWidget(InterfaceID.Bankmain.POTIONSTORE_BUTTON);
            return visible(b) ? b.getBounds() : null;
        }).orElse(null)) && !onClient(c -> bankVisible(c) && isOpen(c) == storage).orElse(false))) return false;
        return sleepUntil(() -> onClient(c -> bankVisible(c) && isOpen(c) == storage).orElse(false), WAIT_MS);
    }

    /** The storage button hides while the bank's side tab is collapsed: pull it out first, with a hovered press. */
    private void expandSideTab()
    {
        if (onClient(c -> visible(c.getWidget(InterfaceID.Bankmain.POTIONSTORE_BUTTON))).orElse(false)) return;
        Object[] out = onClient(c -> {
            Widget w = c.getWidget(InterfaceID.Bankmain.POPUP_BUTTON_OUT);
            if (!bankVisible(c) || !visible(w)) return null;
            NewMenuEntry e = new NewMenuEntry().option("").target("").identifier(1).type(MenuAction.CC_OP)
                    .param0(-1).param1(w.getId()).itemId(-1);
            return new Object[]{e, w.getBounds()};
        }).orElse(null);
        if (out == null) return;
        Rectangle box = (Rectangle) out[1];
        if (ui.click((NewMenuEntry) out[0], box, null, () -> box.equals(onClient(c -> {
            Widget w = c.getWidget(InterfaceID.Bankmain.POPUP_BUTTON_OUT);
            return visible(w) ? w.getBounds() : null;
        }).orElse(null)))) {
            sleepUntil(() -> onClient(c -> visible(c.getWidget(InterfaceID.Bankmain.POTIONSTORE_BUTTON))).orElse(false), WAIT_MS);
        }
    }

    private static Family family(Client c, int itemId)
    {
        int index = 0;
        for (int group : new int[]{EnumID.POTIONSTORE_POTIONS, EnumID.POTIONSTORE_UNFINISHED_POTIONS})
        {
            EnumComposition list = c.getEnum(group);
            if (list == null || list.getIntVals() == null) return null;
            for (int enumId : list.getIntVals())
            {
                EnumComposition doses = c.getEnum(enumId);
                for (int d = 1; doses != null && d <= 4; d++)
                {
                    if (doses.getIntValue(d) == itemId) return new Family(enumId, index);
                }
                index++; // every entry takes its place in the store, stocked or not
            }
        }
        return null;
    }

    private static boolean bankVisible(Client c)
    {
        return visible(c.getWidget(InterfaceID.Bankmain.UNIVERSE));
    }

    private static boolean isOpen(Client c)
    {
        return c.getVarbitValue(VarbitID.BANK_CURRENTTAB) == STORAGE_TAB
                || visible(c.getWidget(InterfaceID.Bankmain.POTIONSTORE_CONTAINER));
    }

    private static boolean visible(Widget w)
    {
        return w != null && !w.isHidden();
    }

    private static int scriptInt(Client c, int script, int arg)
    {
        c.runScript(script, arg);
        int[] stack = c.getIntStack();
        return stack == null || stack.length == 0 ? -1 : Math.max(0, stack[0]);
    }

    private static <T> Optional<T> onClient(Function<Client, T> read)
    {
        Client c = Microbot.getClient();
        return c == null ? Optional.empty() : Microbot.getClientThread().runOnClientThreadOptional(() -> read.apply(c));
    }
}
