package net.runelite.client.plugins.microbot.aiocamdozaal;

import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class AIOCamdozGolemTargetTest
{
	private final Player localPlayer = mock(Player.class);
	private final Player otherPlayer = mock(Player.class);
	private final NPC golem = mock(NPC.class);
	private final NPCComposition composition = mock(NPCComposition.class);

	@BeforeEach
	void setUp()
	{
		when(golem.getTransformedComposition()).thenReturn(composition);
		when(composition.getActions()).thenReturn(new String[]{null, "Attack", null, null, null});
	}

	@Test
	void idleOrOwnGolemIsAvailable()
	{
		assertTrue(isAvailable());
		when(golem.getInteracting()).thenReturn(localPlayer);
		when(localPlayer.getInteracting()).thenReturn(golem);
		assertTrue(isAvailable());
	}

	@Test
	void golemFightingAnotherPlayerIsSkipped()
	{
		when(golem.getInteracting()).thenReturn(otherPlayer);
		assertFalse(isAvailable());
	}

	@Test
	void golemTargetedByAnotherPlayerIsSkipped()
	{
		when(otherPlayer.getInteracting()).thenReturn(golem);
		assertFalse(isAvailable());
	}

	@Test
	void deadGolemIsSkipped()
	{
		when(golem.isDead()).thenReturn(true);
		assertFalse(isAvailable());
	}

	@Test
	void golemWithoutAttackActionIsSkipped()
	{
		when(composition.getActions()).thenReturn(new String[0]);
		assertFalse(isAvailable());
		when(composition.getActions()).thenReturn(null);
		assertFalse(isAvailable());
		when(golem.getTransformedComposition()).thenReturn(null);
		assertFalse(isAvailable());
	}

	private boolean isAvailable()
	{
		return AIOCamdozScript.isGolemAvailable(golem, localPlayer, List.of(localPlayer, otherPlayer));
	}
}
