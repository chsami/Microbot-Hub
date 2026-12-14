package net.runelite.client.plugins.microbot.tithefarming;

import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.tithefarming.enums.TitheFarmLanes;
import net.runelite.client.plugins.microbot.tithefarming.enums.TitheFarmMaterial;
import net.runelite.client.plugins.microbot.tithefarming.enums.TitheFarmState;
import net.runelite.client.plugins.microbot.tithefarming.models.TitheFarmPlant;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static net.runelite.client.plugins.microbot.tithefarming.enums.TitheFarmState.*;
import static net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue.hasSelectAnOption;

/**
 * TODO list:
 * -plants per hour
 * -check for seed dibber and spade inventory
 * -deposit sack
 * -test other plants
 * -move script into seperate folder
 */


public class TitheFarmingScript extends Script {

    final int FARM_DOOR = 27445;
    final String FERTILISER = "gricoller's fertiliser";

    public static List<TitheFarmPlant> plants = new ArrayList<>();


    public static TitheFarmState state = TitheFarmState.STARTING;

    public static int initialFruit = 0;
    public static int fruits = 0;

    public static final int WATERING_CANS_AMOUNT = 8;

    public static final int DISTANCE_THRESHOLD_MINIMAP_WALK = 8;

    static final int MAX_OBJECT_CLICK_DISTANCE = 51;

    public static int gricollerCanCharges = -1;

    public static boolean init = true;

    static final int ROUTE_PASSES = 4;

    static final int HARVEST_PASS = 3;

    static final Duration TIME_PER_ROUTE_STEP = Duration.ofSeconds(4);

    static final Duration RESCUE_SAFETY = Duration.ofSeconds(4);

    static final Duration RESCUE_WINDOW = Duration.ofSeconds(10);

    static final Duration TIME_PER_TILE = Duration.ofMillis(300);

    enum RouteStep { ACT, WAIT, SKIP }

    int routePosition = 0;

    int routePass = 0;

    private TitheFarmLanes randomLane = null;

    public void init(TitheFarmingConfig config) {
        TitheFarmLanes lane = config.Lanes();

        if (lane == TitheFarmLanes.Randomize) {
            if (randomLane == null) {
                TitheFarmLanes[] lanes = Arrays.stream(TitheFarmLanes.values())
                        .filter(l -> l != TitheFarmLanes.Randomize)
                        .toArray(TitheFarmLanes[]::new);
                randomLane = lanes[Rs2Random.betweenInclusive(0, lanes.length - 1)];
            }
            lane = randomLane;
        }

        switch (lane) {
            case LANE_1_2:
                plants = new ArrayList<>(Arrays.asList(
                        new TitheFarmPlant(35, 25, 15),
                        new TitheFarmPlant(40, 25, 16),
                        new TitheFarmPlant(35, 28, 17),
                        new TitheFarmPlant(40, 28, 18),
                        new TitheFarmPlant(35, 31, 19),
                        new TitheFarmPlant(40, 31, 20),
                        new TitheFarmPlant(35, 34, 1),
                        new TitheFarmPlant(40, 34, 2),
                        new TitheFarmPlant(35, 40, 3),
                        new TitheFarmPlant(40, 40, 4),
                        new TitheFarmPlant(35, 43, 5),
                        new TitheFarmPlant(40, 43, 6),
                        new TitheFarmPlant(35, 46, 7),
                        new TitheFarmPlant(40, 46, 8),
                        new TitheFarmPlant(35, 49, 9),
                        new TitheFarmPlant(40, 49, 10),
                        new TitheFarmPlant(45, 49, 11),
                        new TitheFarmPlant(45, 46, 12),
                        new TitheFarmPlant(45, 43, 13),
                        new TitheFarmPlant(45, 40, 14)));
                break;
            case LANE_2_3:
                plants = new ArrayList<>(Arrays.asList(
                        new TitheFarmPlant(35, 31, -2),
                        new TitheFarmPlant(35, 28, -1),
                        new TitheFarmPlant(35, 25, 0),
                        new TitheFarmPlant(40, 25, 1),
                        new TitheFarmPlant(45, 25, 2),
                        new TitheFarmPlant(40, 28, 3),
                        new TitheFarmPlant(45, 28, 4),
                        new TitheFarmPlant(40, 31, 5),
                        new TitheFarmPlant(45, 31, 6),
                        new TitheFarmPlant(40, 34, 7),
                        new TitheFarmPlant(45, 34, 8),
                        new TitheFarmPlant(40, 40, 9),
                        new TitheFarmPlant(45, 40, 10),
                        new TitheFarmPlant(40, 43, 11),
                        new TitheFarmPlant(45, 43, 12),
                        new TitheFarmPlant(40, 46, 13),
                        new TitheFarmPlant(45, 46, 14),
                        new TitheFarmPlant(40, 49, 15),
                        new TitheFarmPlant(45, 49, 16)));
                break;
            case LANE_3_4:
                plants = new ArrayList<>(Arrays.asList(
                        new TitheFarmPlant(40, 31, -2),
                        new TitheFarmPlant(40, 28, -1),
                        new TitheFarmPlant(40, 25, 0),
                        new TitheFarmPlant(45, 25, 1),
                        new TitheFarmPlant(50, 25, 2),
                        new TitheFarmPlant(45, 28, 3),
                        new TitheFarmPlant(50, 28, 4),
                        new TitheFarmPlant(45, 31, 5),
                        new TitheFarmPlant(50, 31, 6),
                        new TitheFarmPlant(45, 34, 7),
                        new TitheFarmPlant(50, 34, 8),
                        new TitheFarmPlant(45, 40, 9),
                        new TitheFarmPlant(50, 40, 10),
                        new TitheFarmPlant(45, 43, 11),
                        new TitheFarmPlant(50, 43, 12),
                        new TitheFarmPlant(45, 46, 13),
                        new TitheFarmPlant(50, 46, 14),
                        new TitheFarmPlant(45, 49, 15),
                        new TitheFarmPlant(50, 49, 16)));
                break;
            case LANE_4_5:
                plants = new ArrayList<>(Arrays.asList(
                        new TitheFarmPlant(45, 31, 0),
                        new TitheFarmPlant(45, 28, 1),
                        new TitheFarmPlant(45, 25, 2),
                        new TitheFarmPlant(50, 25, 3),
                        new TitheFarmPlant(55, 25, 4),
                        new TitheFarmPlant(50, 28, 5),
                        new TitheFarmPlant(55, 28, 6),
                        new TitheFarmPlant(50, 31, 7),
                        new TitheFarmPlant(55, 31, 8),
                        new TitheFarmPlant(50, 34, 9),
                        new TitheFarmPlant(55, 34, 10),
                        new TitheFarmPlant(50, 40, 11),
                        new TitheFarmPlant(55, 40, 12),
                        new TitheFarmPlant(50, 43, 13),
                        new TitheFarmPlant(55, 43, 14),
                        new TitheFarmPlant(50, 46, 15),
                        new TitheFarmPlant(55, 46, 16),
                        new TitheFarmPlant(50, 49, 17),
                        new TitheFarmPlant(55, 49, 18)));
                break;
        }

        if (config.use16Plants()) {
            plants = TitheFarmPlantLimits.apply16PlantLimit(plants, lane);
        }
    }


    public boolean run(TitheFarmingConfig config) {
        init = true;
        plants = new ArrayList<>();
        state = STARTING;
        routePosition = 0;
        routePass = 0;
        randomLane = null;
        Microbot.log("Tithe farming script started");
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;
                if (BreakHandlerScript.isBreakActive()) return;

                if (init) {
                    state = STARTING;
                    plants = new ArrayList<>();
                    Rs2ItemModel rs2ItemSeed = Rs2Inventory.get(TitheFarmMaterial.getSeedForLevel().getFruitId());
                    initialFruit = rs2ItemSeed == null ? 0 : rs2ItemSeed.getQuantity();
                    init = false;
                    sleep(2000); //extra sleep to have the game initialize correctly
                }

                //Dialogue stuff only applicable if you enter for the first time
                if (hasSelectAnOption()) {
                    Rs2Keyboard.keyPress('3');
                    sleep(1500, 1800);
                    return;
                }

                if (Rs2Dialogue.isInDialogue()) {
                    Rs2Dialogue.clickContinue();
                    sleep(400, 600);
                    return;
                }

                if (!isInMinigame() && !Rs2Inventory.hasItem(TitheFarmMaterial.getSeedForLevel().getName())) {
                    state = TitheFarmState.TAKE_SEEDS;
                }

                if (validateSeedsAndPatches() && isInMinigame()) {
                    state = TitheFarmState.LEAVE;
                }

                if (state != PLANTING_SEEDS && state != HARVEST
                        && Rs2Inventory.hasItemAmount(TitheFarmMaterial.getSeedForLevel().getFruitId(), config.storeFruitThreshold())) {
                    depositSack();
                    return;
                }

                switch (state) {
                    case LEAVE:
                        if (!depositSack()) {
                            leave();
                        }
                        BreakHandlerScript.setLockState(false);
                    break;
                    case TAKE_SEEDS:
                        if (isInMinigame()) {
                            state = TitheFarmState.STARTING;
                        } else {
                            takeSeeds();
                            if (Rs2Inventory.hasItem(TitheFarmMaterial.getSeedForLevel().getName())) {
                                enter();
                            }
                        }
                        break;
                    case STARTING:
                        Rs2Player.toggleRunEnergy(true);
                        Rs2Tab.switchTo(InterfaceTab.INVENTORY);
                        init(config);
                        validateInventory();
                        DropFertiliser();
                        validateRunEnergy();
                        if (state != RECHARING_RUN_ENERGY)
                            state = REFILL_WATERCANS;
                        break;
                    case RECHARING_RUN_ENERGY:
                        validateRunEnergy();
                        break;
                    case REFILL_WATERCANS:
                        refillWaterCans(config);
                        BreakHandlerScript.setLockState(false);
                        sleepGaussian(800, 200);
                        break;
                    case PLANTING_SEEDS:
                    case HARVEST:
                        BreakHandlerScript.setLockState(true);
                        coreLoop(config);
                        break;
                }

                if (config.enableDebugging() && plants.stream().anyMatch(x -> x.getGameObject() == null)) {
                    Microbot.log("There is an empty plant gameobject!");
                }

            } catch (Exception ex) {
                Microbot.logStackTrace(this.getClass().getSimpleName(), ex);
            }

        }, 0, 100, TimeUnit.MILLISECONDS);
        return true;
    }

    @Override
    public void shutdown() {
        super.shutdown();
    }

    /**
     * ALL PRIVATE SCRIPT METHODS
     */

    private void coreLoop(TitheFarmingConfig config) {
        if (Rs2Player.isMoving()) return;
        WorldPoint corePlayerLoc = playerLocation();
        if (corePlayerLoc == null) return;
        if ((routePass > 0 || state == TitheFarmState.HARVEST) && hasAllEmptyPatches()) {
            startNextRound();
            return;
        }

        if (plants.stream().allMatch(p -> p.getGameObject() == null)) return;

        List<TitheFarmPlant> route = route();
        TitheFarmPlant plant = nextOnRoute(route);
        boolean waiting = plant != null && routeStep(plant, routePass) == RouteStep.WAIT;
        if (routePass >= ROUTE_PASSES) {
            plant = lowestIndex(TitheFarmingScript::needsAction);
            waiting = false;
        }

        if (waiting) {
            TitheFarmPlant due = nearestDue(corePlayerLoc);
            if (due != null) {
                plant = due;
                waiting = false;
            }
        }

        TitheFarmPlant rescue = plantToRescue(route, Instant.now(), corePlayerLoc);
        if (rescue != null) {
            plant = rescue;
            waiting = false;
        }

        if (plant == null) return;

        state = routePass >= HARVEST_PASS ? HARVEST : PLANTING_SEEDS;

        final TitheFarmPlant finalPlant = plant;

        Rs2TileObjectModel plantModel = plant.getGameObject();
        WorldPoint w = WorldPoint.fromRegion(corePlayerLoc.getRegionID(),
                plant.regionX,
                plant.regionY,
                Microbot.getClient().getTopLevelWorldView().getPlane());
        if (plantModel == null) {
            Rs2Walker.walkMiniMap(w, 1);
            return;
        }
        if (plantModel.getWorldLocation().distanceTo2D(corePlayerLoc) > DISTANCE_THRESHOLD_MINIMAP_WALK
                && Rs2Walker.walkMiniMap(w, 1)) {
            return;
        }

        if (waiting) return;

        if (plant.isEmptyPatch() && routePass == 0 && !plant.isHarvested()) {
            Rs2Inventory.interact(TitheFarmMaterial.getSeedForLevel().getName(), "Use");
            clickPatch(plant);
            plant.setPlanted(Instant.now());
            // save 1 tick by manually clicking watering can immediately after planting seed
            sleepUntil(finalPlant::isValidToWater, 3_000);
            if (!finalPlant.isValidToWater()) {
                return;
            }
            clickPatch(plant, "water");
            sleepUntil(finalPlant::isWatered, config.sleepAfterWateringSeed());
        }

        if (plant.isValidToWater()) {
            clickPatch(plant, "water");
            sleepUntil(finalPlant::isWatered, config.sleepAfterWateringSeed());
            if (Rs2Player.isMoving() || Rs2Player.isAnimating()) {
                sleepUntil(finalPlant::isWatered, 10_000);
            }
        }


        if (plant.isValidToHarvest()) {
            clickPatch(plant, "harvest");
            plant.setHarvested(true);
            sleepUntil(finalPlant::isEmptyPatch, config.sleepAfterHarvestingSeed());
            if (Rs2Player.isMoving() || Rs2Player.isAnimating()) {
                sleepUntil(finalPlant::isEmptyPatch, 10_000);
            }
        }
    }

        // Helper method to validate inventory items
        private void validateInventory() {
            if (!Rs2Inventory.hasItem(ItemID.DIBBER) || !Rs2Inventory.hasItem(ItemID.SPADE)) {
                Microbot.showMessage("You need a seed dibber and a spade in your inventory!");
                shutdown();
            }
            if (!Rs2Inventory.hasItemAmount("watering can", WATERING_CANS_AMOUNT) && !Rs2Inventory.hasItem(ItemID.ZEAH_WATERINGCAN)) {
                Microbot.showMessage("You need at least 8 watering can(8) or a Gricoller's can!");
                shutdown();
            }
        }

// Helper method to validate run energy and patches
        private void validateRunEnergy() {
            if (Microbot.getClient().getEnergy() < 4000 && hasAllEmptyPatches() && state != RECHARING_RUN_ENERGY) {
                state = RECHARING_RUN_ENERGY;
                Microbot.log("Recharging run energy...");
                Rs2Inventory.useRestoreEnergyItem();
            } else if (state == RECHARING_RUN_ENERGY && Microbot.getClient().getEnergy() >= 4000) {
                state = STARTING;
            }
        }

        private boolean validateSeedsAndPatches() {
            if (!Rs2Inventory.hasItem(TitheFarmMaterial.getSeedForLevel().getName())) {
                return true;
            }
            return false;
        }



    private void startNextRound() {
        state = STARTING;
        routePosition = 0;
        routePass = 0;
    }

    private static List<TitheFarmPlant> route() {
        return plants.stream()
                .sorted(Comparator.comparingInt(TitheFarmPlant::getIndex))
                .collect(Collectors.toList());
    }

    private TitheFarmPlant nextOnRoute(List<TitheFarmPlant> route) {
        for (int checked = 0; checked < route.size() && routePass < ROUTE_PASSES; checked++) {
            if (routePosition >= route.size()) routePosition = 0;
            TitheFarmPlant plant = route.get(routePosition);
            if (routeStep(plant, routePass) != RouteStep.SKIP) return plant;
            routePosition++;
            if (routePosition >= route.size()) {
                routePosition = 0;
                routePass++;
            }
        }
        return null;
    }

    static RouteStep routeStep(TitheFarmPlant plant, int pass) {
        if (needsAction(plant)) return RouteStep.ACT;
        if (plant.isEmptyPatch()) {
            return pass == 0 && !plant.isHarvested() ? RouteStep.ACT : RouteStep.SKIP;
        }
        int watered = plant.wateredStage();
        return watered > 0 && watered == pass ? RouteStep.WAIT : RouteStep.SKIP;
    }

    private TitheFarmPlant plantToRescue(List<TitheFarmPlant> route, Instant now, WorldPoint playerLoc) {
        TitheFarmPlant rescue = null;
        Duration mostUrgent = null;
        for (int steps = 1; steps < route.size(); steps++) {
            TitheFarmPlant plant = route.get((routePosition + steps) % route.size());
            if (!needsWater(plant)) continue;
            Duration left = plant.timeUntilGrowth(now);
            if (left == null) continue;
            Duration reach = TIME_PER_ROUTE_STEP.multipliedBy(steps).plus(RESCUE_SAFETY);
            Duration window = RESCUE_WINDOW.plus(TIME_PER_TILE.multipliedBy(tilesTo(plant, playerLoc)));
            if (left.compareTo(reach) < 0 && left.compareTo(window) < 0
                    && (mostUrgent == null || left.compareTo(mostUrgent) < 0)) {
                rescue = plant;
                mostUrgent = left;
            }
        }
        return rescue;
    }

    private static TitheFarmPlant nearestDue(WorldPoint playerLoc) {
        return plants.stream()
                .filter(TitheFarmingScript::needsAction)
                .min(Comparator.<TitheFarmPlant>comparingInt(p -> tilesTo(p, playerLoc))
                        .thenComparingInt(TitheFarmPlant::getIndex))
                .orElse(null);
    }

    private static int tilesTo(TitheFarmPlant plant, WorldPoint playerLoc) {
        return WorldPoint.fromRegion(playerLoc.getRegionID(), plant.regionX, plant.regionY, playerLoc.getPlane())
                .distanceTo2D(playerLoc);
    }

    private static TitheFarmPlant lowestIndex(Predicate<TitheFarmPlant> needsAction) {
        return plants.stream()
                .filter(needsAction)
                .min(Comparator.comparingInt(TitheFarmPlant::getIndex))
                .orElse(null);
    }

    private static boolean needsAction(TitheFarmPlant plant) {
        return needsWater(plant) || plant.isValidToHarvest();
    }

    private static boolean needsWater(TitheFarmPlant plant) {
        return plant.isSeedling() || plant.isStage1() || plant.isStage2();
    }

    private static void clickPatch(TitheFarmPlant plant) {
        Rs2TileObjectModel model = plant.getGameObject();
        if (model == null) return;
        model.click();
    }

    private static void clickPatch(TitheFarmPlant plant, String action) {
        Rs2TileObjectModel model = plant.getGameObject();
        if (model == null) return;
        model.click(action);
    }

    private static boolean interactWithObject(int id, String action) {
        Rs2TileObjectModel model = Microbot.getRs2TileObjectCache().query()
                .withId(id)
                .nearest();
        if (model == null) {
            Microbot.log("Object id " + id + " not in scene");
            return false;
        }
        WorldPoint objectLoc = model.getWorldLocation();
        WorldPoint playerLoc = playerLocation();
        if (playerLoc != null && objectLoc.distanceTo2D(playerLoc) > MAX_OBJECT_CLICK_DISTANCE
                && Rs2Walker.walkMiniMap(objectLoc, 1)) {
            Microbot.log("Object id " + id + " is " + objectLoc.distanceTo2D(playerLoc) + " tiles away, walking...");
            return false;
        }
        return action == null ? model.click() : model.click(action);
    }

    private static void DropFertiliser() {
        if (Rs2Inventory.hasItem("Gricoller's fertiliser")) {
            Rs2Inventory.drop("Gricoller's fertiliser");
        }
    }

    private void refillWaterCans(TitheFarmingConfig config) {
        if (TitheFarmMaterial.hasGricollersCan()) {
            checkGricollerCharges();
            sleepUntil(() -> gricollerCanCharges != -1);
            if (gricollerCanCharges < config.gricollerCanRefillThreshold()) {
                walkToBarrel();
                Rs2Inventory.interact(ItemID.ZEAH_WATERINGCAN, "Use");
                Rs2TileObjectModel barrel = Microbot.getRs2TileObjectCache().query()
                        .withName("Water barrel")
                        .nearestOnClientThread();
                if (barrel != null) barrel.click();
                sleepUntil(Rs2Player::isAnimating, 10000);
            } else {
                state = PLANTING_SEEDS;
            }
        } else if (TitheFarmMaterial.hasWateringCanToBeFilled()) {
            walkToBarrel();
            Rs2Inventory.interact(TitheFarmMaterial.getWateringCanToBeFilled(), "Use");
            Rs2TileObjectModel barrel = Microbot.getRs2TileObjectCache().query()
                    .withId(ObjectID.WATER_BARREL1)
                    .nearest();
            if (barrel != null) barrel.click();
            sleepUntil(() -> Rs2Inventory.hasItemAmount(ItemID.WATERING_CAN_8, WATERING_CANS_AMOUNT), 60000);
        } else {
            state = PLANTING_SEEDS;
        }
    }

    private void walkToBarrel() {
        Rs2TileObjectModel barrel = Microbot.getRs2TileObjectCache().query()
                .withId(ObjectID.WATER_BARREL1)
                .nearest();
        if (barrel == null) return;
        WorldPoint barrelLoc = barrel.getWorldLocation();
        WorldPoint barrelPlayerLoc = playerLocation();
        if (barrelPlayerLoc == null) return;
        if (barrelLoc.distanceTo2D(barrelPlayerLoc) > DISTANCE_THRESHOLD_MINIMAP_WALK) {
            Rs2Walker.walkMiniMap(barrelLoc, 1);
            sleepUntil(Rs2Player::isMoving);
        }
        sleepUntil(() -> {
            WorldPoint loc = playerLocation();
            return loc != null && barrelLoc.distanceTo2D(loc) < DISTANCE_THRESHOLD_MINIMAP_WALK;
        });
    }

    private static WorldPoint playerLocation() {
        return Microbot.getClientThread().invoke(() -> {
            Player localPlayer = Microbot.getClient().getLocalPlayer();
            return localPlayer == null ? null : localPlayer.getWorldLocation();
        });
    }

    private void checkGricollerCharges() {
        gricollerCanCharges = -1;
        Rs2Inventory.interact(ItemID.ZEAH_WATERINGCAN, "check");
    }

    private void takeSeeds() {
        if (Rs2Inventory.hasItem(TitheFarmMaterial.getSeedForLevel().getName())) {
            Rs2Inventory.drop(TitheFarmMaterial.getSeedForLevel().getName());
            sleep(400, 600);
        }
        interactWithObject(ObjectID.TITHE_PLANT_SEED_TABLE, null);
        boolean result = Rs2Widget.sleepUntilHasWidget(TitheFarmMaterial.getSeedForLevel().getName());
        if (!result) return;
        Rs2Keyboard.keyPress(TitheFarmMaterial.getSeedForLevel().getOption());
        sleep(1000);
        Rs2Keyboard.typeString(String.valueOf(Rs2Random.betweenInclusive(1000, 10000)));
        sleep(600);
        Rs2Keyboard.enter();
        sleepUntil(() -> Rs2Inventory.hasItem(TitheFarmMaterial.getSeedForLevel().getName()));
    }

    private void enter() {
        interactWithObject(FARM_DOOR, null);
        sleepUntil(this::isInMinigame);
    }

    private boolean depositSack() {
        if (Rs2Inventory.hasItem(TitheFarmMaterial.getSeedForLevel().getFruitId())) {
            Microbot.log("Storing fruits into sack for experience...");
            Rs2TileObjectModel sack = Microbot.getRs2TileObjectCache().query()
                    .withId(ObjectID.TITHE_SACK_OF_FRUIT_EMPTY)
                    .nearest();
            if (sack == null) {
                Microbot.log("Sack not found in scene");
                return true;
            }
            WorldPoint sackLoc = sack.getWorldLocation();
            WorldPoint playerLoc = playerLocation();
            if (playerLoc == null) return true;
            if (sackLoc.distanceTo2D(playerLoc) > DISTANCE_THRESHOLD_MINIMAP_WALK) {
                Rs2Walker.walkMiniMap(sackLoc, 1);
                sleepUntil(Rs2Player::isMoving);
                sleepUntil(() -> {
                    WorldPoint loc = playerLocation();
                    return loc != null && sackLoc.distanceTo2D(loc) < DISTANCE_THRESHOLD_MINIMAP_WALK;
                });
            }
            sack.click();
            Rs2Player.waitForAnimation();
            return true;
        }
        return false;
    }

    private void leave() {
        interactWithObject(FARM_DOOR, null);
        sleepUntil(() -> !Rs2Inventory.hasItem(FERTILISER), 8000);
    }

    private boolean hasAllEmptyPatches() {
        return plants.stream().allMatch(p -> p.isEmptyPatch() || p.isDead());
    }

    private boolean isInMinigame() {
        return Rs2Widget.getWidget(15794178) != null;
    }
}
