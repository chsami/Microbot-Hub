package net.runelite.client.plugins.microbot.aiofighter.combat;

import org.junit.jupiter.api.Test;

import static net.runelite.client.plugins.microbot.aiofighter.combat.SlayerBraceletScript.BRACELET_OF_SLAUGHTER;
import static net.runelite.client.plugins.microbot.aiofighter.combat.SlayerBraceletScript.EXPEDITIOUS_BRACELET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class SlayerBraceletScriptTest {

    @Test
    public void noSpareCarriedMeansNothingToEquip() {
        assertNull(SlayerBraceletScript.chooseBracelet(null, false, false));
        assertNull(SlayerBraceletScript.chooseBracelet(BRACELET_OF_SLAUGHTER, false, false));
    }

    @Test
    public void replacesCrumbledBraceletWithTheSameType() {
        assertEquals(BRACELET_OF_SLAUGHTER,
                SlayerBraceletScript.chooseBracelet(BRACELET_OF_SLAUGHTER, true, true));
        assertEquals(EXPEDITIOUS_BRACELET,
                SlayerBraceletScript.chooseBracelet(EXPEDITIOUS_BRACELET, true, true));
    }

    @Test
    public void fallsBackToTheOtherTypeWhenTheLastWornOneHasRunOut() {
        assertEquals(EXPEDITIOUS_BRACELET,
                SlayerBraceletScript.chooseBracelet(BRACELET_OF_SLAUGHTER, false, true));
        assertEquals(BRACELET_OF_SLAUGHTER,
                SlayerBraceletScript.chooseBracelet(EXPEDITIOUS_BRACELET, true, false));
    }

    @Test
    public void withNothingWornBeforeItPrefersSlaughter() {
        assertEquals(BRACELET_OF_SLAUGHTER, SlayerBraceletScript.chooseBracelet(null, true, true));
        assertEquals(EXPEDITIOUS_BRACELET, SlayerBraceletScript.chooseBracelet(null, false, true));
    }

    @Test
    public void recognisesBraceletNamesIgnoringCase() {
        assertTrue(SlayerBraceletScript.isSlayerBracelet("Bracelet of slaughter"));
        assertTrue(SlayerBraceletScript.isSlayerBracelet("expeditious bracelet"));
        assertFalse(SlayerBraceletScript.isSlayerBracelet("Barrows gloves"));
        assertFalse(SlayerBraceletScript.isSlayerBracelet(null));
    }
}
