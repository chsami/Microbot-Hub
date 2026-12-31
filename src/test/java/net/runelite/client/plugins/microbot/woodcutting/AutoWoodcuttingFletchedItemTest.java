package net.runelite.client.plugins.microbot.woodcutting;

import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.skills.fletching.Rs2Fletching;
import net.runelite.client.plugins.microbot.util.skills.fletching.data.FletchingItem;
import net.runelite.client.plugins.microbot.woodcutting.enums.WoodcuttingPrimaryAction;
import net.runelite.client.plugins.microbot.woodcutting.enums.WoodcuttingScriptState;
import net.runelite.client.plugins.microbot.woodcutting.enums.WoodcuttingSecondaryAction;
import net.runelite.client.plugins.microbot.woodcutting.enums.WoodcuttingTree;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class AutoWoodcuttingFletchedItemTest {

    private static AutoWoodcuttingScript script(WoodcuttingTree tree) throws Exception {
        AutoWoodcuttingScript script = new AutoWoodcuttingScript(null);
        Field activeTree = AutoWoodcuttingScript.class.getDeclaredField("activeTree");
        activeTree.setAccessible(true);
        activeTree.set(script, tree);
        script.woodcuttingScriptState = WoodcuttingScriptState.RESETTING;
        return script;
    }

    private static AutoWoodcuttingConfig config(FletchingItem item, WoodcuttingSecondaryAction secondaryAction) {
        AutoWoodcuttingConfig config = mock(AutoWoodcuttingConfig.class);
        when(config.primaryAction()).thenReturn(WoodcuttingPrimaryAction.FLETCH);
        when(config.secondaryAction()).thenReturn(secondaryAction);
        when(config.fletchingType()).thenReturn(item);
        when(config.itemsToBank()).thenReturn("logs");
        return config;
    }

    private static void assertFletches(WoodcuttingTree tree, String expectedItem) throws Exception {
        AutoWoodcuttingScript script = script(tree);
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Fletching> fletching = mockStatic(Rs2Fletching.class)) {
            fletching.when(Rs2Fletching::hasKnife).thenReturn(true);
            inventory.when(() -> Rs2Inventory.count(tree.getLogID())).thenReturn(27, 0);
            fletching.when(() -> Rs2Fletching.fletchItems(tree.getLogID(), expectedItem, "All")).thenReturn(true);

            script.resetInventory(config(FletchingItem.ARROW_SHAFT, WoodcuttingSecondaryAction.NONE));

            fletching.verify(() -> Rs2Fletching.fletchItems(tree.getLogID(), expectedItem, "All"));
            assertEquals(WoodcuttingScriptState.WOODCUTTING, script.woodcuttingScriptState);
        }
    }

    @Test
    void blisterwoodLogsAreFletchedIntoStakes() throws Exception {
        assertFletches(WoodcuttingTree.BLISTERWOOD, "stake");
    }

    @Test
    void otherLogsUseTheConfiguredFletchingType() throws Exception {
        assertFletches(WoodcuttingTree.YEW, "arrow shaft");
    }

    @Test
    void stakesAreBankedOnlyForBlisterwood() throws Exception {
        AutoWoodcuttingConfig config = config(FletchingItem.LONG, WoodcuttingSecondaryAction.BANK);
        AutoWoodcuttingScript blisterwood = script(WoodcuttingTree.BLISTERWOOD);
        AutoWoodcuttingScript yew = script(WoodcuttingTree.YEW);

        List<String> blisterwoodItems = blisterwood.bankItemNames(config);
        List<String> yewItems = yew.bankItemNames(config);

        assertTrue(blisterwood.shouldBank(config, blisterwoodItems, "Blisterwood stake"));
        assertFalse(yew.shouldBank(config, yewItems, "Blisterwood stake"));
        assertTrue(yew.shouldBank(config, yewItems, "Yew longbow (u)"));
    }

    @Test
    void stakesAreDroppedWithoutStringing() throws Exception {
        AutoWoodcuttingScript script = script(WoodcuttingTree.BLISTERWOOD);
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Fletching> fletching = mockStatic(Rs2Fletching.class)) {
            fletching.when(Rs2Fletching::hasKnife).thenReturn(true);
            inventory.when(() -> Rs2Inventory.contains("bow string")).thenReturn(true);

            script.resetInventory(config(FletchingItem.LONG, WoodcuttingSecondaryAction.STRING_AND_DROP));

            fletching.verify(() -> Rs2Fletching.stringBows(anyString()), never());
            fletching.verify(() -> Rs2Fletching.dropFletchedItems("stake"));
        }
    }
}
