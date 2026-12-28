package net.runelite.client.plugins.microbot.mmcaves;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.mmcaves.enums.DungeonRoute;
import net.runelite.client.plugins.microbot.mmcaves.enums.Mode;
import net.runelite.client.plugins.microbot.mmcaves.enums.LightSources;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class MmCavesDecisions {
    static final long ROUTE_PAUSE_MS = 3000;

    private MmCavesDecisions() {
    }

    static boolean hasLightSource(Predicate<String> inInventory, Predicate<String> equipped) {
        return Arrays.stream(LightSources.values())
                .map(LightSources::getItemName)
                .anyMatch(name -> inInventory.test(name) || equipped.test(name));
    }

    static String missingLightSourceMessage() {
        String accepted = Arrays.stream(LightSources.values())
                .map(LightSources::getItemName)
                .collect(Collectors.joining(", "));
        return "MM Caves stopped: no lit light source found. Carry or wear one of: " + accepted
                + ". Unlit torches and candles do not count, so light them first.";
    }

    static long progressTimeAfterPause(long lastProgressTime, long lastTickTime, long now) {
        long idle = now - lastTickTime;
        if (lastTickTime == 0 || idle <= ROUTE_PAUSE_MS) return lastProgressTime;
        return Math.min(now, lastProgressTime + idle);
    }

    static String routeStallMessage(DungeonRoute route, int index, int stallLimitMs) {
        String obstacle = route.obstacleNameForWaypoint(index);
        String tile = tileText(route.waypoints().get(index));
        String seconds = (stallLimitMs / 1000) + " seconds";
        String where = obstacle != null
                ? " for " + seconds + " at the " + obstacle + ". Trying to log out. Cross the " + obstacle
                        + " by hand, stand on tile " + tile + " on the far side, then start MM Caves again."
                : " for " + seconds + " on the way to tile " + tile + ". Trying to log out. Walk to tile "
                        + tile + " by hand, then start MM Caves again.";
        return "MM Caves stopped: stuck on " + route + where
                + " If it keeps happening, report it with this tile. [waypoint " + (index + 1) + "]";
    }

    static String leftRouteMessage(DungeonRoute route, int index) {
        String obstacle = route.obstacleNameForWaypoint(index);
        if (route.agilityObstacleForWaypoint(index) != null) {
            return "MM Caves stopped: you fell off the " + obstacle + " on " + route
                    + " into the pit below. Trying to log out. When you log back in, leave the pit by hand"
                    + " or teleport out, go back to the Jungle Grass entrance, then start MM Caves again.";
        }
        return "MM Caves stopped: you left the upper dungeon while crossing the " + obstacle + " on " + route
                + ". Trying to log out. When you log back in, go back to the Jungle Grass entrance,"
                + " then start MM Caves again.";
    }

    static String tileText(WorldPoint point) {
        return point.getX() + ", " + point.getY();
    }

    static boolean shouldHeal(double healthPercentage) {
        return healthPercentage <= 50;
    }

    static StackCounts countStack(List<WorldPoint> monkeyTiles, WorldPoint fightingTile, int nearbyRadius) {
        List<WorldPoint> nearby = new java.util.ArrayList<>();
        for (WorldPoint tile : monkeyTiles) {
            if (tile != null && tile.getPlane() == fightingTile.getPlane()
                    && tile.distanceTo(fightingTile) <= nearbyRadius) {
                nearby.add(tile);
            }
        }
        int bestStack = 0;
        for (WorldPoint center : nearby) {
            int inChinArea = 0;
            for (WorldPoint tile : nearby) {
                if (tile.distanceTo(center) <= 1) inChinArea++;
            }
            bestStack = Math.max(bestStack, inChinArea);
        }
        return new StackCounts(bestStack, nearby.size() - bestStack);
    }

    static final class StackCounts {
        final int stacked;
        final int outside;

        StackCounts(int stacked, int outside) {
            this.stacked = stacked;
            this.outside = outside;
        }

        boolean ready(int minimumStackSize, int maximumOutsideStack) {
            return stacked >= minimumStackSize && outside <= maximumOutsideStack;
        }
    }

    static boolean magicSuppliesMissing(boolean hasRequiredRunes, boolean onAncientSpellbook) {
        return !hasRequiredRunes || !onAncientSpellbook;
    }

    static boolean useDirectMagicCast(Mode mode, boolean autoCastEnabled) {
        return mode == Mode.MAGIC && !autoCastEnabled;
    }

    static int selectUncheckedWorld(IntSupplier worldSupplier, Set<Integer> checkedWorlds, int maxAttempts) {
        for (int attempts = 0; attempts < maxAttempts; attempts++) {
            int candidate = worldSupplier.getAsInt();
            if (candidate > 0 && !checkedWorlds.contains(candidate)) {
                return candidate;
            }
        }
        return -1;
    }
}
