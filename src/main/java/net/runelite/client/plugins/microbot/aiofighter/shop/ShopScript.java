package net.runelite.client.plugins.microbot.aiofighter.shop;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterPlugin;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.grandexchange.Rs2GrandExchange;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.shop.Rs2Shop;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;
import org.slf4j.event.Level;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;

@Slf4j
public class ShopScript extends Script {
    public static List<ShopItem> shopItems = new ArrayList<>();
    static final int MAX_FAILED_SHOP_ROUNDS = 3;
    private int failedShopRounds = 0;

    static ShopType nextShopType(List<ShopItem> items) {
        for (ShopItem item : items) {
            if (item != null && item.getShopType() == ShopType.SLAYER_SHOP) {
                return ShopType.SLAYER_SHOP;
            }
        }
        return ShopType.GRAND_EXCHANGE;
    }

    static int budgetUnitPrice(ShopType shopType, int gePrice, IntSupplier storePrice) {
        if (shopType == ShopType.GRAND_EXCHANGE) {
            return gePrice > 0 ? (int) (gePrice * 1.1) : Math.max(0, storePrice.getAsInt());
        }
        if (shopType == ShopType.SLAYER_SHOP) {
            return Math.max(0, storePrice.getAsInt());
        }
        return 0;
    }

    static List<ShopItem> settlePurchases(List<ShopItem> queue, Collection<ShopItem> bought, ShopType shopType) {
        queue.removeAll(bought);
        return queue.stream()
                .filter(item -> item != null && item.getShopType() == shopType)
                .collect(Collectors.toList());
    }

    boolean shouldGiveUpShopping(boolean leftUnbought) {
        if (!leftUnbought) {
            failedShopRounds = 0;
            return false;
        }
        failedShopRounds++;
        return failedShopRounds >= MAX_FAILED_SHOP_ROUNDS;
    }

    public boolean run(AIOFighterConfig config) {
        failedShopRounds = 0;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {

                if (!super.run()) {
                    return;
                }
                if (!Microbot.isLoggedIn()) {
                    return;
                }
                if (! AIOFighterPlugin.needShopping) {
                    return;
                }

                int totalCost = 0;
                Map<ShopItem, Integer> gePrices = new HashMap<>();
                log.info("ShopScript: Calculating total cost for shop items.");
                for (ShopItem item : shopItems) {
                    if (item.getShopType() != ShopType.SLAYER_SHOP && item.getShopType() != ShopType.GRAND_EXCHANGE) continue;
                    int gePrice = -1;
                    if (item.getShopType() == ShopType.GRAND_EXCHANGE) {
                        gePrice = Microbot.getRs2ItemManager().getGEPrice(item.getName());
                        if (gePrice > 0) {
                            gePrices.put(item, gePrice);
                        }
                    }
                    int itemPrice = budgetUnitPrice(item.getShopType(), gePrice,
                            () -> Microbot.getRs2ItemManager().getPrice(item.getItemId()));
                    int itemCost = itemPrice * item.getQuantity();
                    log.info("ShopScript: Item: {}, Quantity: {}, Unit Price: {}, Cost: {}",
                            item.getName(), item.getQuantity(), itemPrice, itemCost);
                    totalCost += itemCost;
                }
                log.info("ShopScript: Total cost calculated: {}", totalCost);

                int currentCoins = Rs2Inventory.itemQuantity(ItemID.COINS_995);
                log.info("ShopScript: Current coins in inventory: {}", currentCoins);
                if (totalCost > currentCoins) {
                    log.info("ShopScript: Insufficient coins. Needed: {}, Available: {}", totalCost, currentCoins);
                    if (Rs2Bank.walkToBankAndUseBank()) {
                        int withdrawAmount = (int) (totalCost * 1.5);
                        log.info("ShopScript: Withdrawing {} coins from bank.", withdrawAmount);
                        Rs2Bank.withdrawX(true, ItemID.COINS_995, withdrawAmount);
                        log.info("ShopScript: Waiting for inventory changes after bank withdrawal.");
                        Rs2Inventory.waitForInventoryChanges(5000);
                    } else {
                        log.info("ShopScript: Failed to walk to bank.");
                    }
                }

                ShopType shopType = nextShopType(new ArrayList<>(shopItems));
                switch (shopType) {
                    case SLAYER_SHOP:
                        log.info("ShopScript: Processing SLAYER_SHOP branch.");
                        if (Rs2Slayer.walkToSlayerMaster(config.slayerMaster())) {
                            log.info("ShopScript: Arrived at slayer master: {}", config.slayerMaster().getName());
                            if (Rs2Shop.openShop(config.slayerMaster().getName())) {
                                log.info("ShopScript: Shop opened successfully for slayer master: {}", config.slayerMaster().getName());
                                Rs2Random.waitEx(1800, 300);
                                if (Rs2Shop.isOpen()) {
                                    List<ShopItem> filteredList = new ArrayList<>(shopItems).stream()
                                            .filter(item -> item.getShopType() == ShopType.SLAYER_SHOP)
                                            .collect(Collectors.toList());
                                    for (ShopItem item : filteredList) {
                                        log.info("ShopScript: Attempting to buy item: {} with quantity: {}", item.getName(), item.getQuantity());
                                        if (Rs2Shop.hasMinimumStock(item.getName(), item.getQuantity())) {
                                            log.info("ShopScript: Item {} has minimum stock available. Buying now.", item.getName());
                                            Rs2Shop.buyItemOptimally(item.getName(), item.getQuantity());
                                            Rs2Random.waitEx(1800, 300);
                                        } else {
                                            log.info("ShopScript: Insufficient stock for item: {}", item.getName());
                                        }
                                    }
                                    Rs2Shop.closeShop();
                                    filteredList.removeIf(item -> !Rs2Inventory.contains(item.getName()));
                                    List<ShopItem> unbought = settlePurchases(shopItems, filteredList, ShopType.SLAYER_SHOP);
                                    if (shouldGiveUpShopping(!unbought.isEmpty())) {
                                        giveUpShopping(unbought, config.slayerMaster().getName());
                                        return;
                                    }
                                    AIOFighterPlugin.needShopping = !shopItems.isEmpty();
                                    log.info("ShopScript: SLAYER_SHOP purchases complete. Remaining shop items: {}", shopItems.size());
                                } else {
                                    log.info("ShopScript: Shop interface did not open for slayer master: {}", config.slayerMaster().getName());
                                }
                            } else {
                                log.info("ShopScript: Failed to open shop for slayer master: {}", config.slayerMaster().getName());
                            }
                        } else {
                            log.info("ShopScript: Failed to walk to slayer master: {}", config.slayerMaster().getName());
                        }
                        break;
                    case GRAND_EXCHANGE:
                        log.info("ShopScript: Processing GRAND_EXCHANGE branch.");
                        if (Rs2GrandExchange.walkToGrandExchange()) {
                            log.info("ShopScript: Arrived at Grand Exchange.");
                            if (Rs2GrandExchange.openExchange()) {
                                log.info("ShopScript: Grand Exchange interface opened successfully.");
                                Rs2Random.waitEx(1800, 300);
                                // filtered list
                                List<ShopItem> filteredList = shopItems.stream()
                                        .filter(item -> item.getShopType() == ShopType.GRAND_EXCHANGE)
                                        .collect(Collectors.toList());
                                List<ShopItem> placed = new ArrayList<>();
                                if (!hasFreeSlots()) {
                                    log.info("ShopScript: No free GE slots available.");
                                    if (canFreeUpSlots()) {
                                        log.info("ShopScript: Freeing up GE slots by collecting items to bank.");
                                        Rs2GrandExchange.collectAllToBank();
                                    } else {
                                        log.info("ShopScript: Cannot free up GE slots. Aborting all offers.");
                                        Rs2GrandExchange.abortAllOffers(true);
                                    }
                                }
                                for (ShopItem item : filteredList) {
                                    log.info("ShopScript: Attempting GE purchase for item: {} with quantity: {}", item.getName(), item.getQuantity());
                                    if (!hasFreeSlots()) {
                                        log.info("ShopScript: Checking free GE slots before purchase.");
                                        if (canFreeUpSlots()) {
                                            log.info("ShopScript: Freeing up GE slots before purchase.");
                                            Rs2GrandExchange.collectAllToBank();
                                        } else {
                                            log.info("ShopScript: Unable to free up GE slots.");
                                        }
                                    }
                                    Integer cachedPrice = gePrices.get(item);
                                    int gePrice = cachedPrice != null ? cachedPrice : Microbot.getRs2ItemManager().getGEPrice(item.getName());
                                    int maxPrice = (int) (gePrice * 1.1);
                                    log.info("ShopScript: Buying item: {} at max price: {}", item.getName(), maxPrice);
                                    boolean result = Rs2GrandExchange.buyItem(item.getName(), maxPrice, item.getQuantity());
                                    if (result) {
                                        placed.add(item);
                                        log.info("ShopScript: Successfully placed GE order for {}", item.getName());
                                        Rs2Random.waitEx(1800, 300);
                                    } else {
                                        log.info("ShopScript: Failed to place GE order for {}", item.getName());
                                    }
                                }
                                log.info("ShopScript: Waiting for GE offers to complete.");
                                sleepUntil(Rs2GrandExchange::hasFinishedBuyingOffers,30000);
                                Rs2GrandExchange.collectAllToBank();
                                List<ShopItem> unbought = settlePurchases(shopItems, placed, ShopType.GRAND_EXCHANGE);
                                if (shouldGiveUpShopping(!unbought.isEmpty())) {
                                    giveUpShopping(unbought, "the Grand Exchange");
                                    return;
                                }
                                shopItems.retainAll(unbought);
                                 AIOFighterPlugin.needShopping = !shopItems.isEmpty();
                                log.info("ShopScript: GRAND_EXCHANGE purchases complete. Remaining shop items: {}", shopItems.size());
                            } else {
                                log.info("ShopScript: Failed to open Grand Exchange interface.");
                            }
                        } else {
                            log.info("ShopScript: Failed to walk to Grand Exchange.");
                        }
                        break;
                    default:
                        log.info("ShopScript: Unknown shop type: {}", shopType);
                        break;
                }
            } catch (Exception ex) {
                log.error("ShopScript: Exception occurred - {}", ex.getMessage(), ex);
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    private void giveUpShopping(List<ShopItem> unbought, String source) {
        String items = unbought.stream()
                .map(item -> item.getQuantity() + " x " + item.getName())
                .collect(Collectors.joining(", "));
        Microbot.log("Could not buy " + items + " from " + source
                + " (not enough coins or out of stock). Logging out and stopping.", Level.WARN);
        shopItems.clear();
        AIOFighterPlugin.needShopping = false;
        failedShopRounds = 0;
        Rs2Player.logout();
        Microbot.stopPlugin(Microbot.getPlugin(AIOFighterPlugin.class.getName()));
    }

    @Override
    public void shutdown() {
        super.shutdown();
        failedShopRounds = 0;
         AIOFighterPlugin.needShopping = false;
        shopItems.clear();
        log.info("ShopScript: Shutdown initiated. needShopping flag set to false.");
    }

    private boolean canFreeUpSlots() {
        boolean canFree = Rs2GrandExchange.hasSoldOffer() || Rs2GrandExchange.hasBoughtOffer();
        log.info("ShopScript: Checking if GE slots can be freed up: {}", canFree);
        return canFree;
    }

    private boolean hasFreeSlots() {
        int freeSlots = Rs2GrandExchange.getAvailableSlotsCount();
        log.info("ShopScript: Number of free GE slots: {}", freeSlots);
        return freeSlots > 0;
    }
}
