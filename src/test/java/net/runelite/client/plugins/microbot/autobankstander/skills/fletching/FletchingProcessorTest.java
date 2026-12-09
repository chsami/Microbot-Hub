package net.runelite.client.plugins.microbot.autobankstander.skills.fletching;

import java.util.Arrays;
import java.util.Collections;

import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.autobankstander.skills.fletching.enums.BowType;
import net.runelite.client.plugins.microbot.autobankstander.skills.fletching.enums.CrossbowType;
import net.runelite.client.plugins.microbot.autobankstander.skills.fletching.enums.ShieldType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class FletchingProcessorTest {
    @Test
    void unstrungBowsUseTheKnifeTool() {
        for (BowType bow : BowType.values()) {
            if (bow.getName().endsWith("(u)")) {
                assertEquals(ItemID.KNIFE, bow.getMaterialTwoId(), bow.name());
                assertTrue(FletchingProcessor.isKnife(bow.getMaterialTwoId()), bow.name());
            } else {
                assertEquals(ItemID.BOW_STRING, bow.getMaterialTwoId(), bow.name());
                assertFalse(FletchingProcessor.isKnife(bow.getMaterialTwoId()), bow.name());
            }
        }
    }

    @Test
    void crossbowStocksUseTheKnifeTool() {
        for (CrossbowType crossbow : CrossbowType.values()) {
            assertFalse(crossbow.getMaterialTwoId() == ItemID.BRONZE_KNIFE, crossbow.name());
            if (crossbow.getName().endsWith("stock")) {
                assertEquals(ItemID.KNIFE, crossbow.getMaterialTwoId(), crossbow.name());
            }
        }
    }

    @Test
    void knifeBankingFillsTheRestOfTheInventoryWithLogs() {
        assertEquals(27, FletchingProcessor.logsToWithdrawWithKnife(2000, 1));
        assertEquals(27, FletchingProcessor.logsToWithdrawWithKnife(27, 1));
        assertEquals(5, FletchingProcessor.logsToWithdrawWithKnife(5, 1));
        assertEquals(0, FletchingProcessor.logsToWithdrawWithKnife(0, 1));
    }

    @Test
    void shieldBankingLeavesRoomForTheKnife() {
        for (ShieldType shield : ShieldType.values()) {
            assertEquals(ItemID.KNIFE, shield.getKnifeId(), shield.name());
            int logs = FletchingProcessor.logsToWithdrawWithKnife(2000, shield.getLogsRequired());
            assertTrue(logs + 1 <= 28, shield.name());
            assertEquals(0, logs % shield.getLogsRequired(), shield.name());
        }
        assertEquals(26, FletchingProcessor.logsToWithdrawWithKnife(2000, 2));
        assertEquals(4, FletchingProcessor.logsToWithdrawWithKnife(5, 2));
        assertEquals(0, FletchingProcessor.logsToWithdrawWithKnife(1, 2));
    }

    @Test
    void prefersAnExactOptionOverAPartialMatch() {
        assertEquals(1, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Shortbow (u)", "Shortbow"), "Shortbow"));
        assertEquals(2, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Magic longbow (u)", "Magic shortbow (u)", "Longbow (u)"), "Longbow (u)"));
    }

    @Test
    void unmatchedMakeMenuMessageSaysTheScriptStops() {
        String message = FletchingProcessor.unmatchedMakeMenuMessage(
            "Wood stock", Arrays.asList("Arrow shafts", "Shortbow (u)"));
        assertEquals("Could not find 'Wood stock' in the make menu (options: Arrow shafts, Shortbow (u)). "
            + "Stopping. Please report this item to the plugin author.", message);
    }

    @Test
    void picksTheOnlyMakeOptionWhenTheLabelDiffersFromTheGameName() {
        assertEquals(0, FletchingProcessor.findMakeOptionIndex(
            Collections.singletonList("Dragonstone bolts"), "Dragonstone rune bolts"));
    }

    @Test
    void picksTheMatchingOptionAmongSeveralProducts() {
        assertEquals(2, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Arrow shafts", "Oak shortbow (u)", "Oak longbow (u)", "Oak stock", "Oak shield"),
            "Oak longbow (u)"));
    }

    @Test
    void doesNotGuessAmongSeveralProductsWithoutAMatch() {
        assertEquals(-1, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Arrow shafts", "Shortbow (u)", "Longbow (u)"), "", "Wood stock"));
        assertEquals(-1, FletchingProcessor.findMakeOptionIndex(Collections.emptyList(), "Dragonstone rune bolts"));
    }

    @Test
    void woodenStockMatchesTheNormalLogsMenu() {
        assertEquals("Wooden stock", CrossbowType.WOOD_STOCK.getName());
        assertEquals(3, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Arrow shafts", "Shortbow (u)", "Longbow (u)", "Wooden stock", "Javelin shafts"),
            "", CrossbowType.WOOD_STOCK.getName()));
    }

    @Test
    void prefersTheGameItemNameOverThePanelLabel() {
        assertEquals(1, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Arrow shafts", "Wooden stock", "Shortbow (u)"), "Wooden stock", "Wood stock"));
        assertEquals(1, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Ruby bolts", "Dragonstone bolts"), "Dragonstone bolts", "Dragonstone rune bolts"));
    }

    @Test
    void fallsBackToThePanelLabelWhenTheGameNameIsUnavailable() {
        assertEquals(2, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Arrow shafts", "Oak shortbow (u)", "Oak longbow (u)"), "", "Oak longbow (u)"));
        assertEquals(2, FletchingProcessor.findMakeOptionIndex(
            Arrays.asList("Arrow shafts", "Oak shortbow (u)", "Oak longbow (u)"), null, "Oak longbow (u)"));
    }
}
