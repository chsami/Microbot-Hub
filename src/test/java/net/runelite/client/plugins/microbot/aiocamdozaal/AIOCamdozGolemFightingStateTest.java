package net.runelite.client.plugins.microbot.aiocamdozaal;

import net.runelite.api.Client;
import net.runelite.api.IndexedObjectSet;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class AIOCamdozGolemFightingStateTest
{
	private static final int RUBBLE_ID = 10696;
	private static final int GOLEM_ID = 10695;

	private final List<MockedStatic<?>> statics = new ArrayList<>();
	private final List<Rs2NpcModel> npcs = new ArrayList<>();
	private final Player otherPlayer = mock(Player.class);
	private final AIOCamdozScript script = new AIOCamdozScript();
	private MockedStatic<Global> global;
	private MockedStatic<Rs2Combat> combat;
	private String previousStatus;

	@BeforeEach
	void setUp()
	{
		previousStatus = Microbot.status;
		Client client = mock(Client.class);
		ClientThread clientThread = mock(ClientThread.class);
		WorldView worldView = mock(WorldView.class);
		IndexedObjectSet<?> players = mock(IndexedObjectSet.class);
		Rs2NpcCache npcCache = mock(Rs2NpcCache.class);

		doReturn(players).when(worldView).players();
		when(players.iterator()).thenAnswer(call -> Collections.emptyIterator());
		when(client.getLocalPlayer()).thenReturn(mock(Player.class));
		when(client.getTopLevelWorldView()).thenReturn(worldView);
		when(clientThread.runOnClientThreadOptional(any())).thenAnswer(call ->
			Optional.ofNullable(((Callable<?>) call.getArgument(0)).call()));
		when(npcCache.getStream()).thenAnswer(call -> npcs.stream());
		when(npcCache.query()).thenAnswer(call -> new Rs2NpcQueryable());

		MockedStatic<Microbot> microbot = open(Microbot.class);
		microbot.when(Microbot::getClient).thenReturn(client);
		microbot.when(Microbot::getClientThread).thenReturn(clientThread);
		microbot.when(Microbot::getRs2NpcCache).thenReturn(npcCache);
		global = open(Global.class);
		combat = open(Rs2Combat.class);
		open(Rs2Inventory.class);
		open(Rs2Camera.class);
		open(Rs2Antiban.class);

		Microbot.status = "Leftover status";
		script.state = AIOCamdozScript.State.PROCESSING;
	}

	@AfterEach
	void tearDown()
	{
		Collections.reverse(statics);
		statics.forEach(MockedStatic::close);
		Microbot.status = previousStatus;
	}

	@Test
	void waitsWhenGolemIsTakenAndRubbleIsAlreadyWaking()
	{
		Rs2NpcModel taken = golem(1);
		when(taken.getNpc().getInteracting()).thenReturn(otherPlayer);
		Rs2NpcModel waking = npc(RUBBLE_ID, 2);
		when(waking.getAnimation()).thenReturn(AIOCamdozScript.RUBBLE_WAKING_ANIMATION_ID);

		process();

		verify(taken, never()).click(anyString());
		verify(waking, never()).click(anyString());
		assertEquals("Waiting for a free golem or rubble. If this lasts, try another world", Microbot.status);
	}

	@Test
	void attacksFreeGolem()
	{
		Rs2NpcModel free = golem(1);

		process();

		verify(free).click("Attack");
		assertEquals("Fighting golem", Microbot.status);
	}

	@Test
	void awakensRubbleAndWaitsForItsOwnGolem()
	{
		Rs2NpcModel taken = golem(1);
		when(taken.getNpc().getInteracting()).thenReturn(otherPlayer);
		Rs2NpcModel rubble = npc(RUBBLE_ID, 2);

		process();

		verify(taken, never()).click(anyString());
		verify(rubble).click("Awaken");
		assertEquals("Awakening golem", Microbot.status);

		ArgumentCaptor<BooleanSupplier> awakened = ArgumentCaptor.forClass(BooleanSupplier.class);
		global.verify(() -> Global.sleepUntil(awakened.capture(), eq(AIOCamdozScript.GOLEM_AWAKEN_TIMEOUT_MS)));
		assertFalse(awakened.getValue().getAsBoolean());
		npcs.remove(rubble);
		golem(2);
		assertTrue(awakened.getValue().getAsBoolean());
	}

	@Test
	void replacesLeftoverStatusWhileInCombat()
	{
		combat.when(Rs2Combat::inCombat).thenReturn(true);

		process();

		assertEquals("Fighting golem", Microbot.status);
	}

	private void process()
	{
		script.HandleGolemFightingState(new WorldPoint(2981, 5777, 0), RUBBLE_ID, GOLEM_ID, mock(AIOCamdozConfig.class));
	}

	private Rs2NpcModel golem(int index)
	{
		Rs2NpcModel model = npc(GOLEM_ID, index);
		NPC npc = mock(NPC.class);
		NPCComposition composition = mock(NPCComposition.class);
		when(composition.getActions()).thenReturn(new String[]{null, "Attack"});
		when(npc.getTransformedComposition()).thenReturn(composition);
		when(model.getNpc()).thenReturn(npc);
		return model;
	}

	private Rs2NpcModel npc(int id, int index)
	{
		Rs2NpcModel model = mock(Rs2NpcModel.class);
		when(model.getId()).thenReturn(id);
		when(model.getIndex()).thenReturn(index);
		when(model.getAnimation()).thenReturn(-1);
		npcs.add(model);
		return model;
	}

	private <T> MockedStatic<T> open(Class<T> type)
	{
		MockedStatic<T> mocked = mockStatic(type);
		statics.add(mocked);
		return mocked;
	}
}
