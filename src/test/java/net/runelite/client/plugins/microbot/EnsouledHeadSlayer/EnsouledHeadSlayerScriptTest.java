package net.runelite.client.plugins.microbot.EnsouledHeadSlayer;

import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.item.Rs2EnsouledHead;
import net.runelite.client.plugins.microbot.util.magic.Rs2Spells;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.intThat;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

class EnsouledHeadSlayerScriptTest {

    @Test
    void withdrawsRuneItemIdsForExpertReanimation() {
        try (MockedStatic<Rs2Antiban> ignored = mockStatic(Rs2Antiban.class);
             MockedStatic<Rs2Bank> bank = mockStatic(Rs2Bank.class)) {
            EnsouledHeadSlayerScript script = new EnsouledHeadSlayerScript();

            script.withdrawRunesForSpell(Rs2Spells.EXPERT_REANIMATION);

            bank.verify(() -> Rs2Bank.withdrawX(eq(ItemID.BLOODRUNE), intThat(n -> n >= 28 && n <= 56)));
            bank.verify(() -> Rs2Bank.withdrawX(eq(ItemID.NATURERUNE), intThat(n -> n >= 84 && n <= 168)));
            bank.verify(() -> Rs2Bank.withdrawX(eq(ItemID.SOULRUNE), intThat(n -> n >= 56 && n <= 112)));
            bank.verify(() -> Rs2Bank.withdrawX(eq(8), anyInt()), never());
            bank.verify(() -> Rs2Bank.withdrawX(eq(10), anyInt()), never());
            bank.verify(() -> Rs2Bank.withdrawX(eq(13), anyInt()), never());
        }
    }

    @Test
    void headForNameMatchesInventoryHeadAndSkipsAllInBank() {
        assertEquals(Rs2EnsouledHead.HELLHOUND, EnsouledHeadSlayerScript.headForName("Ensouled hellhound head"));
        assertNull(EnsouledHeadSlayerScript.headForName(Rs2EnsouledHead.ALL_IN_BANK.getName()));
        assertNull(EnsouledHeadSlayerScript.headForName(null));
    }
}
