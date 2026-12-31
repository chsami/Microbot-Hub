package net.runelite.client.plugins.microbot.woodcutting;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.AnimationID;
import net.runelite.api.GameObject;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.grounditem.LootingParameters;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2GroundItem;
import net.runelite.client.plugins.microbot.util.inventory.InteractOrder;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2LogBasket;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.skills.fletching.Rs2Fletching;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.Rs2PathApi;
import net.runelite.client.plugins.microbot.util.walker.Rs2RouteRequest;
import net.runelite.client.plugins.microbot.util.walker.Rs2RouteResult;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.microbot.woodcutting.enums.*;
import net.runelite.client.plugins.microbot.woodcutting.enums.WoodcuttingTreeLocations;

import javax.inject.Inject;
import java.awt.event.KeyEvent;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static net.runelite.api.gameval.AnimationID.*;
import static net.runelite.api.gameval.ItemID.TINDERBOX;
import static net.runelite.client.plugins.microbot.util.player.Rs2Player.getRealSkillLevel;


@Slf4j
public class AutoWoodcuttingScript extends Script {

    public static final List<Integer> BURNING_ANIMATION_IDS = List.of(
            FORESTRY_CAMPFIRE_BURNING_LOGS,
            FORESTRY_CAMPFIRE_BURNING_MAGIC_LOGS,
            FORESTRY_CAMPFIRE_BURNING_MAHOGANY_LOGS,
            FORESTRY_CAMPFIRE_BURNING_MAPLE_LOGS,
            FORESTRY_CAMPFIRE_BURNING_OAK_LOGS,
            FORESTRY_CAMPFIRE_BURNING_REDWOOD_LOGS,
            FORESTRY_CAMPFIRE_BURNING_TEAK_LOGS,
            FORESTRY_CAMPFIRE_BURNING_WILLOW_LOGS,
            FORESTRY_CAMPFIRE_BURNING_YEW_LOGS,
            HUMAN_CREATEFIRE
    );

    public static final int FORESTRY_DISTANCE = 15;
    private static final List<WoodcuttingTree> PROGRESSIVE_TREE_ORDER = List.of(
            WoodcuttingTree.TREE,
            WoodcuttingTree.OAK,
            WoodcuttingTree.WILLOW,
            WoodcuttingTree.TEAK_TREE,
            WoodcuttingTree.MAPLE,
            WoodcuttingTree.MAHOGANY,
            WoodcuttingTree.YEW,
            WoodcuttingTree.MAGIC,
            WoodcuttingTree.REDWOOD
    );
    private static final String BLISTERWOOD_FLETCHED_ITEM = "stake";
    private static WorldPoint returnPoint;
    public volatile boolean cannotLightFire = false;
    private static final int MAX_FIRE_SPOT_DISTANCE = 10;
    final Set<WorldPoint> noFireTiles = ConcurrentHashMap.newKeySet();
    volatile int emptyFireSpotPasses = 0;
    WoodcuttingScriptState woodcuttingScriptState = WoodcuttingScriptState.WOODCUTTING;
    private boolean hasAutoHopMessageShown = false;
    private final AutoWoodcuttingPlugin plugin;
    public int currentLogBasketCount = -1;
    private WoodcuttingTree activeTree = WoodcuttingTree.TREE;
    private ResourceLocationOption activeLocation;
    @Inject
    public AutoWoodcuttingScript(AutoWoodcuttingPlugin plugin) {
        this.plugin = plugin;
    }
    @Inject
    Rs2TileObjectCache rs2TileObjectCache;

    private void handleFiremaking(AutoWoodcuttingConfig config) {
        WoodcuttingTree treeType = getActiveTree();

        if (!Rs2Inventory.hasItem(TINDERBOX)) {
            withdrawTinderbox();
        }

        if (shouldBankForLogs(config, Rs2Inventory.hasItem(treeType.getLog()))) {
            Microbot.log("Opening bank");
            Rs2Bank.openBank();
            sleepUntil(Rs2Bank::isOpen, 20000);
            Rs2Bank.withdrawAll(treeType.getLog());
            Rs2Bank.closeBank();
            sleep(500, 1200);
        }
    }

    boolean withdrawTinderbox() {
        Rs2Bank.openBank();
        if (!sleepUntil(Rs2Bank::isOpen, 20000)) {
            return false;
        }
        Rs2Bank.withdrawItem(true, "Tinderbox");
        return sleepUntil(() -> Rs2Inventory.hasItem(TINDERBOX), 3000);
    }

    String noTinderboxMessage(AutoWoodcuttingConfig config) {
        if (config.primaryAction() == WoodcuttingPrimaryAction.BURN_CAMPFIRE) {
            return "Auto Woodcutting stopped: no lit fire or Forester's Campfire within 6 tiles, and no Tinderbox to light one. Cut closer to a fire, or put a Tinderbox in your inventory and start again.";
        }
        return "Auto Woodcutting stopped: no Tinderbox in your inventory or in a nearby bank. Put a Tinderbox in your inventory and start again, or set Primary action to 'Burn logs at campfire' and cut next to a lit fire.";
    }

    boolean shouldBankForLogs(AutoWoodcuttingConfig config, boolean hasLogs) {
        return config.firemakeOnly() && !hasLogs;
    }

    WoodcuttingScriptState stateAfterBurning(AutoWoodcuttingConfig config, boolean hasLogs) {
        if (hasLogs) {
            return WoodcuttingScriptState.RESETTING;
        }
        return config.firemakeOnly() ? WoodcuttingScriptState.FIREMAKING : WoodcuttingScriptState.WOODCUTTING;
    }

    public static WorldPoint getReturnPoint(AutoWoodcuttingConfig config) {
        if (config.walkBack().equals(WoodcuttingWalkBack.LAST_LOCATION)) {
            return returnPoint == null ? Rs2Player.getWorldLocation() : returnPoint;
        } else {
            return initialPlayerLocation == null ? Rs2Player.getWorldLocation() : initialPlayerLocation;
        }
    }

    public boolean run(AutoWoodcuttingConfig config) {
        Rs2Antiban.resetAntibanSettings();
        Rs2Antiban.antibanSetupTemplates.applyWoodcuttingSetup();
        Rs2AntibanSettings.dynamicActivity = true;
        Rs2AntibanSettings.dynamicIntensity = true;
        activeTree = config.TREE();
        activeLocation = null;
        if (config.firemakeOnly()) {
            woodcuttingScriptState = WoodcuttingScriptState.FIREMAKING;
        }
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (preFlightChecks(config)) return;
                switch (woodcuttingScriptState) {
                    case WOODCUTTING:
                        if (beforeCuttingTreesChecks(config)) return;
                        handleWoodcutting(config);
                        break;
                    case FIREMAKING:
                        handleFiremaking(config);
                        walkBack(config);
                        woodcuttingScriptState = stateAfterBurning(config, Rs2Inventory.hasItem(getActiveTree().getLog()));
                        break;
                    case RESETTING:
                        resetInventory(config);
                }
            } catch (Exception ex) {
                Microbot.log(ex.getMessage());
                ex.printStackTrace();
            }
        }, 0, 100, TimeUnit.MILLISECONDS);
        return true;
    }

    private void handleWoodcutting(AutoWoodcuttingConfig config) {
        WoodcuttingTree treeType = getActiveTree();
        Rs2TileObjectModel tree = null;
        if (config.HardwoodTreePatch()) {
            // Fossil Island hardwood patches keep the same base object IDs across states
            // (grown / stump / empty). Only interact when "Chop down" is actually available.
            var patchIds = List.of(30480, 30481, 30482);
            String chopAction = treeType.getAction();
            tree = rs2TileObjectCache.query()
                    .where(x -> patchIds.contains(x.getId()))
                    .where(x -> x.hasAction(chopAction))
                    .nearest();
        } else {
            String cutAction = treeType.getAction();
            tree = rs2TileObjectCache.query()
                    .within(getInitialPlayerLocation(), config.distanceToStray())
                    .withName(treeType.getName())
                    .where(x -> x.hasAction(cutAction))
                    .nearestOnClientThread();
        }

        if (tree != null) {
            if (tree.click(treeType.getAction())) {
                Rs2Player.waitForAnimation();
                Rs2Antiban.actionCooldown();

                if (config.walkBack().equals(WoodcuttingWalkBack.LAST_LOCATION)) {
                    returnPoint = Rs2Player.getWorldLocation();
                }
            }
        }
    }

    private boolean beforeCuttingTreesChecks(AutoWoodcuttingConfig config) {
        WoodcuttingTree treeType = getActiveTree();

        if (Rs2Equipment.isWearing(ItemID.DRAGON_AXE) || Rs2Equipment.isWearing(ItemID.DRAGON_AXE_2H) || Rs2Equipment.isWearing(ItemID.CRYSTAL_AXE) ||
                Rs2Equipment.isWearing(ItemID.CRYSTAL_AXE_2H) || Rs2Equipment.isWearing(ItemID.INFERNAL_AXE) ||
                Rs2Equipment.isWearing(ItemID.TRAILBLAZER_AXE))
            Rs2Combat.setSpecState(true, 1000);
        boolean willBank = willBankItems(config);
        int currentLogCountBeforeFill = Rs2Inventory.count(treeType.getLogID());
        if ( currentLogCountBeforeFill > 0 && currentLogBasketCount < Rs2LogBasket.LOG_BASKET_CAPACITY && Rs2LogBasket.hasLogBasket()  && willBank) {
            if (currentLogBasketCount == -1) {
                Rs2LogBasket.BasketContents content  = Rs2LogBasket.getCurrentBasketContents();
                currentLogBasketCount = content == null ? 0 : content.quantity;
                log.info("Initialized log basket count to {}", currentLogBasketCount);
            }
            if(currentLogBasketCount < Rs2LogBasket.LOG_BASKET_CAPACITY && Rs2Inventory.isFull() && Rs2Inventory.contains(treeType.getLog())) {

                if (Rs2LogBasket.fillLogBasket()) {
                    Rs2Antiban.actionCooldown();
                }
                int currentLogCountAfterFill = Rs2Inventory.count(treeType.getLogID());
                int addedLogs = currentLogCountBeforeFill - currentLogCountAfterFill;
                currentLogBasketCount += addedLogs;
                log.info("Added {} logs to basket, current count: {}", addedLogs, currentLogBasketCount);
            }
        }
       

        if (Rs2Inventory.isFull()) {
            woodcuttingScriptState = WoodcuttingScriptState.RESETTING;
            return true;
        }

        if (handleLooting(config)) {
            Rs2Antiban.actionCooldown();
            return true;
        }

        return false;
    }

    private boolean preFlightChecks(AutoWoodcuttingConfig config) {
        if (!Microbot.isLoggedIn()) return true;
        if (!super.run()) return true;
        if (Rs2Player.getRealSkillLevel(Skill.WOODCUTTING) <= 0) return true;

        if (!config.enableWoodcutting()) {
            updateActiveTree(config);
            return true;
        }

        if (config.hopWhenPlayerDetected()) {
            if (Rs2Player.logoutIfPlayerDetected(1, 10000))
                return true;
        }

        if (Rs2AntibanSettings.actionCooldownActive) return true;

        if (!hasAutoHopMessageShown && config.hopWhenPlayerDetected()) {
            Microbot.showMessage("Make sure autologin plugin is enabled and randomWorld checkbox is checked!");
            hasAutoHopMessageShown = true;
        }

        if (config.hopWhenPlayerDetected() && config.enableForestry()) {
            Microbot.showMessage("Autohop is not supported with forestry enabled, shutting down.");
            shutdown();
            return true;
        }

        if (initialPlayerLocation == null) {
            initialPlayerLocation = Rs2Player.getWorldLocation();
        }

        if (returnPoint == null) {
            returnPoint = Rs2Player.getWorldLocation();
        }

        updateActiveTree(config);

        if (shouldEnsureProgressiveLocation(config) && ensureProgressiveLocation(config)) {
            return true;
        }

        if (!getActiveTree().hasRequiredLevel()) {
            Microbot.showMessage("You do not have the required woodcutting level to cut this tree. " + Rs2Player.getRealSkillLevel(Skill.WOODCUTTING));
            shutdown();
            return true;
        }

        if (!Rs2Inventory.hasItem("axe")) {
            if (!Rs2Equipment.isWearing("axe")) {
                Microbot.showMessage("Unable to find axe in inventory/equipped");
                shutdown();
                return true;
            }
        }

        if (woodcuttingScriptState != WoodcuttingScriptState.RESETTING &&
                (Rs2Player.isMoving() || (Rs2Player.isAnimating() && !BURNING_ANIMATION_IDS.contains(Rs2Player.getLastAnimationID())))) {
            return true;
        }

        if (this.plugin.currentForestryEvent != ForestryEvents.NONE) {
            this.plugin.currentForestryEvent = ForestryEvents.NONE;
        }

        return Rs2AntibanSettings.actionCooldownActive;
    }

    void resetInventory(AutoWoodcuttingConfig config) {
        switch (config.primaryAction()) {
            case DROP:
                var itemNames = Arrays.stream(config.itemsToKeep().split(",")).map(String::trim).toArray(String[]::new);
                Rs2Inventory.dropAllExcept(false, config.interactOrder(), itemNames);
                woodcuttingScriptState = WoodcuttingScriptState.WOODCUTTING;
                break;
            case BANK:
                if (!handleBanking(config))
                    return;
                woodcuttingScriptState = WoodcuttingScriptState.WOODCUTTING;
                break;
            case BURN_CAMPFIRE:
            case BURN:
                boolean usedCampfire = burnLog(config);

                if (Rs2Inventory.contains(getActiveTree().getLog())) {
                    if (!usedCampfire && !Rs2Inventory.hasItem(TINDERBOX)) {
                        Microbot.log("No Tinderbox in inventory, trying to take one from a nearby bank");
                        boolean restocked = withdrawTinderbox();
                        Rs2Bank.closeBank();
                        if (!restocked) {
                            Microbot.showMessage(noTinderboxMessage(config));
                            shutdown();
                            return;
                        }
                    }
                    woodcuttingScriptState = stateAfterBurning(config, true);
                    return;
                }

                walkBack(config);

                woodcuttingScriptState = stateAfterBurning(config, false);
                break;
            case FLETCH:
                if (handleFletchingWorkflow(config)) {
                    woodcuttingScriptState = WoodcuttingScriptState.WOODCUTTING;
                }
                break;
        }
    }

    boolean shouldEnsureProgressiveLocation(AutoWoodcuttingConfig config) {
        return config.progressiveMode() && woodcuttingScriptState == WoodcuttingScriptState.WOODCUTTING;
    }

    private boolean ensureProgressiveLocation(AutoWoodcuttingConfig config) {
        if (activeLocation == null || activeLocation.getWorldPoint() == null) {
            return false;
        }

        WorldPoint targetPoint = activeLocation.getWorldPoint();

        if (initialPlayerLocation == null || !initialPlayerLocation.equals(targetPoint)) {
            initialPlayerLocation = targetPoint;
        }

        if (returnPoint == null || !returnPoint.equals(targetPoint)) {
            returnPoint = targetPoint;
        }

        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        if (playerLocation == null) {
            return true;
        }

        int acceptableDistance = Math.min(Math.max(1, config.distanceToStray()), 5);
        int distanceToTarget = playerLocation.distanceTo(targetPoint);
        if (distanceToTarget > acceptableDistance) {
            if (Rs2Player.isMoving()) {
                return true;
            }

            Rs2Walker.walkTo(targetPoint, 3);
            return true;
        }

        return false;
    }

    private BankLocation bankForWalkBack() {
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        BankLocation onFoot = playerLocation == null ? null : nearestBankOnFoot(playerLocation);
        return onFoot != null ? onFoot : Rs2Bank.getNearestBank();
    }

    private static BankLocation nearestBankOnFoot(WorldPoint start) {
        List<BankLocation> banks = Arrays.stream(BankLocation.values())
                .filter(BankLocation::hasRequirements)
                .collect(Collectors.toList());
        if (banks.isEmpty()) {
            return null;
        }
        Set<WorldPoint> targets = banks.stream()
                .map(BankLocation::getWorldPoint)
                .collect(Collectors.toSet());
        Rs2RouteResult route = Rs2PathApi.plan(Rs2RouteRequest.toAny(start, targets)
                .withRefreshPolicy(Rs2RouteRequest.RefreshPolicy.ALWAYS)
                .withoutTeleports());
        return bankAtPathEnd(route.getPath(), banks);
    }

    static BankLocation bankAtPathEnd(List<WorldPoint> path, Collection<BankLocation> banks) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        WorldArea end = new WorldArea(path.get(path.size() - 1), 2, 2);
        return banks.stream()
                .filter(bank -> new WorldArea(bank.getWorldPoint(), 2, 2).intersectsWith2D(end))
                .findFirst()
                .orElse(null);
    }

    private boolean handleBanking(AutoWoodcuttingConfig config) {
        BankLocation nearestBank = bankForWalkBack();
        boolean isBankOpen = Rs2Bank.isNearBank(nearestBank, 8) ? Rs2Bank.openBank() : Rs2Bank.walkToBankAndUseBank(nearestBank);
        if (!isBankOpen || !Rs2Bank.isOpen()) return false;

        // empty log basket first if we have one
        Rs2LogBasket.emptyLogBasketAtBank();
        currentLogBasketCount = 0;
        // deposit items
        List<String> itemNames = bankItemNames(config);
        Rs2Bank.depositAll(i -> shouldBank(config, itemNames, i.getName()));
        Rs2Inventory.waitForInventoryChanges(1800);

        Rs2Bank.closeBank();
        sleepUntil(() -> !Rs2Bank.isOpen());

        Rs2Walker.walkTo(getReturnPoint(config));
        return true;
    }

    List<String> bankItemNames(AutoWoodcuttingConfig config) {
        List<String> itemNames = Arrays.stream(config.itemsToBank().split(",")).map(String::toLowerCase).collect(Collectors.toList());
        itemNames.add(fletchedItemName(config));
        return itemNames;
    }

    String fletchedItemName(AutoWoodcuttingConfig config) {
        if (getActiveTree() == WoodcuttingTree.BLISTERWOOD) {
            return BLISTERWOOD_FLETCHED_ITEM;
        }
        return config.fletchingType().getContainsInventoryName().toLowerCase();
    }

    boolean shouldBank(AutoWoodcuttingConfig config, List<String> itemNames, String itemName) {
        String name = itemName.toLowerCase();
        if (itemNames.stream().anyMatch(name::contains)) {
            return true;
        }
        return config.lootSeeds() && (name.endsWith(" seed") || name.endsWith(" seeds"));
    }

    List<LootingParameters> lootingParameters(AutoWoodcuttingConfig config) {
        List<LootingParameters> lootingParameters = new ArrayList<>();
        if (config.lootBirdNests()) {
            lootingParameters.add(new LootingParameters(15, 1, 1, 1, false, config.lootMyItemsOnly(), "nest"));
        }
        if (config.lootSeeds()) {
            lootingParameters.add(new LootingParameters(15, 1, 1, 1, false, true, "seed"));
        }
        return lootingParameters;
    }

    private boolean handleLooting(AutoWoodcuttingConfig config)
    {
        for (LootingParameters itemLootParams : lootingParameters(config)) {
            if (Rs2GroundItem.lootItemsBasedOnNames(itemLootParams)) {
                return true;
            }
        }
        return false;
    }

    boolean burnLog(AutoWoodcuttingConfig config) {
        WoodcuttingTree treeType = getActiveTree();
        WorldPoint fireSpot;
        boolean useCampfire = false;

        // prioritize campfire if available
        Rs2TileObjectModel fire = rs2TileObjectCache.query().where(x -> x.getId() == 49927).nearest(6); // Forester's campfire
        if (fire == null) {
            fire = rs2TileObjectCache.query().where(x -> x.getId() == 26185).nearest(6);
        }
        if (config.primaryAction() == WoodcuttingPrimaryAction.BURN_CAMPFIRE) {
            if (fire != null) {
                useCampfire = true;
            }
        }
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        boolean onNoFireTile = playerLocation != null && noFireTiles.contains(playerLocation);
        if ((Rs2Player.isStandingOnGameObject() || cannotLightFire || onNoFireTile) && !Rs2Player.isAnimating() && !useCampfire) {
            fireSpot = fireSpot(1);
            if (fireSpot == null) {
                noFireTiles.clear();
                if (++emptyFireSpotPasses > 1) {
                    Microbot.showMessage(noFireSpotStopMessage());
                    shutdown();
                } else {
                    Microbot.log(noFireSpotRetryMessage());
                }
                return false;
            }
            WorldPoint target = fireSpot;
            if (!Rs2Walker.walkFastCanvas(target) || !sleepUntilTrue(() -> target.equals(Rs2Player.getWorldLocation()), Rs2Player::isMoving, 100, 1800)) {
                noFireTiles.add(target);
                return false;
            }
            cannotLightFire = false;
        }
        if (!isFiremake() && !useCampfire) {
            Rs2Inventory.waitForInventoryChanges(() -> {
                Rs2Inventory.use("tinderbox");
                sleepUntil(Rs2Inventory::isItemSelected);
                Rs2Inventory.useLast(treeType.getLogID());
            }, 300, 100);
        } else if (!isFiremake() && useCampfire) {
            Rs2Inventory.useItemOnObject(treeType.getLogID(), fire.getId());
            sleepUntil(() -> (!Rs2Player.isMoving() && Rs2Widget.findWidget("How many would you like to burn?", null, false) != null), 5000);
            Rs2Random.waitEx(400, 200);
            Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
            sleepUntil(Rs2Player::isAnimating, 2000);
            Microbot.log("Sleeping until not animating or no more logs");
            sleepUntil(() -> !Rs2Inventory.contains(treeType.getLog()) || !Rs2Player.isAnimating(), 40000);

            return true;
        }
        sleepUntil(() -> !isFiremake());
        if (!isFiremake() && sleepUntil(() -> cannotLightFire, 1500)) {
            WorldPoint failedTile = Rs2Player.getWorldLocation();
            if (failedTile != null) {
                noFireTiles.add(failedTile);
            }
        }
        if (!cannotLightFire && isFiremake()) {
            emptyFireSpotPasses = 0;
            sleepUntil(() -> Rs2Player.waitForXpDrop(Skill.FIREMAKING, 40000), 40000);
        }
        return useCampfire;
    }

    String noFireSpotRetryMessage() {
        return "Auto Woodcutting: no free tile within " + MAX_FIRE_SPOT_DISTANCE + " tiles will take a fire here. Trying every tile again. If this keeps happening, cut at a spot with more open ground away from water and walls, or switch to '" + WoodcuttingPrimaryAction.BURN_CAMPFIRE + "' next to a Forester's Campfire.";
    }

    String noFireSpotStopMessage() {
        return "Auto Woodcutting stopped: could not find a tile within " + MAX_FIRE_SPOT_DISTANCE + " tiles where a fire can be lit. Move to an open area near your trees and start again.";
    }

    private WorldPoint fireSpot(int distance) {
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        if (playerLocation == null || distance > MAX_FIRE_SPOT_DISTANCE) {
            return null;
        }
        WorldPoint spot = nearestFireSpot(Rs2Tile.getWalkableTilesAroundPlayer(distance), playerLocation,
                point -> rs2TileObjectCache.query().where(x -> x.getWorldLocation().equals(point)).nearest(distance) != null);
        return spot != null ? spot : fireSpot(distance + 1);
    }

    WorldPoint nearestFireSpot(List<WorldPoint> candidates, WorldPoint playerLocation, Predicate<WorldPoint> occupied) {
        return candidates.stream()
                .filter(point -> !point.equals(playerLocation) && !noFireTiles.contains(point) && !occupied.test(point))
                .min(Comparator.comparingInt(playerLocation::distanceTo))
                .orElse(null);
    }

    private boolean isFiremake() {
        if (cannotLightFire) return false;
        return Rs2Player.isAnimating(1800) && BURNING_ANIMATION_IDS.contains(Rs2Player.getLastAnimationID());
    }

    private void fletchArrowShaft(AutoWoodcuttingConfig config) {
        Rs2Inventory.combineClosest("knife", getActiveTree().getLog());
        sleepUntil(Rs2Widget::isProductionWidgetOpen, 5000);
        Rs2Widget.clickWidget("arrow shafts");
        Rs2Player.waitForAnimation();
        sleepUntil(() -> !isFlectching(), 5000);
    }

    private boolean isFlectching() {
        return Rs2Player.isAnimating(3000) && Rs2Player.getLastAnimationID() == AnimationID.FLETCHING_BOW_CUTTING;
    }

    void walkBack(AutoWoodcuttingConfig config) {
        WorldPoint target = getReturnPoint(config);
        if (target == null) {
            return;
        }
        Rs2Walker.walkTo(new WorldPoint(target.getX() - Rs2Random.between(-1, 1), target.getY() - Rs2Random.between(-1, 1), target.getPlane()));
        sleepUntil(() -> {
            WorldPoint playerLocation = Rs2Player.getWorldLocation();
            return playerLocation != null && playerLocation.distanceTo(target) <= 4;
        });
    }
    
    /**
     * determine if this workflow will bank items
     */
    private boolean willBankItems(AutoWoodcuttingConfig config) {
        return config.primaryAction() == WoodcuttingPrimaryAction.BANK || 
               (config.primaryAction() == WoodcuttingPrimaryAction.FLETCH && 
                config.secondaryAction() == WoodcuttingSecondaryAction.BANK);
    }
    
    /**
     * handle fletching workflow with secondary actions
     */
    private boolean handleFletchingWorkflow(AutoWoodcuttingConfig config) {
        // fletch logs in inventory
        if (!Rs2Fletching.hasKnife()) {
            log.info("Unable to find knife in inventory/equipped");
            switch (config.secondaryAction()) {
                case BANK:
                case STRING_AND_BANK:
                    if (!handleBanking(config)) {
                        walkBack(config);
                        return false;
                    }
                    break;
                case DROP:
                case STRING_AND_DROP:
                    log.info("Dropping items to find knife");
                    String [] itemNames = Arrays.stream(config.itemsToKeep().split(",")).map(String::trim).toArray(String[]::new);
                    // additional item to keep axe and log basket
                    itemNames = Arrays.copyOf(itemNames, itemNames.length + 1);
                    itemNames[itemNames.length - 1] = "axe";
                    if (Rs2Inventory.hasItem("log basket")) {
                        itemNames = Arrays.copyOf(itemNames, itemNames.length + 1);
                        itemNames[itemNames.length - 1] = "log basket";
                    }


                    Rs2Inventory.dropAllExcept(false, InteractOrder.COLUMN,itemNames );
                    break;
                case NONE:
                    break;
            }
            return !Rs2Inventory.isFull();
        }
        WoodcuttingTree treeType = getActiveTree();
        String fletchedItemName = fletchedItemName(config);
        int logCount = Rs2Inventory.count(treeType.getLogID());
        if (logCount > 0) {
            //TODO: should we really stop script if fletching failed?
            boolean startFletchingSucces = Rs2Fletching.fletchItems(treeType.getLogID(), fletchedItemName, "All");
            int fletchedItems = Rs2Inventory.itemQuantity(itemBounds -> itemBounds.getName().toLowerCase().contains(fletchedItemName));
            log.info("We fletched {} {} into {} of {} , success: {}", logCount, treeType, fletchedItems, fletchedItemName, startFletchingSucces);
            if (!startFletchingSucces) {
                return false;
            }
            if (Rs2Inventory.count(treeType.getLogID())!=0){
                return false;
            }
        }

        // handle secondary action
        switch (config.secondaryAction()) {
            case BANK:
                if (!handleBanking(config)) return false;
                walkBack(config);
                break;
            case DROP:

                Rs2Fletching.dropFletchedItems(fletchedItemName);
                Rs2Inventory.waitForInventoryChanges(1800);
                break;
            case STRING_AND_DROP:
            case STRING_AND_BANK:
                if (treeType != WoodcuttingTree.BLISTERWOOD && Rs2Inventory.contains("bow string")) {
                    Rs2Fletching.stringBows(fletchedItemName);
                }
                if (config.secondaryAction() == WoodcuttingSecondaryAction.STRING_AND_BANK) {
                    if (!handleBanking(config)) return false;
                    walkBack(config);
                } else {
                    Rs2Fletching.dropFletchedItems(fletchedItemName);
                    Rs2Inventory.waitForInventoryChanges(1800);
                }
                break;
            case NONE:
                break;
        }


        return !Rs2Inventory.isFull();
    }

    public WoodcuttingTree getActiveTree() {
        return activeTree;
    }

    private void updateActiveTree(AutoWoodcuttingConfig config) {
        WoodcuttingTree previousTree = activeTree;
        WoodcuttingTree resolvedTree;
        ResourceLocationOption candidateLocation = null;
        boolean progressive = config.progressiveMode();

        if (progressive) {
            int woodcuttingLevel = getRealSkillLevel(Skill.WOODCUTTING);
            ProgressiveSelection selection = determineProgressiveSelection(woodcuttingLevel);
            resolvedTree = selection.getTree();
            candidateLocation = selection.getLocation();
        } else {
            resolvedTree = config.TREE();
        }

        if (resolvedTree == null) {
            resolvedTree = WoodcuttingTree.TREE;
        }

        activeTree = resolvedTree;

        if (progressive) {
            boolean keepExistingLocation = previousTree == resolvedTree && activeLocation != null && activeLocation.hasRequirements();

            if (!keepExistingLocation) {
                activeLocation = candidateLocation;
            }
        } else {
            activeLocation = null;
        }
    }

    private ProgressiveSelection determineProgressiveSelection(int woodcuttingLevel) {
        ProgressiveSelection bestSelection = null;

        for (WoodcuttingTree tree : PROGRESSIVE_TREE_ORDER) {
            if (woodcuttingLevel < tree.getWoodcuttingLevel()) {
                break;
            }

            ResourceLocationOption location = WoodcuttingTreeLocations.getBestAccessibleLocation(tree);
            if (location != null) {
                bestSelection = new ProgressiveSelection(tree, location);
            }
        }

        if (bestSelection != null) {
            return bestSelection;
        }

        ResourceLocationOption fallbackLocation = WoodcuttingTreeLocations.getBestAccessibleLocation(WoodcuttingTree.TREE);
        return new ProgressiveSelection(WoodcuttingTree.TREE, fallbackLocation);
    }

    private static class ProgressiveSelection {
        private final WoodcuttingTree tree;
        private final ResourceLocationOption location;

        private ProgressiveSelection(WoodcuttingTree tree, ResourceLocationOption location) {
            this.tree = tree;
            this.location = location;
        }

        public WoodcuttingTree getTree() {
            return tree;
        }

        public ResourceLocationOption getLocation() {
            return location;
        }
    }

    @Override
    public void shutdown() {
        super.shutdown();
        currentLogBasketCount = -1;
        Rs2Fletching.stopFletchingWhileMoving();
        Rs2Walker.setTarget(null);
        returnPoint = null;
        initialPlayerLocation = null;
        noFireTiles.clear();
        emptyFireSpotPasses = 0;
        cannotLightFire = false;
        hasAutoHopMessageShown = false;
        Rs2Antiban.resetAntibanSettings();
        activeLocation = null;
    }
}
