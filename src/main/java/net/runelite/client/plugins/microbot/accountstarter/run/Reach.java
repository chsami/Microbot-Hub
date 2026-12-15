package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Set;
import java.util.function.IntBinaryOperator;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;

/** Not the client's isReachable(): Rs2Reachable floods from the target itself, so it says yes behind a fence. */
public final class Reach {
    private static final int TILES = 32;

    private static int tick = -1;
    private static WorldPoint from;
    private static Set<WorldPoint> tiles = Set.of();

    private Reach() {}

    static synchronized Set<WorldPoint> tiles() {
        WorldPoint me = Rs2Player.getWorldLocation();
        if (me == null) return Set.of();
        int now = Microbot.getClient().getTickCount();
        if (now != tick || !me.equals(from)) {
            Set<WorldPoint> reachable = Rs2Tile.getReachableTilesFromTile(me, TILES).keySet();
            IntBinaryOperator flagAt = Microbot.getClientThread().runOnClientThreadOptional(Reach::snapshot).orElse(null);
            tiles = flagAt == null ? reachable : withFlags(reachable, flagAt);
            tick = now;
            from = me;
        }
        return tiles;
    }

    /** Copies the collision flags around the player; null for instances or when the scene has no data. */
    private static IntBinaryOperator snapshot() {
        Client client = Microbot.getClient();
        // read here, on the client thread: the script thread's copy can be a region shift behind the scene
        Player player = client.getLocalPlayer();
        WorldPoint me = player == null ? null : player.getWorldLocation();
        if (me == null) {
            return null;
        }
        WorldView view = client.getTopLevelWorldView();
        if (view == null || view.getScene() == null || view.getScene().isInstance()) {
            return null;
        }
        CollisionData[] maps = view.getCollisionMaps();
        int plane = view.getPlane();
        if (maps == null || plane < 0 || plane >= maps.length || maps[plane] == null || maps[plane].getFlags() == null) {
            return null;
        }
        int[][] src = maps[plane].getFlags();
        int baseX = view.getBaseX();
        int baseY = view.getBaseY();
        int x0 = Math.max(0, me.getX() - baseX - TILES - 1);
        int y0 = Math.max(0, me.getY() - baseY - TILES - 1);
        int x1 = Math.min(src.length, me.getX() - baseX + TILES + 2);
        int yEnd = me.getY() - baseY + TILES + 2;
        int[][] copy = new int[Math.max(0, x1 - x0)][];
        for (int i = 0; i < copy.length; i++) {
            int[] col = src[x0 + i];
            if (col == null) {
                copy[i] = new int[0];
                continue;
            }
            int cy0 = Math.min(y0, col.length);
            copy[i] = Arrays.copyOfRange(col, cy0, Math.max(cy0, Math.min(col.length, yEnd)));
        }
        return (x, y) -> {
            int i = x - baseX - x0;
            int j = y - baseY - y0;
            return i < 0 || i >= copy.length || j < 0 || j >= copy[i].length ? -1 : copy[i][j];
        };
    }

    /** Wraps a reachable set with collision flags (world x, y to flags, -1 when unknown) so touches() can check walls. */
    static Set<WorldPoint> withFlags(Set<WorldPoint> tiles, IntBinaryOperator flagAt) {
        return new FlaggedReach(tiles, flagAt);
    }

    private static final class FlaggedReach extends AbstractSet<WorldPoint> {
        private final Set<WorldPoint> tiles;
        private final IntBinaryOperator flagAt;

        FlaggedReach(Set<WorldPoint> tiles, IntBinaryOperator flagAt) {
            this.tiles = tiles;
            this.flagAt = flagAt;
        }

        @Override
        public Iterator<WorldPoint> iterator() {
            return tiles.iterator();
        }

        @Override
        public int size() {
            return tiles.size();
        }

        @Override
        public boolean contains(Object o) {
            return tiles.contains(o);
        }

        boolean side(WorldPoint outside, int dx, int dy) {
            if (!tiles.contains(outside)) {
                return false;
            }
            int out = flagAt.applyAsInt(outside.getX(), outside.getY());
            int in = flagAt.applyAsInt(outside.getX() + dx, outside.getY() + dy);
            // unknown flags: keep the old behaviour (no wall check)
            return out == -1 || in == -1 || clearSide(out, in, dx, dy);
        }
    }

    /** Stepping from the outside tile by (dx, dy) into the object is clear if neither tile has a wall on that edge. */
    static boolean clearSide(int outside, int inside, int dx, int dy) {
        int out = dx == 1 ? CollisionDataFlag.BLOCK_MOVEMENT_EAST
            : dx == -1 ? CollisionDataFlag.BLOCK_MOVEMENT_WEST
            : dy == 1 ? CollisionDataFlag.BLOCK_MOVEMENT_NORTH : CollisionDataFlag.BLOCK_MOVEMENT_SOUTH;
        int in = dx == 1 ? CollisionDataFlag.BLOCK_MOVEMENT_WEST
            : dx == -1 ? CollisionDataFlag.BLOCK_MOVEMENT_EAST
            : dy == 1 ? CollisionDataFlag.BLOCK_MOVEMENT_SOUTH : CollisionDataFlag.BLOCK_MOVEMENT_NORTH;
        return (outside & out) == 0 && (inside & in) == 0;
    }

    private static boolean side(Set<WorldPoint> reach, WorldPoint outside, int dx, int dy) {
        return reach instanceof FlaggedReach ? ((FlaggedReach) reach).side(outside, dx, dy) : reach.contains(outside);
    }

    public static boolean touches(WorldArea area, Set<WorldPoint> reach) {
        if (area == null) return false;
        int x0 = area.getX(), y0 = area.getY(), x1 = x0 + area.getWidth() - 1, y1 = y0 + area.getHeight() - 1;
        int z = area.getPlane();
        for (int x = x0; x <= x1; x++) {
            if (side(reach, new WorldPoint(x, y0 - 1, z), 0, 1) || side(reach, new WorldPoint(x, y1 + 1, z), 0, -1)) return true;
        }
        for (int y = y0; y <= y1; y++) {
            if (side(reach, new WorldPoint(x0 - 1, y, z), 1, 0) || side(reach, new WorldPoint(x1 + 1, y, z), -1, 0)) return true;
        }
        return false;
    }
}
