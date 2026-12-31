package net.runelite.client.plugins.microbot.aiocamdozaal;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class AIOCamdozFishingSpotTest
{
	@Test
	void spotNextToAnchorIsUsed()
	{
		assertTrue(AIOCamdozScript.isFishingSpotInArea(new WorldPoint(2929, 5777, 0)));
		assertTrue(AIOCamdozScript.isFishingSpotInArea(AIOCamdozScript.FISHING_LOCATION));
	}

	@Test
	void spotNorthOfAreaIsSkipped()
	{
		assertFalse(AIOCamdozScript.isFishingSpotInArea(new WorldPoint(2929, 5784, 0)));
		assertFalse(AIOCamdozScript.isFishingSpotInArea(new WorldPoint(2929, 5783, 0)));
	}

	@Test
	void spotOnAreaEdgeIsSkippedSoTheStandingTileStaysInside()
	{
		WorldPoint anchor = AIOCamdozScript.FISHING_LOCATION;
		int range = AIOCamdozScript.FISHING_AREA_RANGE;
		assertTrue(AIOCamdozScript.isFishingSpotInArea(new WorldPoint(anchor.getX(), anchor.getY() + range - 1, 0)));
		assertFalse(AIOCamdozScript.isFishingSpotInArea(new WorldPoint(anchor.getX(), anchor.getY() + range, 0)));
		assertFalse(AIOCamdozScript.isFishingSpotInArea(new WorldPoint(anchor.getX() - range, anchor.getY(), 0)));
	}

	@Test
	void missingOrOtherPlaneSpotIsSkipped()
	{
		assertFalse(AIOCamdozScript.isFishingSpotInArea(null));
		assertFalse(AIOCamdozScript.isFishingSpotInArea(new WorldPoint(2930, 5776, 1)));
	}

	@Test
	void nearestSpotInAreaIsClickedWithoutAReachabilityCheck()
	{
		Rs2NpcModel farSpot = spotAt(new WorldPoint(2926, 5784, 0));
		Rs2NpcModel nearSpot = spotAt(new WorldPoint(2928, 5777, 0));
		when(nearSpot.click("Small Net")).thenReturn(true);

		assertTrue(clickWithSpots("Small Net", farSpot, nearSpot));

		verify(nearSpot).click("Small Net");
		verify(nearSpot, never()).isReachable();
		verify(farSpot, never()).click(anyString());
	}

	@Test
	void failedClickIsReported()
	{
		Rs2NpcModel spot = spotAt(new WorldPoint(2928, 5777, 0));

		assertFalse(clickWithSpots("Big Net", spot));

		verify(spot).click("Big Net");
	}

	@Test
	void noSpotInAreaIsReported()
	{
		assertFalse(clickWithSpots("Big Net", spotAt(new WorldPoint(2926, 5784, 0))));
	}

	private static Rs2NpcModel spotAt(WorldPoint location)
	{
		Rs2NpcModel spot = mock(Rs2NpcModel.class);
		when(spot.getWorldLocation()).thenReturn(location);
		return spot;
	}

	private static boolean clickWithSpots(String action, Rs2NpcModel... spots)
	{
		AtomicReference<Predicate<Rs2NpcModel>> filter = new AtomicReference<>(spot -> true);
		Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
		when(query.withId(AIOCamdozScript.FISHING_SPOT_ID)).thenReturn(query);
		when(query.where(any())).thenAnswer(call ->
		{
			filter.set(call.getArgument(0));
			return query;
		});
		when(query.nearestOnClientThread()).thenAnswer(call ->
			Arrays.stream(spots).filter(filter.get()).findFirst().orElse(null));
		Rs2NpcCache cache = mock(Rs2NpcCache.class);
		when(cache.query()).thenReturn(query);
		try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class))
		{
			microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
			return AIOCamdozScript.clickFishingSpot(action);
		}
	}
}
