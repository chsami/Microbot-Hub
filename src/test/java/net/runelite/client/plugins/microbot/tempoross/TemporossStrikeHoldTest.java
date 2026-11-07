package net.runelite.client.plugins.microbot.tempoross;

import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporossStrikeHoldTest
{
    private static final int LONG_SHADOW = 41006;
    private static final int SHORT_SHADOW = 41007;
    private static final int TICK = 1000;

    private static TemporossCloudSnapshot cloud(int id)
    {
        return new TemporossCloudSnapshot(id, new LocalPoint(64 * 128, 64 * 128, -1), new WorldPoint(10556, 12804, 0));
    }

    private static final int TILE = 128;
    private static final LocalPoint FROM = tile(64, 64);
    private static final LocalPoint DEST = tile(74, 64);

    private static LocalPoint tile(int x, int y)
    {
        return new LocalPoint(x * TILE, y * TILE, -1);
    }

    private static TemporossCloudSnapshot cloudAt(int id, int x, int y)
    {
        return new TemporossCloudSnapshot(id, tile(x, y), new WorldPoint(10556, 12804, 0));
    }

    @Test
    void imminentBatchOnTheRemainingRouteStopsTheWalk()
    {
        List<TemporossCloudSnapshot> clouds = Collections.singletonList(cloudAt(LONG_SHADOW, 69, 65));

        assertTrue(TemporossScript.strikeOnPath(clouds, FROM, DEST, TICK + 4, TICK));
        assertTrue(TemporossScript.strikeOnPath(clouds, FROM, DEST, TICK + 1, TICK));
        assertTrue(TemporossScript.strikeOnPath(clouds, FROM, DEST, TICK - 1, TICK));
    }

    @Test
    void freshBatchOnTheRouteDoesNotStopTheWalk()
    {
        List<TemporossCloudSnapshot> clouds = Collections.singletonList(cloudAt(LONG_SHADOW, 69, 64));

        assertFalse(TemporossScript.strikeOnPath(clouds, FROM, DEST, TICK + 5, TICK));
        assertFalse(TemporossScript.strikeOnPath(clouds, FROM, DEST, TICK + 13, TICK));
    }

    @Test
    void shortShadowOnTheRouteStopsTheWalkWhateverTheBatchClock()
    {
        List<TemporossCloudSnapshot> clouds = Arrays.asList(cloudAt(SHORT_SHADOW, 72, 63), cloudAt(LONG_SHADOW, 40, 40));

        assertTrue(TemporossScript.strikeOnPath(clouds, FROM, DEST, TICK + 16, TICK));
    }

    @Test
    void imminentShadowOffTheRouteOrBehindUsDoesNotStopTheWalk()
    {
        List<TemporossCloudSnapshot> clouds = Arrays.asList(
                cloudAt(SHORT_SHADOW, 69, 67),
                cloudAt(SHORT_SHADOW, 61, 64),
                cloudAt(LONG_SHADOW, 77, 64));

        assertFalse(TemporossScript.strikeOnPath(clouds, FROM, DEST, TICK + 2, TICK));
    }

    @Test
    void noShadowsOrNoDestinationNeverStopsTheWalk()
    {
        List<TemporossCloudSnapshot> clouds = Collections.singletonList(cloudAt(SHORT_SHADOW, 69, 64));

        assertFalse(TemporossScript.strikeOnPath(Collections.emptyList(), FROM, DEST, TICK + 1, TICK));
        assertFalse(TemporossScript.strikeOnPath(clouds, FROM, null, TICK + 1, TICK));
        assertFalse(TemporossScript.strikeOnPath(clouds, null, DEST, TICK + 1, TICK));
    }

    @Test
    void noCloudsNeverHolds()
    {
        assertFalse(TemporossScript.strikeLandingSoon(Collections.emptyList(), TICK + 1, TICK));
    }

    @Test
    void batchOneTickOutHolds()
    {
        List<TemporossCloudSnapshot> clouds = Arrays.asList(cloud(LONG_SHADOW), cloud(LONG_SHADOW));

        assertTrue(TemporossScript.strikeLandingSoon(clouds, TICK + 1, TICK));
        assertTrue(TemporossScript.strikeLandingSoon(clouds, TICK + 4, TICK));
    }

    @Test
    void overdueBatchHolds()
    {
        assertTrue(TemporossScript.strikeLandingSoon(Collections.singletonList(cloud(LONG_SHADOW)), TICK - 1, TICK));
    }

    @Test
    void freshBatchDoesNotHold()
    {
        assertFalse(TemporossScript.strikeLandingSoon(Collections.singletonList(cloud(LONG_SHADOW)), TICK + 5, TICK));
        assertFalse(TemporossScript.strikeLandingSoon(Collections.singletonList(cloud(LONG_SHADOW)), TICK + 16, TICK));
    }

    @Test
    void shortShadowHoldsEvenWithTheLongDeadlineFarOff()
    {
        List<TemporossCloudSnapshot> clouds = Arrays.asList(cloud(LONG_SHADOW), cloud(SHORT_SHADOW));

        assertTrue(TemporossScript.strikeLandingSoon(clouds, TICK + 16, TICK));
    }

    @Test
    void idleDepartureHoldsWhileTheBatchIsInsideTheMargin()
    {
        List<TemporossCloudSnapshot> clouds = Collections.singletonList(cloud(LONG_SHADOW));

        assertTrue(TemporossScript.holdForStrike(clouds, TICK + 1, TICK, false, false));
        assertTrue(TemporossScript.holdForStrike(clouds, TICK + 4, TICK, false, false));
        assertFalse(TemporossScript.holdForStrike(clouds, TICK + 5, TICK, false, false));
    }

    @Test
    void idleDepartureHoldsForAShortShadow()
    {
        List<TemporossCloudSnapshot> clouds = Arrays.asList(cloud(LONG_SHADOW), cloud(SHORT_SHADOW));

        assertTrue(TemporossScript.holdForStrike(clouds, TICK + 16, TICK, false, false));
    }

    @Test
    void walkInProgressIsNotHeldBeforeTheLandingTick()
    {
        List<TemporossCloudSnapshot> clouds = Collections.singletonList(cloud(SHORT_SHADOW));

        assertFalse(TemporossScript.holdForStrike(clouds, TICK + 2, TICK, true, false));
    }

    @Test
    void standingInAnImminentCloudIsNotHeldSoTheEscapeCanRun()
    {
        List<TemporossCloudSnapshot> clouds = Collections.singletonList(cloud(LONG_SHADOW));

        assertFalse(TemporossScript.holdForStrike(clouds, TICK + 2, TICK, false, true));
    }

    @Test
    void landingTickHoldsEvenWhileMovingOrInTheCloud()
    {
        List<TemporossCloudSnapshot> clouds = Collections.singletonList(cloud(LONG_SHADOW));

        assertTrue(TemporossScript.holdForStrike(clouds, TICK, TICK, true, true));
        assertTrue(TemporossScript.holdForStrike(clouds, TICK - 3, TICK, true, false));
        assertTrue(TemporossScript.holdForStrike(clouds, -1, TICK, false, true));
    }

    @Test
    void noCloudsNeverHoldsTheLoop()
    {
        assertFalse(TemporossScript.holdForStrike(Collections.emptyList(), TICK, TICK, false, false));
        assertFalse(TemporossScript.holdForStrike(Collections.emptyList(), -1, TICK, false, false));
    }

    @Test
    void untrackedDeadlineOnlyHoldsForShortShadows()
    {
        assertFalse(TemporossScript.strikeLandingSoon(Collections.singletonList(cloud(LONG_SHADOW)), -1, TICK));
        assertTrue(TemporossScript.strikeLandingSoon(Collections.singletonList(cloud(SHORT_SHADOW)), -1, TICK));
    }
}
