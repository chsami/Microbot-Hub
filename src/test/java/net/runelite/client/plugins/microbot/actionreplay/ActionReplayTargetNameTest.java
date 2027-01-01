package net.runelite.client.plugins.microbot.actionreplay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ActionReplayTargetNameTest
{
	@Test
	void takesTrimmedNameAfterArrow()
	{
		assertEquals("Range", ActionReplayScript.targetAfterArrow("Raw shrimps -> Range"));
		assertEquals("Altar", ActionReplayScript.targetAfterArrow("Bones ->  Altar "));
	}

	@Test
	void takesNameAfterLastArrow()
	{
		assertEquals("Goblin", ActionReplayScript.targetAfterArrow("a -> b -> Goblin"));
	}

	@Test
	void missingNameIsNull()
	{
		assertNull(ActionReplayScript.targetAfterArrow(null));
		assertNull(ActionReplayScript.targetAfterArrow("Range"));
		assertNull(ActionReplayScript.targetAfterArrow("Raw shrimps -> "));
	}
}
