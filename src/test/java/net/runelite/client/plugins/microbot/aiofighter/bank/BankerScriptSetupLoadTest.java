package net.runelite.client.plugins.microbot.aiofighter.bank;

import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterPlugin;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsItem;
import net.runelite.client.plugins.microbot.inventorysetups.MInventorySetupsPlugin;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class BankerScriptSetupLoadTest {

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Bank> bank;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<MInventorySetupsPlugin> setups;
    private AIOFighterConfig config;
    private Plugin plugin;
    private BankerScript script;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        bank = mockStatic(Rs2Bank.class);
        inventory = mockStatic(Rs2Inventory.class);
        setups = mockStatic(MInventorySetupsPlugin.class);
        bank.when(Rs2Bank::isOpen).thenReturn(true);
        inventory.when(() -> Rs2Inventory.waitForInventoryChanges(anyInt())).thenReturn(true);
        InventorySetup selected = mock(InventorySetup.class);
        when(selected.getName()).thenReturn("default");
        setups.when(MInventorySetupsPlugin::getInventorySetups).thenReturn(List.of(selected));
        plugin = mock(Plugin.class);
        microbot.when(() -> Microbot.getPlugin(AIOFighterPlugin.class.getName())).thenReturn(plugin);
        config = mock(AIOFighterConfig.class);
        when(config.bank()).thenReturn(true);
        when(config.useInventorySetup()).thenReturn(true);
        when(config.inventorySetup()).thenReturn(selected);
        script = new BankerScript();
        script.config = config;
        inventory.when(Rs2Inventory::isFull).thenReturn(true);
        assertTrue(script.needBanking());
        inventory.when(Rs2Inventory::isFull).thenReturn(false);
        inventory.when(Rs2Inventory::emptySlotCount).thenReturn(20);
    }

    @AfterEach
    void tearDown() {
        setups.close();
        inventory.close();
        bank.close();
        microbot.close();
        BankerScript.inventorySetupChanged = false;
        Microbot.pauseAllScripts.set(false);
    }

    @Test
    void missingSupplyPauseStopsOnTheFirstFailedLoad() {
        try (MockedConstruction<Rs2InventorySetup> ignored = mockConstruction(Rs2InventorySetup.class, (loader, context) -> {
            when(loader.getInventoryItems()).thenReturn(List.of(mock(InventorySetupsItem.class)));
            when(loader.loadEquipment()).thenReturn(true);
            when(loader.loadInventory()).thenAnswer(invocation -> {
                Microbot.pauseAllScripts.set(true);
                return false;
            });
        })) {
            assertFalse(script.withdrawUpkeepItems(config));

            microbot.verify(() -> Microbot.stopPlugin(plugin));
            assertTrue(script.needBanking());
        }
    }

    @Test
    void pendingRetryIsNotSkippedByEatForSpace() {
        when(config.eatFoodForSpace()).thenReturn(true);
        when(config.minFreeSlots()).thenReturn(20);
        inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of(mock(Rs2ItemModel.class)));
        try (MockedConstruction<Rs2InventorySetup> ignored = mockConstruction(Rs2InventorySetup.class, (loader, context) -> {
            when(loader.getInventoryItems()).thenReturn(List.of(mock(InventorySetupsItem.class)));
            when(loader.loadEquipment()).thenReturn(true);
            when(loader.loadInventory()).thenReturn(false);
        })) {
            assertFalse(script.withdrawUpkeepItems(config));

            assertTrue(script.needBanking());
        }
    }

    @Test
    void emptySetupStopsBeforeDepositingGear() {
        try (MockedConstruction<Rs2InventorySetup> loaders = mockConstruction(Rs2InventorySetup.class, (loader, context) -> {
            when(loader.getEquipmentItems()).thenReturn(Collections.emptyList());
            when(loader.getInventoryItems()).thenReturn(Collections.emptyList());
        })) {
            assertFalse(script.withdrawUpkeepItems(config));

            Rs2InventorySetup loader = loaders.constructed().get(0);
            verify(loader, never()).loadEquipment();
            verify(loader, never()).loadInventory();
            microbot.verify(() -> Microbot.stopPlugin(plugin));
            bank.verify(Rs2Bank::depositAll, never());
            assertTrue(script.needBanking());
        }
    }

    @Test
    void setupThatKeepsFailingToLoadStopsInsteadOfWalkingBack() {
        try (MockedConstruction<Rs2InventorySetup> ignored = mockConstruction(Rs2InventorySetup.class, (loader, context) -> {
            when(loader.getEquipmentItems()).thenReturn(List.of(mock(InventorySetupsItem.class)));
            when(loader.loadEquipment()).thenReturn(true);
            when(loader.loadInventory()).thenReturn(false);
        })) {
            for (int attempt = 1; attempt < BankerScript.MAX_FAILED_SETUP_LOADS; attempt++) {
                assertFalse(script.withdrawUpkeepItems(config));
                microbot.verify(() -> Microbot.stopPlugin(any(Plugin.class)), never());
                assertTrue(script.needBanking());
            }

            assertFalse(script.withdrawUpkeepItems(config));

            microbot.verify(() -> Microbot.stopPlugin(plugin));
            assertTrue(script.needBanking());
        }
    }

    @Test
    void successfulLoadResetsTheFailureCount() {
        boolean[] loads = {false, false, true, false, false};
        int[] call = {0};
        try (MockedConstruction<Rs2InventorySetup> ignored = mockConstruction(Rs2InventorySetup.class, (loader, context) -> {
            when(loader.getInventoryItems()).thenReturn(List.of(mock(InventorySetupsItem.class)));
            when(loader.loadEquipment()).thenReturn(true);
            when(loader.loadInventory()).thenAnswer(invocation -> loads[call[0]++]);
        })) {
            for (int i = 0; i < loads.length; i++) {
                inventory.when(Rs2Inventory::isFull).thenReturn(true);
                script.needBanking();
                inventory.when(Rs2Inventory::isFull).thenReturn(false);
                assertEquals(loads[i], script.withdrawUpkeepItems(config));
            }

            microbot.verify(() -> Microbot.stopPlugin(any(Plugin.class)), never());
        }
    }

    @Test
    void stoppedBankVisitSkipsThePoolAtFerox() {
        when(config.usePoolAtFerox()).thenReturn(true);
        microbot.when(Microbot::getConfigManager).thenReturn(mock(ConfigManager.class));
        bank.when(Rs2Bank::walkToBankAndUseBank).thenReturn(true);
        bank.when(Rs2Bank::getNearestBank).thenReturn(BankLocation.FEROX_ENCLAVE);
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedConstruction<Rs2InventorySetup> ignored = mockConstruction(Rs2InventorySetup.class, (loader, context) -> {
                 when(loader.getEquipmentItems()).thenReturn(Collections.emptyList());
                 when(loader.getInventoryItems()).thenReturn(Collections.emptyList());
             })) {
            script.handleBanking();

            microbot.verify(() -> Microbot.stopPlugin(plugin));
            bank.verify(Rs2Bank::getNearestBank, never());
            bank.verify(Rs2Bank::closeBank, never());
        }
    }

    @Test
    void loadedSetupReleasesBankingWithoutStopping() {
        try (MockedConstruction<Rs2InventorySetup> ignored = mockConstruction(Rs2InventorySetup.class, (loader, context) -> {
            when(loader.getInventoryItems()).thenReturn(List.of(mock(InventorySetupsItem.class)));
            when(loader.loadEquipment()).thenReturn(true);
            when(loader.loadInventory()).thenReturn(true);
        })) {
            assertTrue(script.withdrawUpkeepItems(config));

            microbot.verify(() -> Microbot.stopPlugin(any(Plugin.class)), never());
            assertFalse(script.needBanking());
        }
    }
}
