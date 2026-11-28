package net.runelite.client.plugins.microbot.mmcaves.enums;

import net.runelite.api.coords.WorldPoint;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Numbered holes in Kruk's Dungeon. Hole 2's path is recorded for one character only. */
public enum DungeonRoute {
    HOLE_1("Hole 1 (unmapped)", -1, Collections.emptyList()),
    HOLE_2("Hole 2 - middle route", 28772, Arrays.asList(
            tile(2509, 9173), // Jungle Grass arrival
            tile(2507, 9160),
            tile(2505, 9150),
            tile(2505, 9144),
            tile(2514, 9144),
            tile(2514, 9146),
            tile(2511, 9146),
            tile(2511, 9148),
            tile(2518, 9148),
            tile(2519, 9151), // Landing north of the second pressure pad
            tile(2524, 9155),
            tile(2527, 9160),
            tile(2534, 9165),
            tile(2539, 9165),
            tile(2547, 9163),
            tile(2549, 9154),
            tile(2554, 9152),
            tile(2558, 9152),
            tile(2567, 9156),
            tile(2574, 9166), // Landing beyond the final pressure pad
            tile(2572, 9168) // Look-in / Enter hole
    )),
    HOLE_3("Hole 3 (unmapped)", -1, Collections.emptyList()),
    HOLE_4("Hole 4 (unmapped)", -1, Collections.emptyList()),
    HOLE_5("Hole 5 (unmapped)", -1, Collections.emptyList());

    private static final int SHORT_CROSSING_MS = 7000;
    private static final int LONG_CROSSING_MS = 15000;

    private final String label;
    private final int holeId;
    private final List<WorldPoint> waypoints;

    DungeonRoute(String label, int holeId, List<WorldPoint> waypoints) {
        this.label = label;
        this.holeId = holeId;
        this.waypoints = Collections.unmodifiableList(waypoints);
    }

    public boolean isMapped() { return holeId > 0 && !waypoints.isEmpty(); }
    public int holeId() { return holeId; }
    public List<WorldPoint> waypoints() { return waypoints; }
    public WorldPoint checkTile() { return waypoints.get(waypoints.size() - 1); }

    /** Recorded obstacles keyed by their landing waypoint, not by a nearby tile. */
    public WorldPoint pressurePadForWaypoint(int index) {
        if (this != HOLE_2 || index < 0 || index >= waypoints.size()) return null;
        WorldPoint landing = waypoints.get(index);
        if (landing.equals(tile(2518, 9148))) return tile(2517, 9148);
        if (landing.equals(tile(2519, 9151))) return tile(2519, 9150);
        if (landing.equals(tile(2574, 9166))) return tile(2574, 9165);
        return null;
    }

    public WorldPoint squeezeHoleForWaypoint(int index) {
        if (this != HOLE_2 || index < 0 || index >= waypoints.size()) return null;
        WorldPoint landing = waypoints.get(index);
        if (landing.equals(tile(2524, 9155))) return tile(2521, 9155);
        if (landing.equals(tile(2558, 9152))) return tile(2555, 9152);
        return null;
    }

    public Obstacle obstacleForWaypoint(int index) {
        WorldPoint padTile = pressurePadForWaypoint(index);
        if (padTile != null) {
            return new Obstacle(28758, "Pass", "pressure pad", "pass", "passing", padTile, 0, SHORT_CROSSING_MS);
        }
        WorldPoint holeTile = squeezeHoleForWaypoint(index);
        if (holeTile != null) {
            return new Obstacle(28764, "Squeeze-through", "hole", "squeeze through", "squeezing through",
                    holeTile, 0, SHORT_CROSSING_MS);
        }
        if (isGapWaypoint(index)) {
            return new Obstacle(28766, "Jump-across", "gap", "jump across", "jumping across",
                    tile(2527, 9160), 3, SHORT_CROSSING_MS);
        }
        if (isLanding(index, tile(2539, 9165))) {
            return new Obstacle(28754, "Swing", "vine", "swing on", "swinging on",
                    tile(2536, 9165), 5, SHORT_CROSSING_MS);
        }
        if (isLanding(index, tile(2549, 9154))) {
            return new Obstacle(28755, "Walk on", "vine", "walk across", "walking across",
                    tile(2549, 9158), 5, LONG_CROSSING_MS);
        }
        if (isLanding(index, tile(2567, 9156))) {
            return new Obstacle(28763, "Walk-on", "log", "walk across", "walking across",
                    tile(2563, 9156), 5, LONG_CROSSING_MS);
        }
        return null;
    }

    public boolean isObstacleWaypoint(int index) {
        return obstacleForWaypoint(index) != null;
    }

    private boolean isGapWaypoint(int index) {
        return isLanding(index, tile(2527, 9160));
    }

    public boolean hasLanded(int index, WorldPoint location) {
        if (index < 0 || index >= waypoints.size() || location == null) return false;
        WorldPoint landing = waypoints.get(index);
        if (isGapWaypoint(index)) {
            return location.getPlane() == landing.getPlane() && location.getY() == landing.getY()
                    && Math.abs(location.getX() - landing.getX()) <= 2;
        }
        return landing.equals(location);
    }

    private boolean isLanding(int index, WorldPoint landing) {
        return this == HOLE_2 && index >= 0 && index < waypoints.size() && waypoints.get(index).equals(landing);
    }

    @Override
    public String toString() { return label; }

    private static WorldPoint tile(int x, int y) { return new WorldPoint(x, y, 1); }

    public static final class Obstacle {
        public final int objectId;
        public final String action;
        public final String name;
        public final String verb;
        public final String crossing;
        public final WorldPoint objectTile;
        public final int objectRange;
        public final int landingTimeoutMs;

        Obstacle(int objectId, String action, String name, String verb, String crossing,
                 WorldPoint objectTile, int objectRange, int landingTimeoutMs) {
            this.objectId = objectId;
            this.action = action;
            this.name = name;
            this.verb = verb;
            this.crossing = crossing;
            this.objectTile = objectTile;
            this.objectRange = objectRange;
            this.landingTimeoutMs = landingTimeoutMs;
        }

        public String nextAction() {
            return Character.toUpperCase(verb.charAt(0)) + verb.substring(1) + " " + name;
        }
    }
}
