package net.runelite.client.plugins.microbot.mmcaves;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.mmcaves.enums.DungeonRoute;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonRouteTest {
    @Test
    void squeezeHolesMatchRecordedTargetsAndExits() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertEquals(new WorldPoint(2521, 9155, 1), route.squeezeHoleForWaypoint(10));
        assertEquals(new WorldPoint(2524, 9155, 1), route.waypoints().get(10));
        assertEquals(new WorldPoint(2555, 9152, 1), route.squeezeHoleForWaypoint(17));
        assertEquals(new WorldPoint(2558, 9152, 1), route.waypoints().get(17));
        assertTrue(route.isObstacleWaypoint(10));
        assertTrue(route.isObstacleWaypoint(17));
        assertTrue(route.isObstacleWaypoint(19));
        assertFalse(route.isObstacleWaypoint(16));
    }

    @Test
    void agilityObstaclesAreAttachedToTheirRecordedLandingTiles() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertEquals(DungeonRoute.AgilityObstacle.GAP, route.agilityObstacleForWaypoint(11));
        assertEquals(new WorldPoint(2527, 9160, 1), route.waypoints().get(11));
        assertEquals(DungeonRoute.AgilityObstacle.ROPE_SWING, route.agilityObstacleForWaypoint(13));
        assertEquals(new WorldPoint(2539, 9165, 1), route.waypoints().get(13));
        assertEquals(DungeonRoute.AgilityObstacle.VINE, route.agilityObstacleForWaypoint(15));
        assertEquals(new WorldPoint(2549, 9154, 1), route.waypoints().get(15));
        assertEquals(DungeonRoute.AgilityObstacle.LOG_BALANCE, route.agilityObstacleForWaypoint(18));
        assertEquals(new WorldPoint(2567, 9156, 1), route.waypoints().get(18));
        assertEquals(28766, DungeonRoute.AgilityObstacle.GAP.objectId);
        assertEquals("Jump-across", DungeonRoute.AgilityObstacle.GAP.action);
        assertEquals(28754, DungeonRoute.AgilityObstacle.ROPE_SWING.objectId);
        assertEquals("Swing", DungeonRoute.AgilityObstacle.ROPE_SWING.action);
        for (int index : new int[]{11, 13, 15, 18}) {
            assertTrue(route.isObstacleWaypoint(index));
        }
        assertFalse(route.isObstacleWaypoint(12));
        assertFalse(route.isObstacleWaypoint(14));
        assertEquals(null, route.agilityObstacleForWaypoint(12));
    }

    @Test
    void obstaclesHaveReadableNames() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertEquals("Gap", route.obstacleNameForWaypoint(11));
        assertEquals("Rope swing", route.obstacleNameForWaypoint(13));
        assertEquals("Vine", route.obstacleNameForWaypoint(15));
        assertEquals("Log balance", route.obstacleNameForWaypoint(18));
        assertEquals("Pressure pad", route.obstacleNameForWaypoint(8));
        assertEquals("Squeeze hole", route.obstacleNameForWaypoint(10));
        assertEquals(null, route.obstacleNameForWaypoint(12));
    }

    @Test
    void stallLimitLeavesRoomForOneRetryOnEveryAgilityObstacle() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        int base = 15000;
        assertEquals(base, route.stallLimitMs(12, base));
        assertEquals(base, route.stallLimitMs(8, base));
        assertEquals(base, route.stallLimitMs(10, base));
        for (int index : new int[]{11, 13, 15, 18}) {
            int timeout = route.agilityObstacleForWaypoint(index).landingTimeoutMs;
            assertTrue(route.stallLimitMs(index, base) > 2 * timeout + 1800,
                    "Waypoint " + index + " stalls before a second crossing attempt can finish");
        }
    }

    @Test
    void routeHasNoWaypointsInsideBalanceObstacles() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertFalse(route.waypoints().contains(new WorldPoint(2549, 9159, 1)));
        assertFalse(route.waypoints().contains(new WorldPoint(2562, 9156, 1)));
    }

    @Test
    void gapLandingAcceptsEveryJumpColumnButNotTheTakeOffSide() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertTrue(route.hasLandedOn(11, new WorldPoint(2527, 9160, 1)));
        assertTrue(route.hasLandedOn(11, new WorldPoint(2525, 9160, 1)));
        assertFalse(route.hasLandedOn(11, new WorldPoint(2527, 9158, 1)));
        assertFalse(route.hasLandedOn(11, new WorldPoint(2525, 9158, 1)));
        assertFalse(route.hasLandedOn(11, new WorldPoint(2527, 9160, 0)));
        assertFalse(route.hasLandedOn(11, null));
    }

    @Test
    void otherObstaclesNeedTheExactLandingTile() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertTrue(route.hasLandedOn(13, new WorldPoint(2539, 9165, 1)));
        assertFalse(route.hasLandedOn(13, new WorldPoint(2534, 9165, 1)));
        assertFalse(route.hasLandedOn(13, new WorldPoint(2342, 9165, 1)));
        assertTrue(route.hasLandedOn(10, new WorldPoint(2524, 9155, 1)));
        assertFalse(route.hasLandedOn(10, new WorldPoint(2524, 9156, 1)));
    }

    @Test
    void pressurePadsAreAttachedToTheirRecordedLandingTiles() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertEquals(new WorldPoint(2517, 9148, 1), route.pressurePadForWaypoint(8));
        assertEquals(new WorldPoint(2518, 9148, 1), route.waypoints().get(8));
        assertEquals(new WorldPoint(2519, 9150, 1), route.pressurePadForWaypoint(9));
        assertEquals(new WorldPoint(2519, 9151, 1), route.waypoints().get(9));
        assertEquals(new WorldPoint(2574, 9165, 1), route.pressurePadForWaypoint(19));
        assertEquals(new WorldPoint(2574, 9166, 1), route.waypoints().get(19));
        assertEquals(null, route.pressurePadForWaypoint(7));
        assertEquals(null, route.pressurePadForWaypoint(10));
    }

    @Test
    void holeTwoMatchesRecordedEntranceAndCheckTile() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertTrue(route.isMapped());
        assertEquals(28772, route.holeId());
        assertEquals(new WorldPoint(2509, 9173, 1), route.waypoints().get(0));
        assertEquals(new WorldPoint(2572, 9168, 1), route.checkTile());
        assertTrue(route.waypoints().size() > 10);
        for (int i = 1; i < route.waypoints().size(); i++) {
            assertTrue(route.waypoints().get(i - 1).distanceTo(route.waypoints().get(i)) <= 13,
                    "Waypoint gap " + i + " exceeds the nearby-click range");
        }
    }

    @Test
    void otherHolesCannotNavigateWithoutRecordedPaths() {
        for (DungeonRoute route : DungeonRoute.values()) {
            if (route == DungeonRoute.HOLE_2) continue;
            assertFalse(route.isMapped());
            assertTrue(route.waypoints().isEmpty());
        }
    }
}
