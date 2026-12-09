package net.runelite.client.plugins.microbot.droelf;

import net.runelite.api.coords.WorldPoint;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DroElfRouteGuardTest
{
    private static final List<WorldPoint> ROUTE = List.of(
            new WorldPoint(3240, 6100, 0),
            new WorldPoint(3245, 6100, 0),
            new WorldPoint(3250, 6100, 0));

    @Test void nearestRouteIndexPicksClosestTile()
    {
        assertEquals(1, DroElfScript.nearestRouteIndex(ROUTE, new WorldPoint(3246, 6101, 0)));
        assertEquals(2, DroElfScript.nearestRouteIndex(ROUTE, new WorldPoint(3260, 6100, 0)));
    }

    @Test void nearestRouteIndexReturnsMinusOneWhenPlayerLocationIsNull()
    {
        assertEquals(-1, DroElfScript.nearestRouteIndex(ROUTE, null));
    }

    @Test void nearestRouteIndexReturnsMinusOneForEmptyRoute()
    {
        assertEquals(-1, DroElfScript.nearestRouteIndex(Collections.emptyList(), new WorldPoint(3240, 6100, 0)));
    }

    @Test void isWithinChecksRange()
    {
        assertTrue(DroElfScript.isWithin(new WorldPoint(3240, 6100, 0), new WorldPoint(3243, 6100, 0), 3));
        assertFalse(DroElfScript.isWithin(new WorldPoint(3240, 6100, 0), new WorldPoint(3244, 6100, 0), 3));
    }

    @Test void isWithinIsFalseWhenEitherPointIsNull()
    {
        assertFalse(DroElfScript.isWithin(null, new WorldPoint(3240, 6100, 0), 15));
        assertFalse(DroElfScript.isWithin(new WorldPoint(3240, 6100, 0), null, 15));
        assertFalse(DroElfScript.isWithin(null, null, 15));
    }
}
