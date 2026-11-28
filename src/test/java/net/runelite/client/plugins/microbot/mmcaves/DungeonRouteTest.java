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
    void agilityCrossingsAreObstaclesOnTheirRecordedLandingTiles() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertObstacle(route, 11, new WorldPoint(2527, 9160, 1), 28766, "Jump-across", "gap");
        assertObstacle(route, 13, new WorldPoint(2539, 9165, 1), 28754, "Swing", "vine");
        assertObstacle(route, 15, new WorldPoint(2549, 9154, 1), 28755, "Walk on", "vine");
        assertObstacle(route, 18, new WorldPoint(2567, 9156, 1), 28763, "Walk-on", "log");
        assertFalse(route.isObstacleWaypoint(12));
        assertFalse(route.isObstacleWaypoint(14));
        assertEquals(null, DungeonRoute.HOLE_1.obstacleForWaypoint(11));
    }

    @Test
    void nextActionReadsAsPlainWords() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertEquals("Pass pressure pad", route.obstacleForWaypoint(8).nextAction());
        assertEquals("Squeeze through hole", route.obstacleForWaypoint(10).nextAction());
        assertEquals("Jump across gap", route.obstacleForWaypoint(11).nextAction());
        assertEquals("Swing on vine", route.obstacleForWaypoint(13).nextAction());
        assertEquals("Walk across vine", route.obstacleForWaypoint(15).nextAction());
        assertEquals("Walk across log", route.obstacleForWaypoint(18).nextAction());
    }

    @Test
    void routeHasNoWaypointsOnTheVineOrLogItself() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertFalse(route.waypoints().contains(new WorldPoint(2549, 9159, 1)));
        assertFalse(route.waypoints().contains(new WorldPoint(2562, 9156, 1)));
        assertEquals(new WorldPoint(2547, 9163, 1), route.waypoints().get(14));
        assertEquals(new WorldPoint(2558, 9152, 1), route.waypoints().get(17));
    }

    @Test
    void longCrossingsWaitLongerThanTheRecordedWalk() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertTrue(route.obstacleForWaypoint(15).landingTimeoutMs > 11500);
        assertTrue(route.obstacleForWaypoint(18).landingTimeoutMs > 11500);
        assertEquals(0, route.obstacleForWaypoint(8).objectRange);
        assertEquals("pressure pad", route.obstacleForWaypoint(8).name);
        assertEquals("hole", route.obstacleForWaypoint(10).name);
    }

    @Test
    void obstacleSearchCoversTheRecordedCrossing() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertWithinSearch(route.obstacleForWaypoint(13), new WorldPoint(2534, 9165, 1), new WorldPoint(2539, 9165, 1));
        assertWithinSearch(route.obstacleForWaypoint(15), new WorldPoint(2549, 9161, 1), new WorldPoint(2549, 9154, 1));
        assertWithinSearch(route.obstacleForWaypoint(18), new WorldPoint(2560, 9156, 1), new WorldPoint(2567, 9156, 1));
    }

    private static void assertObstacle(DungeonRoute route, int index, WorldPoint landing,
                                       int objectId, String action, String name) {
        assertEquals(landing, route.waypoints().get(index));
        DungeonRoute.Obstacle obstacle = route.obstacleForWaypoint(index);
        assertTrue(route.isObstacleWaypoint(index));
        assertEquals(objectId, obstacle.objectId);
        assertEquals(action, obstacle.action);
        assertEquals(name, obstacle.name);
    }

    private static void assertWithinSearch(DungeonRoute.Obstacle obstacle, WorldPoint start, WorldPoint end) {
        assertTrue(obstacle.objectTile.distanceTo(start) <= obstacle.objectRange);
        assertTrue(obstacle.objectTile.distanceTo(end) <= obstacle.objectRange);
    }

    @Test
    void gapLandingAcceptsTheColumnTheJumpStartedFrom() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertTrue(route.hasLanded(11, new WorldPoint(2527, 9160, 1)));
        assertTrue(route.hasLanded(11, new WorldPoint(2525, 9160, 1)));
        assertFalse(route.hasLanded(11, new WorldPoint(2527, 9158, 1)));
        assertFalse(route.hasLanded(11, new WorldPoint(2525, 9158, 1)));
        assertFalse(route.hasLanded(11, new WorldPoint(2527, 9160, 0)));
        assertFalse(route.hasLanded(11, null));
    }

    @Test
    void otherObstaclesRequireTheExactLandingTile() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertTrue(route.hasLanded(13, new WorldPoint(2539, 9165, 1)));
        assertFalse(route.hasLanded(13, new WorldPoint(2534, 9165, 1)));
        assertFalse(route.hasLanded(13, new WorldPoint(2342, 9165, 1)));
        assertTrue(route.hasLanded(15, new WorldPoint(2549, 9154, 1)));
        assertFalse(route.hasLanded(15, new WorldPoint(2549, 9158, 1)));
        assertTrue(route.hasLanded(18, new WorldPoint(2567, 9156, 1)));
        assertFalse(route.hasLanded(18, new WorldPoint(2563, 9156, 1)));
        assertTrue(route.hasLanded(10, new WorldPoint(2524, 9155, 1)));
        assertFalse(route.hasLanded(10, new WorldPoint(2523, 9155, 1)));
        assertFalse(route.hasLanded(-1, new WorldPoint(2524, 9155, 1)));
        assertFalse(route.hasLanded(route.waypoints().size(), new WorldPoint(2572, 9168, 1)));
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
