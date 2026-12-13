package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import org.junit.jupiter.api.Test;

class ReachTest {
    @Test
    void clearSideChecksOutsideAndInsideWallBitsInAllFourDirections() {
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int[] outsideBlock = {
            CollisionDataFlag.BLOCK_MOVEMENT_EAST, CollisionDataFlag.BLOCK_MOVEMENT_WEST,
            CollisionDataFlag.BLOCK_MOVEMENT_NORTH, CollisionDataFlag.BLOCK_MOVEMENT_SOUTH};
        int[] insideBlock = {
            CollisionDataFlag.BLOCK_MOVEMENT_WEST, CollisionDataFlag.BLOCK_MOVEMENT_EAST,
            CollisionDataFlag.BLOCK_MOVEMENT_SOUTH, CollisionDataFlag.BLOCK_MOVEMENT_NORTH};
        for (int i = 0; i < 4; i++) {
            assertTrue(Reach.clearSide(0, CollisionDataFlag.BLOCK_MOVEMENT_OBJECT, dirs[i][0], dirs[i][1]));
            assertFalse(Reach.clearSide(outsideBlock[i], 0, dirs[i][0], dirs[i][1]));
            assertFalse(Reach.clearSide(0, insideBlock[i], dirs[i][0], dirs[i][1]));
            // a wall on a different side does not matter
            assertTrue(Reach.clearSide(insideBlock[i], outsideBlock[i], dirs[i][0], dirs[i][1]));
        }
    }

    @Test
    void touchesRejectsAnObjectBehindAWall() {
        WorldArea rock = new WorldArea(new WorldPoint(10, 10, 0), 1, 1);
        Set<WorldPoint> tiles = Set.of(new WorldPoint(9, 10, 0));
        Map<WorldPoint, Integer> flags = new HashMap<>();
        Set<WorldPoint> reach = Reach.withFlags(tiles, (x, y) -> flags.getOrDefault(new WorldPoint(x, y, 0), 0));
        assertTrue(Reach.touches(rock, reach));

        // fence on the east edge of the side tile
        flags.put(new WorldPoint(9, 10, 0), CollisionDataFlag.BLOCK_MOVEMENT_EAST);
        assertFalse(Reach.touches(rock, reach));

        // wall on the west edge of the rock itself
        flags.clear();
        flags.put(new WorldPoint(10, 10, 0), CollisionDataFlag.BLOCK_MOVEMENT_WEST);
        assertFalse(Reach.touches(rock, reach));
    }

    @Test
    void touchesWithPlainSetKeepsOldBehaviour() {
        WorldArea rock = new WorldArea(new WorldPoint(10, 10, 0), 1, 1);
        assertTrue(Reach.touches(rock, Set.of(new WorldPoint(9, 10, 0))));
    }

    @Test
    void touchesFallsBackWhenFlagsAreMissing() {
        WorldArea rock = new WorldArea(new WorldPoint(10, 10, 0), 1, 1);
        Set<WorldPoint> reach = Reach.withFlags(Set.of(new WorldPoint(9, 10, 0)), (x, y) -> -1);
        assertTrue(Reach.touches(rock, reach));
    }
}
