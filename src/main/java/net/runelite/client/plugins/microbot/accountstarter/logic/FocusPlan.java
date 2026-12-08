package net.runelite.client.plugins.microbot.accountstarter.logic;

import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;

public final class FocusPlan {
    private FocusPlan() {
    }

    /** pathFocus is varbit 9324 (0 Combat, 1 Gatherer, 2047 none); the task varbits hold the task's focusIndex. */
    public static boolean needed(ApTask t, int pathFocus, int combatFocus, int gatherFocus) {
        // the focus window rows of the alternative paths are not mapped
        if (t.alternative()) return false;
        boolean combat = t.path() == ApPath.COMBAT;
        return pathFocus != (combat ? 0 : 1) || (combat ? combatFocus : gatherFocus) != t.focusIndex();
    }

    /** The task the game has in focus (it moves on to the path's next task by itself), null for none or an unmapped row. */
    public static ApTask focused(int pathFocus, int combatFocus, int gatherFocus) {
        if (pathFocus != 0 && pathFocus != 1) return null;
        ApPath path = pathFocus == 0 ? ApPath.COMBAT : ApPath.GATHERER;
        int index = pathFocus == 0 ? combatFocus : gatherFocus;
        for (ApTask t : ApTask.values()) {
            if (!t.alternative() && t.path() == path && t.focusIndex() == index) return t;
        }
        return null;
    }

    /** Dynamic child of 642:7 carrying "Show task: <name>": 11, 23, 35, ... one row per 12 children. */
    public static int rowIndex(ApTask t) {
        return 11 + 12 * (t.focusIndex() - 1);
    }

    public static String selectAction(ApPath p) {
        return p == ApPath.COMBAT ? "Select Combat path" : "Select Gatherer path";
    }
}
