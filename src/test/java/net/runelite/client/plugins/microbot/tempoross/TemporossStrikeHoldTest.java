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
    void untrackedDeadlineOnlyHoldsForShortShadows()
    {
        assertFalse(TemporossScript.strikeLandingSoon(Collections.singletonList(cloud(LONG_SHADOW)), -1, TICK));
        assertTrue(TemporossScript.strikeLandingSoon(Collections.singletonList(cloud(SHORT_SHADOW)), -1, TICK));
    }
}
