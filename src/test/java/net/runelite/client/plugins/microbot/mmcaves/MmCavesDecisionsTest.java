package net.runelite.client.plugins.microbot.mmcaves;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.mmcaves.enums.DungeonRoute;
import net.runelite.client.plugins.microbot.mmcaves.enums.LightSources;
import net.runelite.client.plugins.microbot.mmcaves.enums.Mode;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MmCavesDecisionsTest {

    @Test
    void holdsWhenEightMonkeysFitInChinAreaAndTwoAreOutside() {
        WorldPoint fightingTile = new WorldPoint(2449, 9172, 1);
        List<WorldPoint> monkeys = new ArrayList<>();
        for (int i = 0; i < 8; i++) monkeys.add(new WorldPoint(2450, 9172, 1));
        monkeys.add(new WorldPoint(2454, 9172, 1));
        monkeys.add(new WorldPoint(2455, 9172, 1));
        monkeys.add(new WorldPoint(2500, 9172, 1)); // Outside the local encounter.

        MmCavesDecisions.StackCounts counts = MmCavesDecisions.countStack(monkeys, fightingTile, 8);
        assertEquals(8, counts.stacked);
        assertEquals(2, counts.outside);
        assertTrue(counts.ready(8, 2));
        assertFalse(counts.ready(8, 1));
    }

    @Test
    void keepsGatheringWhenMonkeysAreSpreadOut() {
        WorldPoint fightingTile = new WorldPoint(2449, 9172, 1);
        List<WorldPoint> monkeys = new ArrayList<>();
        for (int i = 0; i < 6; i++) monkeys.add(new WorldPoint(2450, 9172, 1));
        for (int i = 0; i < 4; i++) monkeys.add(new WorldPoint(2454, 9172, 1));

        MmCavesDecisions.StackCounts counts = MmCavesDecisions.countStack(monkeys, fightingTile, 8);
        assertEquals(6, counts.stacked);
        assertEquals(4, counts.outside);
        assertFalse(counts.ready(8, 2));
    }

    @Test
    void rangedAttackClicksAreOptIn() {
        assertFalse(new MmCavesConfig() {}.clickRangedAttackTargets());
    }

    @Test
    void healsAtHalfHealthOrLower() {
        assertFalse(MmCavesDecisions.shouldHeal(50.1));
        assertTrue(MmCavesDecisions.shouldHeal(50));
        assertTrue(MmCavesDecisions.shouldHeal(40));
    }

    @Test
    void acceptsFiremakingCapeInInventory() {
        assertTrue(MmCavesDecisions.hasLightSource(
                "Firemaking cape"::equals, name -> false));
        assertTrue(MmCavesDecisions.hasLightSource(
                "Firemaking cape(t)"::equals, name -> false));
        assertTrue(MmCavesDecisions.hasLightSource(
                name -> false, "Firemaking cape(t)"::equals));
    }

    @Test
    void acceptsEquippedLightSource() {
        assertTrue(MmCavesDecisions.hasLightSource(
                name -> false, "Bullseye lantern"::equals));
    }

    @Test
    void acceptsKandarinHeadgearAllTiers() {
        for (int tier = 1; tier <= 4; tier++) {
            String headgear = "Kandarin headgear " + tier;
            assertTrue(MmCavesDecisions.hasLightSource(headgear::equals, name -> false));
            assertTrue(MmCavesDecisions.hasLightSource(name -> false, headgear::equals));
        }
    }

    @Test
    void acceptsInGameNamesOfLitSources() {
        assertTrue(MmCavesDecisions.hasLightSource("Abyssal lantern"::equals, name -> false));
        assertTrue(MmCavesDecisions.hasLightSource("Lit torch"::equals, name -> false));
        assertTrue(MmCavesDecisions.hasLightSource("Lit candle"::equals, name -> false));
    }

    @Test
    void rejectsUnlitTorchAndCandle() {
        assertFalse(MmCavesDecisions.hasLightSource("Unlit torch"::equals, name -> false));
        assertFalse(MmCavesDecisions.hasLightSource("Candle"::equals, name -> false));
    }

    @Test
    void missingLightSourceMessageListsEveryAcceptedItem() {
        String message = MmCavesDecisions.missingLightSourceMessage();
        for (LightSources source : LightSources.values()) {
            assertTrue(message.contains(source.getItemName()), source.getItemName());
        }
        assertTrue(message.contains("Unlit torches and candles do not count"));
    }

    @Test
    void rejectsMissingLightSource() {
        assertFalse(MmCavesDecisions.hasLightSource(
                name -> false, name -> false));
    }
    @Test
    void ancientMagicRequiresBothSpellbookAndRunes() {
        assertFalse(MmCavesDecisions.magicSuppliesMissing(true, true));
        assertTrue(MmCavesDecisions.magicSuppliesMissing(false, true));
        assertTrue(MmCavesDecisions.magicSuppliesMissing(true, false));
        assertTrue(MmCavesDecisions.magicSuppliesMissing(false, false));
    }

    @Test
    void rangedModeNeverUsesDirectMagicCast() {
        assertFalse(MmCavesDecisions.useDirectMagicCast(Mode.RANGE, false));
        assertFalse(MmCavesDecisions.useDirectMagicCast(Mode.RANGE, true));
        assertTrue(MmCavesDecisions.useDirectMagicCast(Mode.MAGIC, false));
        assertFalse(MmCavesDecisions.useDirectMagicCast(Mode.MAGIC, true));
    }

    @Test
    void worldSelectionStopsAfterBoundedCheckedResults() {
        AtomicInteger calls = new AtomicInteger();
        int world = MmCavesDecisions.selectUncheckedWorld(() -> {
            calls.incrementAndGet();
            return 330;
        }, Collections.singleton(330), 4);
        assertEquals(-1, world);
        assertEquals(4, calls.get());
    }

    @Test
    void worldSelectionSkipsCheckedAndInvalidWorlds() {
        int[] candidates = {0, 330, 331};
        AtomicInteger index = new AtomicInteger();
        int world = MmCavesDecisions.selectUncheckedWorld(
                () -> candidates[index.getAndIncrement()], new HashSet<>(Collections.singletonList(330)), 3);
        assertEquals(331, world);
        assertEquals(3, index.get());
    }

    @Test
    void timeSpentPausedDoesNotCountTowardsTheRouteStall() {
        assertEquals(1000, MmCavesDecisions.progressTimeAfterPause(1000, 10000, 10600));
        assertEquals(61000, MmCavesDecisions.progressTimeAfterPause(1000, 10000, 70000));
        assertEquals(70000, MmCavesDecisions.progressTimeAfterPause(10000, 9000, 70000));
        assertEquals(1000, MmCavesDecisions.progressTimeAfterPause(1000, 0, 70000));
    }

    @Test
    void stallAtAnObstacleTellsThePlayerWhichFarSideTileToStandOn() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertEquals("MM Caves stopped: stuck on Hole 2 - middle route for 33 seconds at the Vine. Trying to log out."
                        + " Cross the Vine by hand, stand on tile 2549, 9154 on the far side, then start MM Caves again."
                        + " If it keeps happening, report it with this tile. [waypoint 16]",
                MmCavesDecisions.routeStallMessage(route, 15, route.stallLimitMs(15, 15000)));
    }

    @Test
    void stallOnAPlainTileTellsThePlayerToWalkToIt() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        assertEquals("MM Caves stopped: stuck on Hole 2 - middle route for 15 seconds on the way to tile 2547, 9163."
                        + " Trying to log out. Walk to tile 2547, 9163 by hand, then start MM Caves again."
                        + " If it keeps happening, report it with this tile. [waypoint 15]",
                MmCavesDecisions.routeStallMessage(route, 14, route.stallLimitMs(14, 15000)));
    }

    @Test
    void everyTileNamedInAStallMessageIsOneTheRouteCanResumeFrom() {
        DungeonRoute route = DungeonRoute.HOLE_2;
        for (int index = 1; index < route.waypoints().size(); index++) {
            WorldPoint tile = route.waypoints().get(index);
            String message = MmCavesDecisions.routeStallMessage(route, index, 15000);
            assertTrue(message.contains("tile " + tile.getX() + ", " + tile.getY() + " "), message);
            assertTrue(route.hasLandedOn(index, tile));
        }
    }

    @Test
    void fallingOffAnAgilityObstacleMentionsThePit() {
        String message = MmCavesDecisions.leftRouteMessage(DungeonRoute.HOLE_2, 15);
        assertTrue(message.startsWith("MM Caves stopped: you fell off the Vine on Hole 2 - middle route into the pit below."));
    }

    @Test
    void leavingTheRouteAtAPadOrHoleUsesNeutralWording() {
        assertEquals("MM Caves stopped: you left the upper dungeon while crossing the Squeeze hole on Hole 2 - middle route."
                        + " Trying to log out. When you log back in, go back to the Jungle Grass entrance,"
                        + " then start MM Caves again.",
                MmCavesDecisions.leftRouteMessage(DungeonRoute.HOLE_2, 10));
        assertFalse(MmCavesDecisions.leftRouteMessage(DungeonRoute.HOLE_2, 8).contains("pit"));
    }
}
