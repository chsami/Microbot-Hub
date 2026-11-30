package net.runelite.client.plugins.microbot.shootingstar;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.inventorysetups.MInventorySetupsPlugin;
import net.runelite.client.plugins.microbot.shootingstar.enums.ShootingStarState;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Gembag;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class ShootingStarInventorySetupTest
{
	private MockedStatic<Microbot> microbot;
	private MockedStatic<Rs2Inventory> inventory;
	private MockedStatic<Rs2Equipment> equipment;
	private MockedStatic<Rs2Gembag> gembag;
	private MockedStatic<Rs2Player> player;
	private ShootingStarPlugin plugin;
	private ShootingStarConfig config;
	private ShootingStarScript script;

	@BeforeEach
	void setUp()
	{
		microbot = mockStatic(Microbot.class);
		inventory = mockStatic(Rs2Inventory.class);
		equipment = mockStatic(Rs2Equipment.class);
		gembag = mockStatic(Rs2Gembag.class);
		player = mockStatic(Rs2Player.class);
		plugin = mock(ShootingStarPlugin.class);
		config = mock(ShootingStarConfig.class);
		script = new ShootingStarScript(plugin, config);
		ShootingStarScript.state = null;
	}

	@AfterEach
	void tearDown()
	{
		player.close();
		gembag.close();
		equipment.close();
		inventory.close();
		microbot.close();
		ShootingStarScript.state = null;
	}

	@Test
	void inventorySetupEnabledAfterFirstStateCheckIsCreatedBeforeBanking()
	{
		ShootingStarScript.state = script.updateStarState();
		assertEquals(ShootingStarState.BANKING, ShootingStarScript.state);

		enableInventorySetup();
		ShootingStarScript.state = ShootingStarState.WALKING;

		try (MockedConstruction<Rs2InventorySetup> setups = mockConstruction(Rs2InventorySetup.class, (setup, context) -> {
			when(setup.hasSpellBook()).thenReturn(true);
			when(setup.doesEquipmentMatch()).thenReturn(true);
			when(setup.doesInventoryMatch()).thenReturn(false);
		}))
		{
			assertTrue(script.prepareInventorySetup());
			assertTrue(script.hasStateChanged());
			assertEquals(ShootingStarState.BANKING, script.updateStarState());
			assertTrue(script.prepareInventorySetup());
			assertEquals(1, setups.constructed().size());
		}
	}

	@Test
	void inventorySetupWithWrongSpellbookStopsThePlugin()
	{
		enableInventorySetup();

		try (MockedConstruction<Rs2InventorySetup> setups = mockConstruction(Rs2InventorySetup.class, (setup, context) ->
			when(setup.hasSpellBook()).thenReturn(false)))
		{
			assertFalse(script.prepareInventorySetup());
			microbot.verify(() -> Microbot.stopPlugin(plugin));
			assertFalse(script.prepareInventorySetup());
			assertEquals(2, setups.constructed().size());
		}
	}

	@Test
	void noInventorySetupIsCreatedWhenTheOptionIsOff()
	{
		microbot.when(() -> Microbot.isPluginEnabled(MInventorySetupsPlugin.class)).thenReturn(true);

		try (MockedConstruction<Rs2InventorySetup> setups = mockConstruction(Rs2InventorySetup.class))
		{
			assertTrue(script.prepareInventorySetup());
			assertEquals(0, setups.constructed().size());
		}
	}

	private void enableInventorySetup()
	{
		microbot.when(() -> Microbot.isPluginEnabled(MInventorySetupsPlugin.class)).thenReturn(true);
		when(config.useInventorySetup()).thenReturn(true);
	}
}
