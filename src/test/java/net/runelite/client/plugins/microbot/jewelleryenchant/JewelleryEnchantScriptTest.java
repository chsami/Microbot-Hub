package net.runelite.client.plugins.microbot.jewelleryenchant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JewelleryEnchantScriptTest {

    @Test
    void loopDelayIsAtMostOneGameTick() {
        assertTrue(JewelleryEnchantScript.LOOP_DELAY_MS <= 600);
    }

    @Test
    void firstCastIsNotGated() {
        assertTrue(JewelleryEnchantScript.enchantCooldownElapsed(100, -1));
    }

    @Test
    void itemClickWaitsUntilTheThirdTickWindowOfTheLastEnchant() {
        assertFalse(JewelleryEnchantScript.enchantCooldownElapsed(100, 100));
        assertFalse(JewelleryEnchantScript.enchantCooldownElapsed(101, 100));
        assertTrue(JewelleryEnchantScript.enchantCooldownElapsed(102, 100));
        assertTrue(JewelleryEnchantScript.enchantCooldownElapsed(105, 100));
    }

    @Test
    void tickCounterResetDoesNotBlockCasting() {
        assertTrue(JewelleryEnchantScript.enchantCooldownElapsed(3, 100));
    }
}
