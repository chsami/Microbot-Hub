package net.runelite.client.plugins.microbot.aiofighter.shop;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public final class ShopScriptTest {

    private static final ShopItem SALT = new ShopItem("Bag of salt", 50, 4161, ShopType.SLAYER_SHOP);
    private static final ShopItem WATERSKIN = new ShopItem("Waterskin(4)", 5, 1823, ShopType.GRAND_EXCHANGE);

    @Test
    void slayerItemsAreBoughtAtTheSlayerShop() {
        assertEquals(ShopType.SLAYER_SHOP, ShopScript.nextShopType(Collections.singletonList(SALT)));
    }

    @Test
    void mixedQueueServesTheSlayerShopFirst() {
        assertEquals(ShopType.SLAYER_SHOP, ShopScript.nextShopType(Arrays.asList(WATERSKIN, SALT)));
    }

    @Test
    void grandExchangeOnlyQueueStaysOnTheGrandExchange() {
        assertEquals(ShopType.GRAND_EXCHANGE, ShopScript.nextShopType(Collections.singletonList(WATERSKIN)));
        assertEquals(ShopType.GRAND_EXCHANGE, ShopScript.nextShopType(Collections.emptyList()));
    }

    @Test
    void grandExchangeItemsAreBudgetedAtTheBidPrice() {
        assertEquals(110, ShopScript.budgetUnitPrice(ShopType.GRAND_EXCHANGE, 100, () -> 30));
    }

    @Test
    void failedGrandExchangeLookupFallsBackToStorePrice() {
        assertEquals(30, ShopScript.budgetUnitPrice(ShopType.GRAND_EXCHANGE, -1, () -> 30));
        assertEquals(0, ShopScript.budgetUnitPrice(ShopType.GRAND_EXCHANGE, -1, () -> -1));
    }

    @Test
    void slayerShopPriceIsNeverNegative() {
        assertEquals(25, ShopScript.budgetUnitPrice(ShopType.SLAYER_SHOP, -1, () -> 25));
        assertEquals(0, ShopScript.budgetUnitPrice(ShopType.SLAYER_SHOP, -1, () -> -1));
    }

    @Test
    void givesUpAfterThreeFailedShopRoundsInARow() {
        ShopScript script = new ShopScript();
        assertFalse(script.shouldGiveUpShopping(true));
        assertFalse(script.shouldGiveUpShopping(true));
        assertTrue(script.shouldGiveUpShopping(true));
    }

    @Test
    void successfulShopRoundResetsTheFailureCount() {
        ShopScript script = new ShopScript();
        assertFalse(script.shouldGiveUpShopping(true));
        assertFalse(script.shouldGiveUpShopping(true));
        assertFalse(script.shouldGiveUpShopping(false));
        assertFalse(script.shouldGiveUpShopping(true));
        assertFalse(script.shouldGiveUpShopping(true));
        assertTrue(script.shouldGiveUpShopping(true));
    }

    @Test
    void failedGrandExchangeBuyStaysQueued() {
        List<ShopItem> queue = new ArrayList<>(Collections.singletonList(WATERSKIN));
        List<ShopItem> unbought = ShopScript.settlePurchases(queue, Collections.emptyList(), ShopType.GRAND_EXCHANGE);
        assertEquals(Collections.singletonList(WATERSKIN), unbought);
        assertEquals(Collections.singletonList(WATERSKIN), queue);
    }

    @Test
    void placedGrandExchangeBuyIsRemovedFromTheQueue() {
        List<ShopItem> queue = new ArrayList<>(Collections.singletonList(WATERSKIN));
        List<ShopItem> unbought = ShopScript.settlePurchases(queue, Collections.singletonList(WATERSKIN), ShopType.GRAND_EXCHANGE);
        assertTrue(unbought.isEmpty());
        assertTrue(queue.isEmpty());
    }

    @Test
    void settlingOneShopLeavesTheOtherShopsItemsQueued() {
        List<ShopItem> queue = new ArrayList<>(Arrays.asList(SALT, WATERSKIN));
        List<ShopItem> unbought = ShopScript.settlePurchases(queue, Collections.singletonList(SALT), ShopType.SLAYER_SHOP);
        assertTrue(unbought.isEmpty());
        assertEquals(Collections.singletonList(WATERSKIN), queue);
    }
}
