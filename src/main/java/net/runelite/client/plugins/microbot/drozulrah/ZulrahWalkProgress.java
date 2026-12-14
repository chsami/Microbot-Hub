package net.runelite.client.plugins.microbot.drozulrah;

import net.runelite.api.coords.LocalPoint;

final class ZulrahWalkProgress
{
    static final int ATTEMPTS_PER_METHOD = 3;

    private ZulrahRotation.Stand target;
    private LocalPoint origin;
    private int attempts;

    int record(ZulrahRotation.Stand stand, LocalPoint player)
    {
        if (stand != target || player == null || origin == null || !sameTile(origin, player))
        {
            target = stand;
            origin = player;
            attempts = 0;
        }
        return ++attempts;
    }

    boolean useMinimap()
    {
        return attempts > 0 && ((attempts - 1) / ATTEMPTS_PER_METHOD) % 2 == 1;
    }

    void reset()
    {
        target = null;
        origin = null;
        attempts = 0;
    }

    String describe()
    {
        return target == null ? "NONE" : target.name() + " attempt " + attempts;
    }

    private static boolean sameTile(LocalPoint a, LocalPoint b)
    {
        return a.getX() / 128 == b.getX() / 128 && a.getY() / 128 == b.getY() / 128;
    }
}
