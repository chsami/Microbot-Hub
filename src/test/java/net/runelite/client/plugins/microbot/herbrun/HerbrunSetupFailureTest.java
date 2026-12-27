package net.runelite.client.plugins.microbot.herbrun;

import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class HerbrunSetupFailureTest {

    private static final String AUTO_BANKING_STOPPED = "Herb run stopped before visiting any patch: banking for the run did not finish"
            + " (see the message above). Fix that, then start Herb runner again.";

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Bank> rs2Bank;
    private MockedStatic<Rs2Walker> rs2Walker;
    private MockedStatic<Rs2Inventory> rs2Inventory;
    private HerbrunConfig config;
    private HerbrunPlugin plugin;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        rs2Bank = mockStatic(Rs2Bank.class);
        rs2Walker = mockStatic(Rs2Walker.class);
        rs2Inventory = mockStatic(Rs2Inventory.class);

        Client client = mock(Client.class);
        when(client.isClientThread()).thenReturn(false);
        when(client.getRealSkillLevel(Skill.FARMING)).thenReturn(99);
        microbot.when(Microbot::getClient).thenReturn(client);

        rs2Bank.when(Rs2Bank::getNearestBank).thenReturn(BankLocation.values()[0]);
        rs2Bank.when(Rs2Bank::openBank).thenReturn(true);
        rs2Bank.when(Rs2Bank::isOpen).thenReturn(true, false);
        rs2Bank.when(() -> Rs2Bank.withdrawX(anyInt(), anyInt())).thenReturn(true);
        rs2Walker.when(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt())).thenReturn(true);

        config = mock(HerbrunConfig.class);
        when(config.useInventorySetup()).thenReturn(false);
        when(config.enableCatherby()).thenReturn(true);
        when(config.enableAllotments()).thenReturn(true);
        when(config.allotmentSeedType()).thenReturn(AllotmentSeedType.POTATO);
        when(config.enableFlowers()).thenReturn(true);
        when(config.flowerSeedType()).thenReturn(FlowerSeedType.MARIGOLD);
        when(config.herbSeedType()).thenReturn(HerbSeedType.GUAM);
        when(config.compostType()).thenReturn(CompostType.BOTTOMLESS);
        when(config.allowPartialRuns()).thenReturn(false);

        plugin = mock(HerbrunPlugin.class);
    }

    @AfterEach
    void tearDown() {
        rs2Inventory.close();
        rs2Walker.close();
        rs2Bank.close();
        microbot.close();
    }

    @Test
    void allotmentSeedShortfallStopsThePluginInsteadOfStartingTheRun() throws Exception {
        rs2Bank.when(() -> Rs2Bank.withdrawX(ItemID.POTATO_SEED, 6)).thenReturn(false);
        HerbrunScript script = new HerbrunScript(plugin, config);

        assertFalse(script.gearUp());

        assertFalse(initialized(script));
        microbot.verify(() -> Microbot.stopPlugin(plugin));
        microbot.verify(() -> Microbot.log(argThat((String message) -> message.startsWith("Not enough Potato seed in the bank"))));
        microbot.verify(() -> Microbot.log(AUTO_BANKING_STOPPED));
        microbot.verify(() -> Microbot.log("Inventory setup complete - starting farm run"), never());
    }

    @Test
    void bestAllotmentSeedsAreWithdrawnInFullSetsPerType() {
        when(config.allotmentSeedType()).thenReturn(AllotmentSeedType.BEST);
        rs2Bank.when(() -> Rs2Bank.count(ItemID.WATERMELON_SEED)).thenReturn(4);
        rs2Bank.when(() -> Rs2Bank.count(ItemID.STRAWBERRY_SEED)).thenReturn(5);
        HerbrunScript script = new HerbrunScript(plugin, config);

        assertTrue(script.gearUp());

        rs2Bank.verify(() -> Rs2Bank.withdrawX(ItemID.WATERMELON_SEED, 3));
        rs2Bank.verify(() -> Rs2Bank.withdrawX(ItemID.STRAWBERRY_SEED, 3));
    }

    @Test
    void bestAllotmentLeftoversDoNotCountTowardsTheTotal() throws Exception {
        when(config.allotmentSeedType()).thenReturn(AllotmentSeedType.BEST);
        rs2Bank.when(() -> Rs2Bank.count(ItemID.WATERMELON_SEED)).thenReturn(4);
        rs2Bank.when(() -> Rs2Bank.count(ItemID.STRAWBERRY_SEED)).thenReturn(2);
        HerbrunScript script = new HerbrunScript(plugin, config);

        assertFalse(script.gearUp());

        assertFalse(initialized(script));
        microbot.verify(() -> Microbot.log(argThat((String message) -> message.startsWith("Not enough allotment seeds in the bank: need 6")
                && message.contains("found 3 usable"))));
    }

    @Test
    void partialRunStartsWithTheUsableBestAllotmentSeeds() {
        when(config.allotmentSeedType()).thenReturn(AllotmentSeedType.BEST);
        when(config.allowPartialRuns()).thenReturn(true);
        rs2Bank.when(() -> Rs2Bank.count(ItemID.WATERMELON_SEED)).thenReturn(4);
        HerbrunScript script = new HerbrunScript(plugin, config);

        assertTrue(script.gearUp());

        rs2Bank.verify(() -> Rs2Bank.withdrawX(ItemID.WATERMELON_SEED, 3));
    }

    @Test
    void bankThatDoesNotOpenStopsThePluginInsteadOfStartingTheRun() throws Exception {
        rs2Bank.when(Rs2Bank::openBank).thenReturn(false);
        HerbrunScript script = new HerbrunScript(plugin, config);

        assertFalse(script.gearUp());

        assertFalse(initialized(script));
        microbot.verify(() -> Microbot.stopPlugin(plugin));
        microbot.verify(() -> Microbot.log(AUTO_BANKING_STOPPED));
    }

    @Test
    void inventorySetupThatDoesNotLoadNamesTheSetupAndStopsThePlugin() throws Exception {
        InventorySetup setup = mock(InventorySetup.class);
        when(setup.getName()).thenReturn("Herb run");
        when(config.useInventorySetup()).thenReturn(true);
        when(config.inventorySetup()).thenReturn(setup);
        HerbrunScript script = new HerbrunScript(plugin, config);

        try (MockedConstruction<Rs2InventorySetup> ignored = mockConstruction(Rs2InventorySetup.class, (loader, context) -> {
            when(loader.doesInventoryMatch()).thenReturn(false);
            when(loader.loadEquipment()).thenReturn(false);
        })) {
            assertFalse(script.gearUp());
        }

        assertFalse(initialized(script));
        microbot.verify(() -> Microbot.stopPlugin(plugin));
        microbot.verify(() -> Microbot.log("Herb run stopped before visiting any patch: could not load Inventory Setup \"Herb run\" from the bank."
                + " Check that the bank is reachable and holds every item in the setup, then start Herb runner again."));
        microbot.verify(() -> Microbot.log(AUTO_BANKING_STOPPED), never());
    }

    @Test
    void inventorySetupModeWithNoSetupSelectedNamesTheSettingAndStopsThePlugin() throws Exception {
        when(config.useInventorySetup()).thenReturn(true);
        when(config.inventorySetup()).thenReturn(null);
        HerbrunScript script = new HerbrunScript(plugin, config);

        try (MockedConstruction<Rs2InventorySetup> loaders = mockConstruction(Rs2InventorySetup.class)) {
            assertFalse(script.gearUp());
            assertTrue(loaders.constructed().isEmpty());
        }

        assertFalse(initialized(script));
        microbot.verify(() -> Microbot.stopPlugin(plugin));
        microbot.verify(() -> Microbot.log("Herb run stopped before visiting any patch: 'Use Inventory Setup' is on but no Inventory Setup is selected."
                + " Pick one under 'Inventory Setup Name' in the Herb runner settings, or turn off 'Use Inventory Setup'"
                + " to use automatic banking, then start Herb runner again."));
        rs2Walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt()), never());
    }

    @Test
    void completeSetupWithdrawsCompostAndFlowerSeedsAndStartsTheRun() throws Exception {
        HerbrunScript script = new HerbrunScript(plugin, config);

        assertTrue(script.gearUp());

        assertTrue(initialized(script));
        rs2Bank.verify(() -> Rs2Bank.withdrawX(ItemID.MARIGOLD_SEED, 1));
        rs2Bank.verify(() -> Rs2Bank.withdrawX(eq(ItemID.BOTTOMLESS_COMPOST_BUCKET_FILLED), eq(1)));
        microbot.verify(() -> Microbot.stopPlugin(plugin), never());
        microbot.verify(() -> Microbot.log("Inventory setup complete - starting farm run"));
    }

    private static boolean initialized(HerbrunScript script) throws Exception {
        Field field = HerbrunScript.class.getDeclaredField("initialized");
        field.setAccessible(true);
        return field.getBoolean(script);
    }
}
