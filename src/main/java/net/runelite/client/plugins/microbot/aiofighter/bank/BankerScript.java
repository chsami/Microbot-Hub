package net.runelite.client.plugins.microbot.aiofighter.bank;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ItemComposition;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterPlugin;
import net.runelite.client.plugins.microbot.aiofighter.enums.State;
import net.runelite.client.plugins.microbot.aiofighter.shop.ShopItem;
import net.runelite.client.plugins.microbot.aiofighter.shop.ShopScript;
import net.runelite.client.plugins.microbot.aiofighter.shop.ShopType;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.inventorysetups.MInventorySetupsPlugin;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.misc.Rs2Food;
import net.runelite.client.plugins.microbot.util.misc.Rs2Potion;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.slf4j.event.Level;

import javax.inject.Inject;
import java.util.*;
import java.util.concurrent.TimeUnit;


@Slf4j
public class BankerScript extends Script {
    AIOFighterConfig config;


    boolean initialized = false;
    public static boolean inventorySetupChanged = false;
    private static boolean bankingTriggered = false;
    private static String missingSetupWarned = null;
    static final int MAX_FAILED_SETUP_LOADS = 3;
    private int failedSetupLoads = 0;
    @Inject
    private MInventorySetupsPlugin inventorySetupsPlugin;

    public boolean run(AIOFighterConfig config) {
        this.config = config;
        bankingTriggered = false;
        inventorySetupChanged = false;
        failedSetupLoads = 0;
        this.inventorySetupsPlugin = Microbot.getPluginManager().getPlugins().stream()
                .filter(plugin -> plugin instanceof MInventorySetupsPlugin)
                .map(plugin -> (MInventorySetupsPlugin) plugin)
                .findFirst()
                .orElse(null);
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if(!super.run()) return;
                WorldPoint playerLocation = Rs2Player.getWorldLocation();
                if (playerLocation == null) return;
                if (config.bank() && needBanking() && !AIOFighterPlugin.needShopping) {
                    if(handleBanking()){
                        Microbot.log("Banking handled successfully.");
                    }
                } else if (!needBanking() &&
                        config.centerLocation().distanceTo(playerLocation) > config.attackRadius() &&
                        !config.centerLocation().equals(new WorldPoint(0, 0, 0))) {

                    boolean shouldWalk = false;

                    if (config.slayerMode()) {
                        Map<Integer,Integer> missingIds = Rs2Walker.getMissingTransportItemIdsWithQuantities(
                                Rs2Walker.getTransportsForDestination(config.centerLocation(),true));
                        if (!missingIds.isEmpty()) {
                            Microbot.log("Missing items: " + missingIds);
                            shouldWalk = handleTeleports(missingIds);
                            Microbot.log("Should walk(Slayer Mode): " + shouldWalk);
                        }
                        else shouldWalk = true;
                    }
                    else {
                        shouldWalk = true;
                        Microbot.log("Should walk: " + shouldWalk);
                    }

                    if (shouldWalk && Rs2Bank.closeBank()) {
                         AIOFighterPlugin.setState(State.WALKING);
                        Microbot.log("Walking to center location: " + config.centerLocation());
                        if (Rs2Walker.walkTo(config.centerLocation())) {
                             AIOFighterPlugin.setState(State.IDLE);

                        }
                    }
                } else if (canReleaseToIdle(AIOFighterPlugin.getState()) && !needBanking() && !AIOFighterPlugin.needShopping) {
                    if (Rs2Bank.closeBank()) {
                        AIOFighterPlugin.setState(State.IDLE);
                    }
                }
            } catch (Exception ex) {
                Microbot.logStackTrace(this.getClass().getSimpleName(), ex);
            }
        }, 0, 2000, TimeUnit.MILLISECONDS);
        return true;
    }

    static boolean canReleaseToIdle(State state) {
        return state == State.BANKING || state == State.WALKING;
    }

    /**
     * Returns true if the player needs to bank (e.g., missing potions, full inventory).
     */
    public boolean needBanking() {
        if(config.currentInventorySetup() == null){
            if(config.defaultInventorySetup() != null) {
                AIOFighterPlugin.setCurrentSlayerInventorySetup(config.defaultInventorySetup());
            }
        }        
        if(!config.bank()){
            return false;
        }

        if(bankingTriggered) {
            return true;
        }

        // Don't bank if we can eat food for space instead
        if (config.eatFoodForSpace() &&
            Rs2Inventory.emptySlotCount() <= config.minFreeSlots() &&
            !Rs2Inventory.getInventoryFood().isEmpty()) {
            // Food available to make space - let EatForSpaceScript handle it
            return false;
        }

        // (1) If inventory is full, we need to bank
        if (Rs2Inventory.isFull()) {
            Microbot.log("Inventory is full, triggering banking.");
            bankingTriggered = true;
            Rs2Inventory.waitForInventoryChanges(2000);
            return true;
        }

        // (2) If there are too few empty slots, missing slayer items, or the inventory setup changed
        if ((Rs2Inventory.emptySlotCount() <= config.minFreeSlots() && config.bank()) || needSlayerItems() || inventorySetupChanged) {
            Microbot.log("Low free slots, missing slayer items, or inventory setup changed, triggering banking.");
            bankingTriggered = true;
            return true;
        }
        
        if (!hasRestockSetup(config)) {
            return false;
        }

        String setupName = null;
        if (config.slayerMode()) {
            if (config.currentInventorySetup() != null) {
                setupName = config.currentInventorySetup().getName();
            }
        } else {
            if (config.inventorySetup() != null && config.useInventorySetup()) {
                setupName = config.inventorySetup().getName();
            }
        }

        if (setupName == null || !config.useInventorySetup()) {
            Microbot.log("Inventory setup is disabled, skipping banking.");
            return false;
        }
        
        if (!isSetupAvailable(setupName)) {
            return false;
        }

        Rs2InventorySetup inventorySetup = new Rs2InventorySetup(setupName, mainScheduledFuture);

        // (3) If food is required but not available
        if (needsFood(inventorySetup)) {
            Microbot.log("Food required but not available, triggering banking.");
            return true;
        }

        // (4) For each potion type, check if the setup requires it and if the player is missing it
        if (needsPotion(inventorySetup, Rs2Potion.getPrayerPotionsVariants())) {
            Microbot.log("Prayer potion required but not available, triggering banking.");
            return true;
        }
        if (needsPotion(inventorySetup, Rs2Potion.getRangePotionsVariants())) {
            Microbot.log("Range potion required but not available, triggering banking.");
            return true;
        }
        if (needsPotion(inventorySetup, Rs2Potion.getCombatPotionsVariants())) {
            Microbot.log("Combat potion required but not available, triggering banking.");
            return true;
        }
        if (needsPotion(inventorySetup, Rs2Potion.getMagicPotionsVariants())) {
            Microbot.log("Magic potion required but not available, triggering banking.");
            return true;
        }
        if (needsPotion(inventorySetup, Collections.singletonList(Rs2Potion.getStaminaPotion()))) {
            Microbot.log("Stamina potion required but not available, triggering banking.");
            return true;
        }
        if (needsPotion(inventorySetup, Rs2Potion.getRestoreEnergyPotionsVariants())) {
            Microbot.log("Restore energy potion required but not available, triggering banking.");
            return true;
        }
        if (needsPotion(inventorySetup, Rs2Potion.getAntiPoisonVariants())) {
            Microbot.log("Anti-poison potion required but not available, triggering banking.");
            return true;
        }
        if (needsPotion(inventorySetup, Rs2Potion.getAntifirePotionsVariants())) {
            Microbot.log("Antifire potion required but not available, triggering banking.");
            return true;
        }

        return false;
    }


    private boolean isSetupAvailable(String setupName) {
        List<InventorySetup> setups = MInventorySetupsPlugin.getInventorySetups();
        List<String> names = new ArrayList<>();
        if (setups != null) {
            for (InventorySetup setup : setups) {
                if (setup != null) {
                    names.add(setup.getName());
                }
            }
        }
        if (isSetupResolvable(names, setupName)) {
            missingSetupWarned = null;
            return true;
        }
        if (!setupName.equals(missingSetupWarned)) {
            missingSetupWarned = setupName;
            Microbot.log("Inventory setup " + setupName + " not found; reselect it in AIO Fighter config");
        }
        return false;
    }

    static boolean hasRestockSetup(AIOFighterConfig config) {
        if (config.slayerMode()) {
            return config.currentInventorySetup() != null;
        }
        return config.useInventorySetup() && config.inventorySetup() != null;
    }

    public static boolean setupRestocksFood(Collection<InventorySetup> setups, String setupName) {
        if (setups == null || setupName == null) {
            return false;
        }
        InventorySetup setup = findSetupByName(setups, setupName);
        if (setup == null) {
            setup = setups.stream()
                    .filter(Objects::nonNull)
                    .filter(candidate -> "default".equals(candidate.getName()))
                    .findFirst()
                    .orElse(null);
        }
        if (setup == null || setup.getInventory() == null) {
            return false;
        }
        Set<Integer> foodIds = Rs2Food.getIds();
        return setup.getInventory().stream()
                .anyMatch(item -> item != null && item.getId() != -1 && foodIds.contains(item.getId()));
    }

    static boolean isSetupResolvable(Collection<String> setupNames, String setupName) {
        if (setupNames == null || setupName == null) {
            return false;
        }
        return setupNames.stream()
                .filter(Objects::nonNull)
                .anyMatch(name -> name.equalsIgnoreCase(setupName) || name.equals("default"));
    }

    static InventorySetup findSetupByName(Collection<InventorySetup> setups, String setupName) {
        if (setups == null || setupName == null) {
            return null;
        }
        return setups.stream()
                .filter(Objects::nonNull)
                .filter(setup -> setupName.equalsIgnoreCase(setup.getName()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Checks if the given setup requires any variant of a specific potion but the player does not have it.
     */
    private static boolean needsPotion(Rs2InventorySetup setup, List<String> potionVariants)
    {
        // If the setup doesn't contain any of these variants, no need to bank for them
        if (!setupHasPotion(setup, potionVariants))
        {
            return false;
        }
        // The setup does require it; if we don't have it, we need to bank
        return !Rs2Inventory.hasItem(potionVariants.toArray(String[]::new));
    }

    /**
     * Checks if the given setup has any item matching any of the given potion variants.
     */
    private static boolean setupHasPotion(Rs2InventorySetup setup, List<String> potionVariants)
    {
        return setup.getInventoryItems().stream().anyMatch(item ->
        {
            if (item.getName() == null)
            {
                return false;
            }
            // Strip off any "(x doses)" part
            String itemBaseName = item.getName().split("\\(")[0].trim().toLowerCase(Locale.ENGLISH);

            // Check if that base name matches any potion variant
            return potionVariants.stream().anyMatch(variant ->
            {
                String variantLower = variant.toLowerCase(Locale.ENGLISH);
                return variantLower.contains(itemBaseName);
            });
        });
    }

    // check if we need food
    private static boolean needsFood(Rs2InventorySetup setup)
    {
        // if setup doesn't have any food, no need to bank for it
        if (!setupHasFood(setup))
        {
            return false;
        }
        // setup does require food; if we don't have it, we need to bank
        return Rs2Inventory.getInventoryFood().isEmpty();
    }

    // check if setup has any food
    private static boolean setupHasFood(Rs2InventorySetup setup)
    {
        return setup.getInventoryItems().stream().anyMatch(item ->
        {
            if (item.getName() == null)
            {
                return false;
            }
            // get id of the item
            int itemId = item.getId();
            return
                    Rs2Food.getIds().contains(itemId);
        });
    }

    public boolean hasSlayerItems() {
        // If the current slayer task does not have a weakness, return true.
        if (!config.slayerHasTaskWeakness()) {
            return true;
        }
        boolean result = Rs2Inventory.contains(config.slayerTaskWeaknessItem());
        if (!result) {
            Microbot.log("hasSlayerItems(): Missing slayer task weakness item from inventory.");
        }
        return result;
    }


    public boolean hasProtectiveSlayerEquipment() {
        String needed = Rs2Slayer.getSlayerTaskProtectiveEquipment();

        if (!requiresProtectiveEquipment(needed)) {
            return true;
        }

        if (isBypassedBySlayerHelmet(needed)
                && Rs2Equipment.isWearing("Slayer helmet")) {
            return true;
        }

        // check if the needed item is "Rock hammer" or "Rock thrownhammer", if so, check if the player has it in inventory
        if (needed.equals("Rock hammer") || needed.equals("Rock thrownhammer")) {
            if (Rs2Inventory.contains(needed)) {
                return true;
            } else {
                Microbot.log("hasProtectiveSlayerEquipment(): Missing " + needed + " in inventory.");
                return false;
            }
        }

        boolean result = Rs2Equipment.isWearing(needed);
        if (!result) {
            Microbot.log("hasProtectiveSlayerEquipment(): Missing " + needed);
        }
        return result;
    }

    static boolean requiresProtectiveEquipment(String needed) {
        return needed != null && !"None".equals(needed);
    }

    static boolean isBypassedBySlayerHelmet(String item) {
        if (item == null) {
            return false;
        }
        switch (item) {
            case "Earmuffs":
            case "Facemask":
            case "Nose peg":
            case "Spiny helmet":
            case "Reinforced goggles":
                return true;
            default:
                return false;
        }
    }


    public boolean needDesertProtection() {
        boolean result = config.slayerLocation().contains("Desert")
                && !Rs2Inventory.contains(ItemID.WATER_SKIN4, ItemID.WATER_SKIN3, ItemID.WATER_SKIN2, ItemID.WATER_SKIN1);
        if (result) {
            Microbot.log("needDesertProtection(): In a Desert slayer location but missing watertskins.");
        }
        return result;
    }

    public boolean needProtectiveSlayerEquipment() {
        boolean result = config.slayerMode() && Rs2Slayer.hasSlayerTask() && !hasProtectiveSlayerEquipment();
        if (result) {
            Microbot.log("needProtectiveSlayerEquipment(): In slayer mode but missing protective equipment.");
        }
        return result;
    }

    public boolean needSlayerItems() {
        boolean result = config.slayerMode()
                && (!hasSlayerItems() || needDesertProtection() || needProtectiveSlayerEquipment());
        if (result) {
            Microbot.log("needSlayerItems(): Banking triggered due to slayer item deficiency or equipment issues.");
        }
        return result;
    }




    public boolean withdrawUpkeepItems(AIOFighterConfig config) {
        // Always empty special bags when banking
        Rs2Bank.depositLootingBag();
        Rs2Bank.emptyGemBag();
        Rs2Bank.emptyHerbSack();
        Rs2Bank.emptySeedBox();
        
        if (config.useInventorySetup() || config.slayerMode()) {
            String setupName = null;
            if (config.slayerMode() && config.currentInventorySetup() != null) {
                setupName = config.currentInventorySetup().getName();
            } else if (!config.slayerMode() && config.inventorySetup() != null) {
                setupName = config.inventorySetup().getName();
            }
            
            if (setupName == null) {
                Microbot.log("Cannot load inventory setup - null setup name");
                depositAllAndReleaseBanking();
                return true;
            }

            if (!Rs2Bank.isOpen()) {
                Microbot.log("Bank didn't open, returning.");
                return true;
            }
            if (!isSetupAvailable(setupName)) {
                depositAllAndReleaseBanking();
                return true;
            }
            Rs2InventorySetup inventorySetup = new Rs2InventorySetup(setupName, mainScheduledFuture);
            if (!hasSetupItems(inventorySetup)) {
                stopAtBank("Inventory setup '" + setupName + "' is empty (no gear or items). Fill it in the Inventory Setups panel or choose a different setup in the AIO Fighter config, then start again. AIO Fighter stopped so your worn gear stays on.");
                return false;
            }
            Microbot.log("Loading equipment for: " + setupName);
            if (!inventorySetup.loadEquipment() || !inventorySetup.loadInventory()) {
                if (Microbot.pauseAllScripts.get()) {
                    stopAtBank("Your bank is missing an item from inventory setup '" + setupName + "' (the 'bank short' or 'missing gear' line above names it), so AIO Fighter stopped at the bank. Restock that item or remove it from the setup, then start AIO Fighter again. Some of your gear may be in the bank.");
                    return false;
                }
                failedSetupLoads++;
                if (failedSetupLoads >= MAX_FAILED_SETUP_LOADS) {
                    stopAtBank("Could not load inventory setup '" + setupName + "' after " + MAX_FAILED_SETUP_LOADS + " tries, so AIO Fighter stopped at the bank. Check the log lines above: if one says 'bank short' or 'missing gear', restock that item or remove it from the setup. Otherwise open the bank once yourself and start AIO Fighter again. Some of your gear may be in the bank.");
                } else {
                    Microbot.log("Could not load inventory setup '" + setupName + "' (attempt " + failedSetupLoads + " of " + MAX_FAILED_SETUP_LOADS + "), trying again.", Level.WARN);
                }
                return false;
            }
            failedSetupLoads = 0;

            bankingTriggered = false;



            if(needSlayerItems()){
                if (config.slayerHasTaskWeakness()) {
                    if (Rs2Bank.hasBankItem(config.slayerTaskWeaknessItem())) {
                        Rs2ItemModel item = Rs2Bank.getBankItem(config.slayerTaskWeaknessItem());
                        if(Rs2Bank.hasBankItem(config.slayerTaskWeaknessItem(), item.isStackable() ? Rs2Slayer.getSlayerTaskSize() : 1,false)) {
                            Rs2Bank.withdrawX(true, config.slayerTaskWeaknessItem(), item.isStackable() ? Rs2Slayer.getSlayerTaskSize() : 1);
                        }
                        else {
                            ItemComposition itemComp = Microbot.getRs2ItemManager().getItemComposition(Rs2Slayer.getSlayerTaskWeakness());
                            boolean isGeItem = itemComp.getId() == ItemID.SHANTAY_PASS;
                            ShopScript.shopItems.add(new ShopItem(config.slayerTaskWeaknessItem(), itemComp.isStackable() ? Rs2Slayer.getSlayerTaskSize() : 1, itemComp.getId() , isGeItem ? ShopType.GRAND_EXCHANGE : ShopType.SLAYER_SHOP));
                             AIOFighterPlugin.needShopping = true;
                        }

                    }
                    else {
                        ItemComposition item = Microbot.getRs2ItemManager().getItemComposition(Rs2Slayer.getSlayerTaskWeakness());
                        boolean isGeItem = item.getId() == ItemID.SHANTAY_PASS;
                        ShopScript.shopItems.add(new ShopItem(config.slayerTaskWeaknessItem(), item.isStackable() ? Rs2Slayer.getSlayerTaskSize() : 1, item.getId() , isGeItem ? ShopType.GRAND_EXCHANGE : ShopType.SLAYER_SHOP));
                         AIOFighterPlugin.needShopping = true;
                    }
                }
                if ( needDesertProtection()) {
                    if(Rs2Bank.hasBankItem(ItemID.WATER_SKIN4, Rs2Inventory.emptySlotCount()/2))
                        Rs2Bank.withdrawX(true, ItemID.WATER_SKIN4, Rs2Inventory.emptySlotCount()/2);
                    else {
                        ShopScript.shopItems.add(new ShopItem("Waterskin(4)", Rs2Inventory.emptySlotCount()/2, ItemID.WATER_SKIN4 , ShopType.GRAND_EXCHANGE));
                         AIOFighterPlugin.needShopping = true;

                    }
                }
                if (needProtectiveSlayerEquipment()) {
                    if (Rs2Bank.hasBankItem(Rs2Slayer.getSlayerTaskProtectiveEquipment())) {
                        Rs2Bank.withdrawAndEquip(Rs2Slayer.getSlayerTaskProtectiveEquipment());
                        sleep(3000);
                        inventorySetupsPlugin.addInventorySetup("cache");
                        sleepUntil(() -> findSetupByName(MInventorySetupsPlugin.getInventorySetups(), "cache") != null, 3000);
                        InventorySetup inventorySetup1 = findSetupByName(MInventorySetupsPlugin.getInventorySetups(), "cache");
                         AIOFighterPlugin.setCurrentSlayerInventorySetup(inventorySetup1);
                    } else {
                        ShopScript.shopItems.add(new ShopItem(Rs2Slayer.getSlayerTaskProtectiveEquipment(), 1, Microbot.getRs2ItemManager().getItemId(Rs2Slayer.getSlayerTaskProtectiveEquipment()), ShopType.SLAYER_SHOP));
                         AIOFighterPlugin.needShopping = true;

                    }


                }
            }
            inventorySetupChanged = false;
        } else {
            depositAllAndReleaseBanking();
        }
        return true;
    }

    static boolean hasSetupItems(Rs2InventorySetup setup) {
        return !setup.getEquipmentItems().isEmpty() || !setup.getInventoryItems().isEmpty();
    }

    private void stopAtBank(String reason) {
        Microbot.log(reason, Level.WARN);
        Microbot.stopPlugin(Microbot.getPlugin(AIOFighterPlugin.class.getName()));
    }

    private void depositAllAndReleaseBanking() {
        if (Rs2Bank.isOpen()) {
            Rs2Bank.depositAll();
            Rs2Inventory.waitForInventoryChanges(2000);
        }
        bankingTriggered = false;
        inventorySetupChanged = false;
    }

    public boolean handleBanking() {
         AIOFighterPlugin.setState(State.BANKING);
        //bankingTriggered = true;
        Rs2Prayer.disableAllPrayers();
        if (Rs2Bank.walkToBankAndUseBank()) {
            boolean setupReady = withdrawUpkeepItems(config);

            // Use Pool of Restoration at Ferox if configured
            if (setupReady && config.usePoolAtFerox()&& Rs2Bank.getNearestBank() == BankLocation.FEROX_ENCLAVE) {
                usePoolIfNeeded();
            }
        }
        return !needBanking();
    }
    
    private void usePoolIfNeeded() {
        // Check if we need restoration (HP < 100%, Prayer < 100%, or Run < 90%)
        boolean needsPool = Rs2Player.getHealthPercentage() < 100 ||
                           Rs2Player.getBoostedSkillLevel(Skill.PRAYER) < Rs2Player.getRealSkillLevel(Skill.PRAYER) ||
                           Rs2Player.getRunEnergy() < 90;
        
        if (!needsPool) return;
        
        // Close bank first if open
        if (Rs2Bank.isOpen()) {
            Rs2Bank.closeBank();
            sleepUntil(() -> !Rs2Bank.isOpen(), 2000);
        }
        
        // Find and use the pool. Bound to 20 tiles — replaces the legacy
        // 51-tile walk-to fallback of the old interact. The new model's click()
        // does not walk-to-object, so we must guard distance up front to avoid
        // silently dispatching a click against an unreachable pool.
        Rs2TileObjectModel pool = Microbot.getRs2TileObjectCache().query()
                .withName("Pool of Refreshment")
                .nearestOnClientThread(20);
        if (pool != null) {
            if (pool.click("Drink")) {
                sleepUntil(Rs2Player::isMoving, 2000);
                sleepUntil(() -> !Rs2Player.isMoving(), 5000);
                sleepUntil(Rs2Player::isAnimating, 2000);
                sleepUntil(() -> !Rs2Player.isAnimating(), 2000);
            }
        }
    }
    public boolean handleTeleports(Map<Integer,Integer> ids_quantity) {
         AIOFighterPlugin.setState(State.BANKING);
        Rs2Prayer.disableAllPrayers();
        if (Rs2Bank.walkToBankAndUseBank()) {
            for (Map.Entry<Integer, Integer> entry : ids_quantity.entrySet()) {
                int id = entry.getKey();
                int quantity = entry.getValue();
                if (Rs2Bank.hasItem(id)) {
                    Rs2Bank.withdrawX(true, id, quantity);
                    Rs2Inventory.waitForInventoryChanges(2000);
                    Rs2Random.waitEx(1200, 600);
                }
            }
        }
        int[] idArray = ids_quantity.keySet().stream()
                .mapToInt(Integer::intValue)
                .toArray();
        return Rs2Inventory.contains(idArray);
    }

    @Override
    public void shutdown() {
        super.shutdown();
        // reset the initialized flag
        initialized = false;

    }
}
