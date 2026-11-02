package net.runelite.client.plugins.microbot.arceuuslibrary;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.arceuuslibrary.KourendLibraryBridge.Solved;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class EmptyBookcases
{
    static final String NOTHING_FOUND = "You don't find anything useful here.";
    static final String LAYOUT_SHIFTED = "You hear the shifting of books due to a mysterious force...or are you just hearing things?";

    private final Set<WorldPoint> empty = ConcurrentHashMap.newKeySet();
    private volatile WorldPoint lastSearched;
    private volatile Solved lastSolverState;

    void searching(WorldPoint loc)
    {
        lastSearched = loc;
    }

    WorldPoint onGameMessage(String message)
    {
        if (message == null) return null;
        if (message.endsWith(LAYOUT_SHIFTED))
        {
            clear();
            return null;
        }
        WorldPoint loc = lastSearched;
        if (loc == null || !message.equals(NOTHING_FOUND)) return null;
        empty.add(loc);
        lastSearched = null;
        return loc;
    }

    void onSolverState(Solved state)
    {
        Solved previous = lastSolverState;
        lastSolverState = state;
        if (state == Solved.NO_DATA && previous != null && previous != Solved.NO_DATA) clear();
    }

    boolean contains(WorldPoint loc)
    {
        return loc != null && empty.contains(loc);
    }

    boolean isEmpty()
    {
        return empty.isEmpty();
    }

    void clear()
    {
        empty.clear();
        lastSearched = null;
    }
}
