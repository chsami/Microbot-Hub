package net.runelite.client.plugins.microbot.hunterKabbits;

import net.runelite.api.gameval.ItemID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class HunterKabbitsDropItemsTest {

    @Test
    void dashingDropsFurAndRawKebbit() {
        assertArrayEquals(new int[]{ItemID.HUNTINGBEAST_SPEEDY2_FUR, ItemID.HUNTINGBEAST_SPEEDY2_MEAT},
                HunterKabbitsScript.getDropItemIds(KebbitHunting.DASHING, true));
    }

    @Test
    void dashingKeepsRawKebbitWhenDropIsDisabled() {
        assertArrayEquals(new int[]{ItemID.HUNTINGBEAST_SPEEDY2_FUR},
                HunterKabbitsScript.getDropItemIds(KebbitHunting.DASHING, false));
    }

    @Test
    void spottedAndDarkDropOnlyTheirFur() {
        assertArrayEquals(new int[]{ItemID.HUNTINGBEAST_SPEEDY_FUR},
                HunterKabbitsScript.getDropItemIds(KebbitHunting.SPOTTED, true));
        assertArrayEquals(new int[]{ItemID.HUNTINGBEAST_SILENT_FUR},
                HunterKabbitsScript.getDropItemIds(KebbitHunting.DARK, true));
    }

    @Test
    void barbTailedDropsRawKebbitOnly() {
        assertArrayEquals(new int[]{ItemID.HUNTINGBEAST_BARBED_MEAT},
                HunterKabbitsScript.getDropItemIds(KebbitHunting.BARBTAILED, true));
        assertArrayEquals(new int[]{},
                HunterKabbitsScript.getDropItemIds(KebbitHunting.BARBTAILED, false));
    }
}
