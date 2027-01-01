package net.runelite.client.plugins.microbot.actionreplay;

import net.runelite.api.Client;
import net.runelite.api.MenuAction;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.actionreplay.model.RecordedAction;
import net.runelite.client.plugins.microbot.actionreplay.model.TargetType;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ActionReplayTargetOnEntityTest
{
	private static final int GOBLIN_ID = 3029;

	private final Client client = mock(Client.class);
	private final Rs2TileObjectQueryable objects = mock(Rs2TileObjectQueryable.class);
	private final Rs2TileObjectQueryable otherObjects = mock(Rs2TileObjectQueryable.class);
	private final Rs2NpcQueryable npcs = mock(Rs2NpcQueryable.class);
	private final Rs2TileObjectModel range = mock(Rs2TileObjectModel.class);
	private final Rs2NpcModel goblin = mock(Rs2NpcModel.class);
	private MockedStatic<Microbot> microbot;
	private MockedStatic<Rs2Npc> rs2Npc;

	@BeforeEach
	void setUp()
	{
		Rs2TileObjectCache objectCache = mock(Rs2TileObjectCache.class);
		Rs2NpcCache npcCache = mock(Rs2NpcCache.class);
		microbot = mockStatic(Microbot.class);
		rs2Npc = mockStatic(Rs2Npc.class);

		microbot.when(Microbot::getClient).thenReturn(client);
		microbot.when(Microbot::getRs2TileObjectCache).thenReturn(objectCache);
		microbot.when(Microbot::getRs2NpcCache).thenReturn(npcCache);
		when(client.isWidgetSelected()).thenReturn(true);

		when(objectCache.query()).thenReturn(objects);
		when(objects.withName(anyString())).thenReturn(otherObjects);
		when(objects.withName("Range")).thenReturn(objects);
		when(objects.nearestOnClientThread(anyInt())).thenReturn(range);
		when(range.click("Use")).thenReturn(true);

		when(npcCache.query()).thenReturn(npcs);
		when(npcs.withName("Goblin")).thenReturn(npcs);
		when(npcs.nearestOnClientThread(anyInt())).thenReturn(goblin);
		when(goblin.getId()).thenReturn(GOBLIN_ID);
		rs2Npc.when(() -> Rs2Npc.interact(GOBLIN_ID, "Use")).thenReturn(true);
	}

	@AfterEach
	void tearDown()
	{
		rs2Npc.close();
		microbot.close();
	}

	@Test
	void useOnObjectClicksTheObjectFoundByName() throws Exception
	{
		assertTrue(replay(MenuAction.WIDGET_TARGET_ON_GAME_OBJECT, "Raw shrimps -> Range"));

		verify(range).click("Use");
		verifyRecordedClickNotSent();
	}

	@Test
	void useOnObjectTakesTheTrimmedNameAfterTheLastArrow() throws Exception
	{
		assertTrue(replay(MenuAction.WIDGET_TARGET_ON_GAME_OBJECT, "a -> b ->  Range "));

		verify(range).click("Use");
		verifyRecordedClickNotSent();
	}

	@Test
	void useOnNpcInteractsWithTheNpcFoundByName() throws Exception
	{
		assertTrue(replay(MenuAction.WIDGET_TARGET_ON_NPC, "Bones -> Goblin"));

		rs2Npc.verify(() -> Rs2Npc.interact(GOBLIN_ID, "Use"));
		verifyRecordedClickNotSent();
	}

	@Test
	void missingObjectSkipsTheStep() throws Exception
	{
		assertFalse(replay(MenuAction.WIDGET_TARGET_ON_GAME_OBJECT, "Bones -> Altar"));

		verifyRecordedClickNotSent();
	}

	@Test
	void missingTargetNameSkipsTheStep() throws Exception
	{
		assertFalse(replay(MenuAction.WIDGET_TARGET_ON_GAME_OBJECT, null));
		assertFalse(replay(MenuAction.WIDGET_TARGET_ON_GAME_OBJECT, "Range"));
		assertFalse(replay(MenuAction.WIDGET_TARGET_ON_GAME_OBJECT, "Raw shrimps -> "));

		verifyRecordedClickNotSent();
	}

	@Test
	void nothingSelectedSkipsTheStep() throws Exception
	{
		when(client.isWidgetSelected()).thenReturn(false);

		assertFalse(replay(MenuAction.WIDGET_TARGET_ON_GAME_OBJECT, "Raw shrimps -> Range"));

		verify(range, never()).click(anyString());
		verifyRecordedClickNotSent();
	}

	private void verifyRecordedClickNotSent()
	{
		microbot.verify(() -> Microbot.doInvoke(any(), any()), never());
	}

	private static boolean replay(MenuAction menuAction, String targetName) throws Exception
	{
		RecordedAction action = new RecordedAction();
		action.setMenuOption("Use");
		action.setTargetName(targetName);
		action.setMenuAction(menuAction.name());
		action.setTargetType(TargetType.WIDGET);
		action.setIdentifier(114);
		action.setParam0(51);
		action.setParam1(48);

		Method executeStep = ActionReplayScript.class.getDeclaredMethod("executeStep", RecordedAction.class);
		executeStep.setAccessible(true);
		return (boolean) executeStep.invoke(new ActionReplayScript(), action);
	}
}
