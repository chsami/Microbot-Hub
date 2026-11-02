package net.runelite.client.plugins.microbot.arceuuslibrary;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.arceuuslibrary.KourendLibraryBridge.Solved;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class EmptyBookcases
{
    static final String NOTHING_FOUND_MESSAGE = "You don't find anything useful here.";

    private final Set<WorldPoint> locations = ConcurrentHashMap.newKeySet();

    boolean recordIfNothingFound(WorldPoint searched, String message)
    {
        if (searched == null || !NOTHING_FOUND_MESSAGE.equals(message)) return false;
        return locations.add(searched);
    }

    boolean contains(WorldPoint loc)
    {
        return loc != null && locations.contains(loc);
    }

    boolean isEmpty()
    {
        return locations.isEmpty();
    }

    void clear()
    {
        locations.clear();
    }

    void syncWithSolver(Solved state)
    {
        if (state != Solved.COMPLETE) locations.clear();
    }
}
