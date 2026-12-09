package net.runelite.client.plugins.microbot.woodcutting;

import net.runelite.client.plugins.microbot.util.grounditem.LootingParameters;
import net.runelite.client.plugins.microbot.util.skills.fletching.data.FletchingItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AutoWoodcuttingLootingTest {

    private static final String DEFAULT_ITEMS_TO_BANK = "logs,sturdy beehive parts,petal garland,golden pheasant egg,pheasant tail feathers,fox whistle,key,nest,fruit";

    private static AutoWoodcuttingScript script() {
        return mock(AutoWoodcuttingScript.class, CALLS_REAL_METHODS);
    }

    private static AutoWoodcuttingConfig config(boolean lootNests, boolean lootSeeds, boolean lootMyItemsOnly) {
        AutoWoodcuttingConfig config = mock(AutoWoodcuttingConfig.class);
        when(config.lootBirdNests()).thenReturn(lootNests);
        when(config.lootSeeds()).thenReturn(lootSeeds);
        when(config.lootMyItemsOnly()).thenReturn(lootMyItemsOnly);
        when(config.itemsToBank()).thenReturn(DEFAULT_ITEMS_TO_BANK);
        when(config.fletchingType()).thenReturn(FletchingItem.ARROW_SHAFT);
        return config;
    }

    private static LootingParameters paramsFor(List<LootingParameters> params, String name) {
        return params.stream()
                .filter(p -> p.getNames().length == 1 && p.getNames()[0].equals(name))
                .findFirst()
                .orElseThrow(AssertionError::new);
    }

    @Test
    void seedsAreOnlyLootedWhenOwnedEvenWithLootMyItemsOnlyOff() {
        List<LootingParameters> params = script().lootingParameters(config(true, true, false));

        assertEquals(2, params.size());
        LootingParameters seeds = paramsFor(params, "seed");
        assertTrue(seeds.isAntiLureProtection());
        assertArrayEquals(new String[]{"seed"}, seeds.getNames());
    }

    @Test
    void nestsFollowLootMyItemsOnlySetting() {
        assertFalse(paramsFor(script().lootingParameters(config(true, true, false)), "nest").isAntiLureProtection());
        assertTrue(paramsFor(script().lootingParameters(config(true, true, true)), "nest").isAntiLureProtection());
    }

    @Test
    void nothingIsLootedWhenBothOptionsAreOff() {
        assertTrue(script().lootingParameters(config(false, false, false)).isEmpty());
    }

    @Test
    void seedsAreNotLootedWhenLootSeedsIsOff() {
        List<LootingParameters> params = script().lootingParameters(config(true, false, false));

        assertEquals(1, params.size());
        assertArrayEquals(new String[]{"nest"}, params.get(0).getNames());
    }

    private static boolean banks(AutoWoodcuttingConfig config, String itemName) {
        AutoWoodcuttingScript script = script();
        return script.shouldBank(config, script.bankItemNames(config), itemName);
    }

    @Test
    void lootedSeedsAreBankedWithDefaultItemsToBank() {
        AutoWoodcuttingConfig config = config(true, true, false);

        assertTrue(banks(config, "Maple seed"));
        assertTrue(banks(config, "Apple tree seed"));
        assertTrue(banks(config, "Potato seeds"));
        assertTrue(banks(config, "Willow logs"));
        assertTrue(banks(config, "Bird nest"));
        assertTrue(banks(config, "Arrow shaft"));
    }

    @Test
    void seedToolsAndTeleportsAreNotBanked() {
        AutoWoodcuttingConfig config = config(true, true, false);

        assertFalse(banks(config, "Seed box"));
        assertFalse(banks(config, "Open seed box"));
        assertFalse(banks(config, "Seed dibber"));
        assertFalse(banks(config, "Royal seed pod"));
        assertFalse(banks(config, "Oak seedling"));
    }

    @Test
    void seedsAreNotBankedWhenLootSeedsIsOff() {
        assertFalse(banks(config(true, false, false), "Maple seed"));
    }
}
