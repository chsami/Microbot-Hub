package net.runelite.client.plugins.microbot.qualityoflife.scripts;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AutoItemDropperFilterTest {
    @Test
    void parseTrimsEachEntryAndDropsBlanks() {
        assertEquals(Arrays.asList("logs", "oak logs"), AutoItemDropperScript.parseItemNames(" Logs, Oak logs ,, "));
    }

    @Test
    void parseBlankListIsEmpty() {
        assertTrue(AutoItemDropperScript.parseItemNames("").isEmpty());
        assertTrue(AutoItemDropperScript.parseItemNames(" , ").isEmpty());
        assertTrue(AutoItemDropperScript.parseItemNames(null).isEmpty());
    }

    @Test
    void includeModeDropsOnlyListedItems() {
        Predicate<Rs2ItemModel> filter = AutoItemDropperScript.dropFilter(AutoItemDropperScript.parseItemNames("Logs, Oak logs"), false);
        assertTrue(filter.test(item("Oak logs")));
        assertTrue(filter.test(item("Logs")));
        assertFalse(filter.test(item("Knife")));
        assertFalse(filter.test(item(null)));
    }

    @Test
    void excludeModeKeepsListedItems() {
        List<String> keep = AutoItemDropperScript.parseItemNames("knife, feather");
        Predicate<Rs2ItemModel> filter = AutoItemDropperScript.dropFilter(keep, true);
        assertFalse(filter.test(item("Knife")));
        assertFalse(filter.test(item("Feather")));
        assertFalse(filter.test(item(null)));
        assertTrue(filter.test(item("Logs")));
    }

    private static Rs2ItemModel item(String name) {
        Rs2ItemModel model = mock(Rs2ItemModel.class);
        when(model.getName()).thenReturn(name);
        return model;
    }
}
