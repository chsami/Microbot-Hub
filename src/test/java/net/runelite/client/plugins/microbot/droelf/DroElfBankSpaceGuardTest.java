package net.runelite.client.plugins.microbot.droelf;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DroElfBankSpaceGuardTest
{
    private static final List<String> KEEP = List.of(
            "coins", "coin pouch", "dodgy necklace", "Cosmic rune", "Crystal shard", "Potato with cheese");

    @Test void banksCoinsAndCrystalShardsSoTheTripFreesSlots()
    {
        final List<String> bankKeep = DroElfScript.bankKeepItems(KEEP, Collections.emptyList());

        assertFalse(bankKeep.contains("coins"));
        assertFalse(bankKeep.contains("Crystal shard"));
        assertEquals(List.of("coin pouch", "dodgy necklace", "Cosmic rune", "Potato with cheese"), bankKeep);
    }

    @Test void keepsLootThePlayerListedInKeepItems()
    {
        final List<String> keep = new java.util.ArrayList<>(KEEP);
        keep.add("Coins");
        final List<String> bankKeep = DroElfScript.bankKeepItems(keep, List.of("Coins"));

        assertTrue(bankKeep.contains("coins"));
        assertTrue(bankKeep.contains("Coins"));
        assertFalse(bankKeep.contains("Crystal shard"));
    }
}
