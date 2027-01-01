package net.runelite.client.plugins.microbot.magetrainingarena;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Skill;
import net.runelite.api.WorldView;
import net.runelite.api.gameval.*;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.models.TileObjectType;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.magetrainingarena.enums.*;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2RunePouch;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.magic.*;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;

import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.mta.MTAPlugin;
import net.runelite.client.plugins.mta.alchemy.AlchemyRoomTimer;
import net.runelite.client.plugins.mta.telekinetic.TelekineticRoom;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;

import java.awt.event.KeyEvent;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static net.runelite.client.plugins.microbot.util.magic.Rs2Magic.getRs2Staff;
import static net.runelite.client.plugins.microbot.util.magic.Rs2Magic.getRs2Tome;

@Slf4j
public class MageTrainingArenaScript extends Script {
    
    public enum ScriptState {
        INITIALIZING,
        RUNNING,
        FINISHED,
        ERROR
    }
    
    @Getter
    private static final AtomicReference<ScriptState> scriptState = new AtomicReference<>(ScriptState.INITIALIZING);
    
    @Getter
    private static volatile String finishReason = "";

    private static boolean firstTime = false;

    private static final WorldPoint portalPoint = new WorldPoint(3363, 3318, 0);
    private static final WorldPoint bankPoint = new WorldPoint(3365, 3318, 1);
    static final int TELEKINETIC_CANVAS_ATTEMPTS = 2;
    static final int TELEKINETIC_MAX_STUCK = 5;
    static final int TELEKINETIC_MAX_RESETS = 3;
    static final int ENCHANT_SHAPE_SLOTS = 3;

    private MageTrainingArenaConfig config;
    private Rooms currentRoom;
    private int nextHpThreshold = 50;
    private int shapesToPick = 3;
    private int telekineticStuckCount = 0;
    private TelekineticRooms telekineticStuckRoom;
    private int telekineticResets = 0;

    @Getter
    private static MTAPlugin mtaPlugin;
    @Getter
    private static final Map<Points, Integer> currentPoints = Arrays.stream(Points.values()).collect(Collectors.toMap(x -> x, x -> -1));
    @Getter
    private static int bought;
    @Getter
    private static int buyable;

    public boolean run(MageTrainingArenaConfig config) {
        this.config = config;
        Microbot.log(String.format("repeatRoom: %s", config.repeatRoom()));
        Microbot.enableAutoRunOn = true;
        bought = 0;
        buyable = 0;
        telekineticStuckCount = 0;
        telekineticStuckRoom = null;
        telekineticResets = 0;
        Rs2Walker.disableTeleports = true;
        scriptState.set(ScriptState.RUNNING);
        finishReason = "";
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;
                if (mtaPlugin != null && !Microbot.getPluginManager().isActive(mtaPlugin)) return;

                if (!Rs2Magic.isSpellbook(Rs2Spellbook.MODERN)) {
                    Microbot.log("Wrong spellbook found...please use the modern spellbook for this script.");
                    sleep(5000);
                    return;
                }

                if (mtaPlugin == null) {
                    if (Microbot.getPluginManager() == null) return;

                    mtaPlugin = (MTAPlugin) Microbot.getPluginManager().getPlugins()
                            .stream().filter(x -> x instanceof net.runelite.client.plugins.mta.MTAPlugin)
                            .findFirst().orElse(null);

                    return;
                }

                if (handleFirstTime())
                    return;

                if (Rs2Player.getWorldLocation() == null)
                    return;

                currentRoom = getCurrentRoom();
                updatePoints();
                if (initPoints())
                    return;

                if (currentRoom == null) {
                    if (ensureInventory())
                        return;

                    if (currentPoints.entrySet().stream().allMatch(x -> getRequiredPoints().get(x.getKey()) * (config.buyRewards() ? 1 : (buyable + 1)) <= x.getValue())) {
                        if (config.buyRewards()) {
                            // For ALL_ITEMS, we just need to reach the points - no actual purchase
                            if (config.reward() == Rewards.ALL_ITEMS) {
                                Microbot.log("Reached required points for Collection Log completion! Goal achieved.");
                                finishWithSuccess("Collection Log completion achieved! All required points earned.");
                                return;
                            }
                            
                            var rewardToBuy = config.reward();
                            while (rewardToBuy.getPreviousReward() != null && !Rs2Inventory.contains(rewardToBuy.getPreviousReward().getItemId()))
                                rewardToBuy = rewardToBuy.getPreviousReward();

                            buyReward(rewardToBuy);
                        } else {
                            buyable = getRequiredPoints().entrySet().stream()
                                    .mapToInt(x -> currentPoints.get(x.getKey()) / x.getValue())
                                    .min().orElseThrow();
                        }
                        return;
                    }

                    var missingPoints = currentPoints.entrySet().stream()
                            .filter(entry -> {
                                var required = getRequiredPoints().get(entry.getKey()) * (config.buyRewards() ? 1 : (buyable + 1));
                                return required > entry.getValue()
                                        && Arrays.stream(Rooms.values())
                                        .anyMatch(room -> room.getPoints() == entry.getKey()
                                                && room.getRequirements().getAsBoolean());
                            })
                            .map(Map.Entry::getKey)
                            .collect(Collectors.toList());

                    if (!missingPoints.isEmpty()) {
                        var index = Rs2Random.between(0, missingPoints.size());
                        var nextRooms = Arrays.stream(Rooms.values())
                                .filter(room -> room.getPoints() == missingPoints.get(index))
                                .collect(Collectors.toList());

                        enterRoom(nextRooms.get(0));
                    } else {
                        Microbot.showMessage("MTA: Out of runes! Please restart the plugin after you restocked on runes.");
                        sleep(500);
                        finishWithError("Out of runes - please restock and restart.");
                    }
            } else if (config.repeatRoom()) {
                if (currentRoom != null) {
                    Microbot.log("Repeating room: " + currentRoom.name());
                    switch (currentRoom) {
                        case ALCHEMIST:
                            handleAlchemistRoom();
                            break;
                        case GRAVEYARD:
                            handleGraveyardRoom();
                            break;
                        case ENCHANTMENT:
                            handleEnchantmentRoom();
                            break;
                        case TELEKINETIC:
                            handleTelekineticRoom();
                            break;
                    }
                }
            } else if (!currentRoom.getRequirements().getAsBoolean()
                    || currentPoints.get(currentRoom.getPoints()) >= getRequiredPoints().get(currentRoom.getPoints()) * (config.buyRewards() ? 1 : (buyable + 1))) {
                // Deposit items before leaving to maximize points
                if (currentRoom == Rooms.ENCHANTMENT && Rs2Inventory.contains(ItemID.MAGICTRAINING_ENCHAN_SHAPEORB)) {
                    Microbot.getRs2TileObjectCache().query().interact(ObjectID.MAGICTRAINING_ENCHA_HOLE, "Deposit");
                    Rs2Player.waitForWalking();
                }
                if (currentRoom == Rooms.GRAVEYARD && Rs2Inventory.contains(ItemID.BANANA, ItemID.PEACH)) {
                    interactAt(new WorldPoint(3354, 9639, 1), "Deposit");
                    Rs2Inventory.waitForInventoryChanges(5000);
                }
                leaveRoom();
            } else {
                switch (currentRoom) {
                    case ALCHEMIST:
                        handleAlchemistRoom();
                        break;
                    case GRAVEYARD:
                        handleGraveyardRoom();
                        break;
                    case ENCHANTMENT:
                        handleEnchantmentRoom();
                        break;
                    case TELEKINETIC:
                        handleTelekineticRoom();
                        break;
                }
            }

                sleepGaussian(600, 150);
            } catch (Exception ex) {
                if (ex instanceof InterruptedException
                        || ex.getCause() instanceof InterruptedException)
                    return;

                System.out.println(ex.getMessage());
                ex.printStackTrace(System.out);
                Microbot.log("MTA Exception: " + ex.getMessage());
            }
        }, 0, 10, TimeUnit.MILLISECONDS);
        return true;
    }

    private boolean ensureInventory() {
        var reward = config.reward();
        var previousRewards = new ArrayList<Integer>();
        while (reward.getPreviousReward() != null) {
            reward = reward.getPreviousReward();
            previousRewards.add(reward.getItemId());
        }

        Predicate<Rs2ItemModel> additionalItemPredicate = x -> !x.getName().toLowerCase().contains("rune")
                && !x.getName().toLowerCase().contains("staff")
                && !x.getName().toLowerCase().contains("tome")
                && !previousRewards.contains(x.getId())
                && !x.getName().toLowerCase().contains("bass");

        if (Rs2Inventory.contains(additionalItemPredicate)) {
            if (!Rs2Bank.walkToBankAndUseBank())
                return true;

            Rs2Bank.depositAll(additionalItemPredicate);
            return true;
        }

        return false;
    }

    private boolean initPoints() {
        if (currentPoints.values().stream().anyMatch(x -> x == -1)) {
            if (currentRoom != null)
                leaveRoom();
            else
                Rs2Walker.walkTo(portalPoint);

            return true;
        }

        return false;
    }

    private void updatePoints() {
        for (var points : currentPoints.entrySet()) {
            int gain = 0;
            if (points.getKey() == Points.ALCHEMIST && currentRoom == Rooms.ALCHEMIST && Rs2Inventory.hasItem("Coins"))
                gain = Rs2Inventory.get("Coins").getQuantity() / 100;

            var widget = Rs2Widget.getWidget(points.getKey().getWidgetId(), points.getKey().getChildId());
            if (widget != null && !Microbot.getClientThread().runOnClientThreadOptional(widget::isHidden).orElse(false))
                currentPoints.put(points.getKey(), Integer.parseInt(widget.getText().replace(",", "")));
            else {
                var roomWidget = Rs2Widget.getWidget(points.getKey().getRoomWidgetId(), points.getKey().getRoomChildId());
                if (roomWidget != null)
                    currentPoints.put(points.getKey(), Integer.parseInt(roomWidget.getText().replace(",", "")) + gain);
            }
        }
    }

    private Map<Points, Integer> getRequiredPoints() {
        return getRequiredPoints(config);
    }

    public static Map<Points, Integer> getRequiredPoints(MageTrainingArenaConfig config) {
        var currentReward = config.reward();
        var requiredPoints = currentReward.getPoints().entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        while (currentReward.getPreviousReward() != null) {
            currentReward = currentReward.getPreviousReward();
            if (Rs2Inventory.contains(currentReward.getItemId()))
                break;

            for (var points : requiredPoints.entrySet())
                points.setValue(points.getValue() + currentReward.getPoints().get(points.getKey()));
        }

        return requiredPoints;
    }

    private void handleEnchantmentRoom() {
        MagicAction enchant;
        var magicLevel = Microbot.getClient().getBoostedSkillLevel(Skill.MAGIC);

        if (magicLevel >= 87 && currentRoom.getRequirements().getAsBoolean()) {
            enchant = MagicAction.ENCHANT_ONYX_JEWELLERY;
        } else if (magicLevel >= 68 && currentRoom.getRequirements().getAsBoolean()) {
            enchant = MagicAction.ENCHANT_DRAGONSTONE_JEWELLERY;
        } else if (magicLevel >= 57 && currentRoom.getRequirements().getAsBoolean()) {
            enchant = MagicAction.ENCHANT_DIAMOND_JEWELLERY;
        } else if (magicLevel >= 49 && currentRoom.getRequirements().getAsBoolean()) {
            enchant = MagicAction.ENCHANT_RUBY_JEWELLERY;
        } else if (magicLevel >= 27 && currentRoom.getRequirements().getAsBoolean()) {
            enchant = MagicAction.ENCHANT_EMERALD_JEWELLERY;
        } else {
            enchant = MagicAction.ENCHANT_SAPPHIRE_JEWELLERY;
        }

        if (areRoomRequirementsInvalid()) {
            if (!config.repeatRoom()) {
                leaveRoom();
            }
            return;
        }

        if (shouldDepositOrbs(Rs2Inventory.isFull(), Rs2Inventory.contains(ItemID.MAGICTRAINING_ENCHAN_SHAPEORB), Rs2Inventory.contains(ItemID.MAGICTRAINING_DRAGONSTONE))) {
            if (!Rs2Walker.walkTo(new WorldPoint(3363, 9640, 0)))
                return;

            Microbot.getRs2TileObjectCache().query().interact(ObjectID.MAGICTRAINING_ENCHA_HOLE, "Deposit");
            Rs2Player.waitForWalking();
            return;
        }

        boolean successFullLoot = shouldLootDragonstone(Rs2Inventory.emptySlotCount())
                && Microbot.getRs2TileItemCache().query().withId(ItemID.MAGICTRAINING_DRAGONSTONE).interact("Take") && Rs2Inventory.waitForInventoryChanges(5000);

        if (successFullLoot && Rs2Inventory.emptySlotCount() > 0)
            return;

        var bonusShape = getBonusShape();
        if (bonusShape == null) return;
        Rs2TileObjectModel object = Microbot.getRs2TileObjectCache().query().withId(bonusShape.getObjectId()).where(obj -> Rs2Camera.isTileOnScreen(obj.getLocalLocation())).nearest();
        if (object == null) {
            var index = Rs2Random.between(0, 4);
            Rs2Walker.walkTo(new WorldPoint[]{
                    new WorldPoint(3347, 9655, 0),
                    new WorldPoint(3378, 9655, 0),
                    new WorldPoint(3379, 9624, 0),
                    new WorldPoint(3346, 9624, 0)
            }[index]);
            Rs2Player.waitForWalking();
            return;
        }
        int itemId;
        if (Rs2Inventory.contains(ItemID.MAGICTRAINING_DRAGONSTONE))
            itemId = ItemID.MAGICTRAINING_DRAGONSTONE;
        else
            itemId = bonusShape.getItemId();
        if (Rs2Inventory.contains(ItemID.MAGICTRAINING_DRAGONSTONE) || Rs2Inventory.count(itemId) >= shapesToPick) {
            shapesToPick = Rs2Random.between(2, 4);
            int countBefore = Rs2Inventory.count(itemId);

            Rs2Magic.cast(enchant);
            sleepUntil(() -> Rs2Tab.getCurrentTab() == InterfaceTab.INVENTORY);
            sleepGaussian(600, 150);
            Rs2Inventory.interact(itemId);

            sleepUntil(() -> itemId == ItemID.MAGICTRAINING_DRAGONSTONE
                    ? Rs2Inventory.count(itemId) < countBefore
                    : !Rs2Inventory.contains(itemId) || bonusShape != getBonusShape(), 20000);
        } else if (object.click("Take-from")) {
            Rs2Inventory.waitForInventoryChanges(1000);
        } else if (isFartherThan(Rs2Player.getWorldLocation(), object.getWorldLocation(), 10)){
            Rs2Walker.walkFastCanvas(object.getWorldLocation());
        }
    }

    private EnchantmentShapes getBonusShape() {
        for (var shape : EnchantmentShapes.values())
            if (Rs2Widget.isWidgetVisible(shape.getWidgetId(), shape.getWidgetChildId()))
                return shape;

        return null;
    }

    private void handleTelekineticRoom() {
        if (areRoomRequirementsInvalid()) {
            if (!config.repeatRoom()) {
                leaveRoom();
            }
            return;
        }

        var teleRoom = findTelekineticRoom(Rs2Player.getWorldLocation());
        if (teleRoom == null) return;
        if (teleRoom != telekineticStuckRoom) {
            telekineticStuckRoom = teleRoom;
            telekineticStuckCount = 0;
        }

        var room = mtaPlugin.getTelekineticRoom();

        // Walk to maze if guardian is not visible
        WorldPoint target;
        if (room.getTarget() != null)
            target = room.getTarget();
        else {
            Rs2Walker.walkTo(teleRoom.getMaze(), 4);
            sleepUntil(() -> room.getTarget() != null, 10_000);
            // MageTrainingArenaScript is dependent on the official mage arena plugin of runelite
            // In some cases it glitches out and target is not defined by an arrow, in this case we will reset them room
            if (room.getTarget() == null) {
                Microbot.log("Something seems wrong, room target was still not found...leaving room to reset.");
                leaveRoom();
                return;
            }
            target = room.getTarget();
            sleep(400, 600);
        }

        var localTarget = Microbot.getClientThread().invoke(() -> toLocalTarget(Microbot.getClient().getTopLevelWorldView(), target));
        if (localTarget == null) return;
        var targetConverted = Microbot.getClientThread().invoke(() -> WorldPoint.fromLocalInstance(Microbot.getClient(), localTarget));

        if (Rs2Camera.getZoom() < 40 || Rs2Camera.getZoom() > 60) {
            Rs2Camera.setZoom(Rs2Random.betweenInclusive(40,60));
        }

        var guardian = new Rs2NpcModel(room.getGuardian());

        if (guardian.getWorldLocation().equals(room.getFinishLocation())) {
            sleepUntil(() -> room.getGuardian().getId() == NpcID.MAGICTRAINING_GUARD_MAZE_COMPLETE);
            sleep(200, 400);
            new Rs2NpcModel(room.getGuardian()).click("New-maze");
            sleepUntil(() -> hasLeftTelekineticRoom(Rs2Player.getWorldLocation(), teleRoom));
        } else {
            while (isAwayFrom(Rs2Player.getWorldLocation(), targetConverted)
                    && !isLocalDestination(localTarget)) {
                var before = Rs2Player.getWorldLocation();
                if (useCanvasClick(telekineticStuckCount) && Rs2Camera.isTileOnScreen(localTarget)) {
                    Rs2Player.toggleRunEnergy(true);
                    Rs2Walker.walkFastLocal(localTarget);
                    sleepUntil(Rs2Player::isMoving, 1800);
                } else {
                    Rs2Walker.walkTo(targetConverted);
                }
                sleepUntil(() -> !Rs2Player.isMoving());
                var after = Rs2Player.getWorldLocation();
                telekineticStuckCount = nextStuckCount(before, after, telekineticStuckCount);
                if (telekineticStuckCount == 0) {
                    telekineticResets = 0;
                    continue;
                }
                logStuckClick(telekineticStuckCount, after, targetConverted, localTarget);
                if (shouldLeaveStuckMaze(telekineticStuckCount)) {
                    telekineticStuckCount = 0;
                    telekineticResets++;
                    if (shouldStopAfterResets(telekineticResets)) {
                        finishWithError("Can't move through the telekinetic maze after " + TELEKINETIC_MAX_RESETS + " resets. Walk out of the room and restart the script.");
                        return;
                    }
                    Microbot.log("Can't reach the next telekinetic maze tile after " + TELEKINETIC_MAX_STUCK + " tries, leaving the room to reset the maze. The script will continue automatically.");
                    leaveRoom();
                    return;
                }
                if (!Rs2Camera.isTileOnScreen(localTarget))
                    Rs2Camera.turnTo(localTarget);
                return;
            }

            if (Rs2Player.getWorldLocation() == null)
                return;

            boolean noTelegrabProjectile = Microbot.getClientThread()
                    .runOnClientThreadOptional(() -> StreamSupport.stream(Microbot.getClient().getProjectiles().spliterator(), false)
                            .noneMatch(x -> x.getId() == SpotanimID.TELEGRAB_TRAVEL))
                    .orElse(true);
            var position = Microbot.getClientThread().invoke(room::getPosition);
            if (!Rs2Player.isAnimating()
                    && !Rs2Player.isMoving()
                    && noTelegrabProjectile
                    && !TelekineticRoom.getMoves().isEmpty()
                    && TelekineticRoom.getMoves().peek() == position
                    && room.getGuardian().getId() != NpcID.MAGICTRAINING_GUARD_MAZE_MOVING
                    && !room.getGuardian().getLocalLocation().equals(room.getDestination())) {
                Rs2Magic.cast(MagicAction.TELEKINETIC_GRAB);
                sleepGaussian(600, 150);
                if (Rs2Random.dicePercentage(50)) {
                    Rs2Camera.turnTo(room.getGuardian());
                }
                new Rs2NpcModel(room.getGuardian()).click();
                sleepUntil(()->room.getGuardian().getId() != NpcID.MAGICTRAINING_GUARD_MAZE_MOVING);
            }
        }
    }

    static LocalPoint toLocalTarget(WorldView worldView, WorldPoint target) {
        if (worldView == null || target == null) return null;
        return LocalPoint.fromWorld(worldView, new WorldPoint(target.getX(), target.getY(), worldView.getPlane()));
    }

    static TelekineticRooms findTelekineticRoom(WorldPoint location) {
        if (location == null) return null;
        return Arrays.stream(TelekineticRooms.values())
                .filter(x -> location.distanceTo(x.getArea()) == 0)
                .findFirst().orElse(null);
    }

    static boolean hasLeftTelekineticRoom(WorldPoint location, TelekineticRooms teleRoom) {
        return location != null && location.distanceTo(teleRoom.getArea()) != 0;
    }

    static boolean isAwayFrom(WorldPoint location, WorldPoint target) {
        return location != null && !location.equals(target);
    }

    static boolean isStuck(WorldPoint before, WorldPoint after) {
        return before != null && before.equals(after);
    }

    static int nextStuckCount(WorldPoint before, WorldPoint after, int stuckCount) {
        return isStuck(before, after) ? stuckCount + 1 : 0;
    }

    static boolean useCanvasClick(int stuckCount) {
        return stuckCount < TELEKINETIC_CANVAS_ATTEMPTS;
    }

    static boolean shouldLeaveStuckMaze(int stuckCount) {
        return stuckCount >= TELEKINETIC_MAX_STUCK;
    }

    static boolean shouldStopAfterResets(int resets) {
        return resets >= TELEKINETIC_MAX_RESETS;
    }

    private static boolean isLocalDestination(LocalPoint localTarget) {
        return Objects.equals(Microbot.getClientThread().invoke(() -> Microbot.getClient().getLocalDestinationLocation()), localTarget);
    }

    private static void logStuckClick(int tries, WorldPoint player, WorldPoint target, LocalPoint localTarget) {
        String scene = Microbot.getClientThread().invoke(() -> {
            var client = Microbot.getClient();
            var localPlayer = client.getLocalPlayer();
            return "playerLocal=" + (localPlayer == null ? null : localPlayer.getLocalLocation())
                    + " destination=" + client.getLocalDestinationLocation()
                    + " plane=" + client.getTopLevelWorldView().getPlane();
        });
        log.info("[MTA] Telekinetic walk did not move the player (try {}): player={} target={} localTarget={} {}",
                tries, player, target, localTarget, scene);
    }

    static boolean isFartherThan(WorldPoint location, WorldPoint target, int distance) {
        return location != null && location.distanceTo(target) > distance;
    }

    static boolean shouldDepositOrbs(boolean inventoryFull, boolean hasOrbs, boolean hasDragonstones) {
        return inventoryFull && hasOrbs && !hasDragonstones;
    }

    static boolean shouldLootDragonstone(int emptySlots) {
        return emptySlots > ENCHANT_SHAPE_SLOTS;
    }

    static MagicAction getBonesSpell() {
        return Rs2Magic.canCast(MagicAction.BONES_TO_PEACHES) ? MagicAction.BONES_TO_PEACHES : MagicAction.BONES_TO_BANANAS;
    }

    private void handleGraveyardRoom() {
        if (areRoomRequirementsInvalid()) {
            if (!config.repeatRoom()) {
                leaveRoom();
            }
            return;
        }

        var boneGoal = 28 - Rs2Inventory.items().filter(x -> x.getName().equalsIgnoreCase("Animals' bones")).count();
        if (mtaPlugin.getGraveyardRoom().getCounter() != null && mtaPlugin.getGraveyardRoom().getCounter().getCount() >= boneGoal) {
            Rs2Magic.cast(getBonesSpell());
            Rs2Player.waitForAnimation();
            if(!Rs2Tab.isCurrentTab(InterfaceTab.INVENTORY)){
                sleep(500,1000);
                Rs2Tab.switchTo(InterfaceTab.INVENTORY);
                sleep(500,1000);
        }
            return;
        }

        if (Rs2Inventory.contains(ItemID.BANANA, ItemID.PEACH)) {
            var currentHp = Microbot.getClient().getBoostedSkillLevel(Skill.HITPOINTS);
            var maxHp = Microbot.getClient().getRealSkillLevel(Skill.HITPOINTS);
            if ((currentHp * 100) / maxHp < nextHpThreshold) {
                var hasPeaches = Rs2Inventory.contains(ItemID.PEACH);
                var maxAmountToEat = (maxHp - currentHp) / (hasPeaches ? 8 : 2);
                var amountToEat = Rs2Random.between(Math.min(2, maxAmountToEat), Math.min(6, maxAmountToEat));
                nextHpThreshold = Rs2Random.between(config.healingThresholdMin(), config.healingThresholdMax());
                for (int i = 0; i < amountToEat; i++) {
                    Rs2Inventory.interact(hasPeaches ? ItemID.PEACH : ItemID.BANANA, "eat");

                    if (i < amountToEat - 1)
                        sleepGaussian(1400, 350);
                }
            }
            if (Rs2Inventory.contains(ItemID.BANANA, ItemID.PEACH)) {
            interactAt(new WorldPoint(3354, 9639, 1), "Deposit");
                Rs2Inventory.waitForInventoryChanges(5000);
        }
            return;
        }
        if (mtaPlugin.getGraveyardRoom().getCounter() == null){
            interactAt(new WorldPoint(3352, 9637, 1), "Grab");
            sleepUntil(()->!Rs2Player.isMoving() && Rs2Inventory.waitForInventoryChanges(2000));
        }
        while (mtaPlugin.getGraveyardRoom().getCounter() != null && mtaPlugin.getGraveyardRoom().getCounter().getCount() < boneGoal && isRunning()){
            System.out.println("Plugin Counter: " + mtaPlugin.getGraveyardRoom().getCounter().getCount() + " boneGoal: " + boneGoal);
            interactAt(new WorldPoint(3352, 9637, 1), "Grab");
            Rs2Inventory.waitForInventoryChanges(5000);
            boneGoal = (Rs2Inventory.items().filter(x -> x.getName().equalsIgnoreCase("Animals' bones")).count()+Rs2Inventory.emptySlotCount());
            sleepGaussian(400, 150);
        }
    }

    private void handleAlchemistRoom() {
        if (areRoomRequirementsInvalid()) {
            if (!config.repeatRoom()) {
                leaveRoom();
            }
            return;
        }

        var room = mtaPlugin.getAlchemyRoom();
        var best = room.getBest();
        var item = Rs2Inventory.getLast(best.getId());
        if (item != null) {
            sleep(50,150);
            Rs2Magic.alch(item);
            return;
        }else {
            Rs2Inventory.dropAll(6897,6896,6895,6894,6893);
        }

        var timer = (AlchemyRoomTimer) Microbot.getInfoBoxManager().getInfoBoxes().stream()
                .filter(x -> x instanceof AlchemyRoomTimer)
                .findFirst().orElse(null);
        if (timer == null || Integer.parseInt(timer.getText().split(":")[1]) < 2) {
            Rs2Walker.walkTo(3364, 9636, 2, 2);
            return;
        }

        if (room.getSuggestion() == null) {
            Microbot.getClientThread().invoke(() -> Microbot.getRs2TileObjectCache().query().withName("Cupboard").interact("Search"));
            sleep(300,600);

            if (sleepUntilTrue(Rs2Player::isMoving, 100, 1000))
                sleepUntil(() -> !Rs2Player.isMoving());
        } else {
            new Rs2TileObjectModel(room.getSuggestion().getGameObject()).click("Take-5");
            Rs2Inventory.waitForInventoryChanges(3000);
            sleep(300,600);
        }
    }

    private boolean areRoomRequirementsInvalid() {
        if (!currentRoom.getRequirements().getAsBoolean()) {
            Microbot.log("You're missing room requirements. Please restock or fix your staves settings.");
            if (!config.repeatRoom()) {
                sleep(5000);
            }
            return true;
        }
        return false;
    }

    private void buyReward(Rewards reward) {
        if (!Rs2Walker.walkTo(bankPoint))
            return;

        if (!Rs2Widget.isWidgetVisible(197, 0)) {
            Microbot.getRs2NpcCache().query().withId(NpcID.MAGICTRAINING_GUARD_REWARDS).interact("Trade-with");
            sleepUntil(() -> Rs2Widget.isWidgetVisible(197, 0));
            sleepGaussian(600, 150);
            return;
        }

        Rs2Inventory.waitForInventoryChanges(() -> {
            var rewardContainer = Rs2Widget.getWidget(197, 11);
            if (rewardContainer == null) return;
            var rewardWidgets = rewardContainer.getDynamicChildren();
            var index = findRewardIndex(rewardWidgets, reward.getItemId());
            if (index < 0) return;
            Rs2Widget.clickWidgetFast(rewardWidgets[index], index);
            sleepGaussian(600, 150);
            Rs2Widget.clickWidget(197, 9);
            sleepGaussian(600, 150);
            Rs2Keyboard.keyPress(KeyEvent.VK_ESCAPE);
        });

        if (reward == config.reward()) {
            bought++;
        }
        
        // Check if we've achieved our goal - stop when we have the final target item
        if (Rs2Inventory.contains(config.reward().getItemId())) {
            Microbot.log("Successfully obtained " + config.reward().toString() + "! Goal achieved.");
            finishWithSuccess("Successfully obtained " + config.reward().toString() + "! Goal achieved.");
        }
    }

    static int findRewardIndex(Widget[] rewardWidgets, int itemId) {
        if (rewardWidgets == null) return -1;
        for (int i = 0; i < rewardWidgets.length; i++) {
            if (rewardWidgets[i] != null && rewardWidgets[i].getItemId() == itemId) return i;
        }
        return -1;
    }

    public static Rooms getCurrentRoom() {
        return findRoom(Rs2Player.getWorldLocation());
    }

    static Rooms findRoom(WorldPoint location) {
        if (location == null) return null;
        for (var room : Rooms.values()) {
            if (room == Rooms.TELEKINETIC && findTelekineticRoom(location) != null
                    || room.getArea() != null && location.distanceTo(room.getArea()) == 0)
                return room;
        }

        return null;
    }

    public static void enterRoom(Rooms room) {
        if (!Rs2Walker.walkTo(portalPoint))
            return;

        Microbot.getRs2TileObjectCache().query().interact(room.getTeleporter(), "Enter");
        Rs2Player.waitForAnimation();
        if (Rs2Widget.hasWidget("You must talk to the Entrance Guardian"))
            firstTime = true;
    }

    public static void leaveRoom() {
        var room = getCurrentRoom();

        if (room == null)
            return;

        WorldPoint exit = null;
        if (room != Rooms.TELEKINETIC)
            exit = room.getExit();
        else {
            var teleRoom = findTelekineticRoom(Rs2Player.getWorldLocation());
            if (teleRoom == null)
                return;
            exit = teleRoom.getExit();
        }

        if (!Rs2Walker.walkTo(exit))
            return;

        Microbot.getRs2TileObjectCache().query().interact(ObjectID.MAGICTRAINING_RETURNDOOR, "Enter");
        Rs2Player.waitForWalking();
    }

    private boolean handleFirstTime() {
        if (firstTime) {
            if (!Rs2Walker.walkTo(new WorldPoint(3363, 3304, 0)))
                return true;

            if (!Rs2Dialogue.isInDialogue())
                Microbot.getRs2NpcCache().query().withId(NpcID.MAGICTRAINING_GUARD_ENTRANCE).interact("Talk-to");
            else if (Rs2Dialogue.hasSelectAnOption() && Rs2Widget.hasWidget("I'm new to this place"))
                Rs2Widget.clickWidget("I'm new to this place");
            else if (Rs2Dialogue.hasSelectAnOption() && Rs2Widget.hasWidget("Thanks, bye!")) {
                Rs2Widget.clickWidget("Thanks, bye!");
                firstTime = false;
            } else
                Rs2Dialogue.clickContinue();

            return true;
        }

        return false;
    }

    private void finishWithSuccess(String reason) {
        finishReason = reason;
        scriptState.set(ScriptState.FINISHED);
        Microbot.log("[MTA] " + reason);
        shutdown();
    }
    
    private void finishWithError(String reason) {
        finishReason = reason;
        scriptState.set(ScriptState.ERROR);
        Microbot.log("[MTA] Error: " + reason);
        shutdown();
    }

    @Override
    public void shutdown() {
        super.shutdown();
        // Reset state for next run
        if (scriptState.get() == ScriptState.RUNNING) {
            scriptState.set(ScriptState.INITIALIZING);
        }
    }

    /**
     * Attempts to equip the best available {@code staff} from inventory that reduces the rune cost of a spell.
     * This method also accounts for any equipped or equippable {@code tome} in the shield slot which may provide passive rune substitution.
     *
     * <p>The method evaluates all available staff+tome combinations, selects the one with the highest effective rune savings,
     * equips the staff if not already equipped, and verifies that the spell is now castable with the resulting equipment and runes.
     *
     * <p><strong>Logic Summary:</strong>
     * <ul>
     *     <li>Scans equipped weapon/shield and inventory for candidate staff and tome combinations</li>
     *     <li>Simulates rune savings provided by each staff+tome combo</li>
     *     <li>Verifies castability after accounting for free runes and available inventory/pouch supply</li>
     *     <li>Equips the best staff (if not already equipped) and confirms the spell is ready for casting</li>
     * </ul>
     *
     * <p>A staff is optional: without one, this method returns {@code true} when the inventory and pouch runes,
     * plus any runes provided by an equipped tome, cover the spell.
     *
     * @param requiredRunes The runes one cast of the spell uses.
     * @param hasRunePouch {@code true} if the player's rune pouch is available and should be included in rune calculations.
     * @return {@code true} if the spell is castable with the best available staff, or without a staff (considering any tome); {@code false} otherwise.
     *
     * <p><strong>Side effects:</strong> May trigger staff equipping from inventory. No tome swapping is performed — only passively recognized if equipped.</p>
     */
    public static boolean tryEquipBestStaffAndCast(Map<Runes, Integer> requiredRunes, boolean hasRunePouch) {
        List<Rs2ItemModel> candidates = new ArrayList<>();
        Rs2ItemModel equipped = Rs2Equipment.get(EquipmentInventorySlot.WEAPON);
        if (equipped != null) candidates.add(equipped);
        candidates.addAll(Rs2Inventory.items().collect(Collectors.toList()));

        Rs2Tome equippedTome = Rs2Tome.NONE;
        Rs2ItemModel shield = Rs2Equipment.get(EquipmentInventorySlot.SHIELD);
        if (shield != null) equippedTome = getRs2Tome(shield.getId());

        Map<Runes, Integer> inventoryRunes = new EnumMap<>(Runes.class);
        Rs2Inventory.items().forEach(item -> {
            Runes rune = Runes.byItemId(item.getId());
            if (rune != null) {
                inventoryRunes.merge(rune, item.getQuantity(), Integer::sum);
            }
        });

        if (hasRunePouch) {
            Rs2RunePouch.getRunes().forEach((id, qty) -> {
                Runes rune = Runes.byItemId(id.getItemId());
                if (rune != null) {
                    inventoryRunes.merge(rune, qty, Integer::sum);
                }
            });
        }

        int maxSavings = -1;
        Integer bestStaffId = null;
        Set<Runes> bestProvidedRunes = null;

        for (Rs2ItemModel staffItem : candidates) {
            Rs2Staff staff = getRs2Staff(staffItem.getId());
            if (staff == Rs2Staff.NONE) continue;

            Set<Runes> providedRunes = new HashSet<>(staff.getRunes());
            if (equippedTome != Rs2Tome.NONE) providedRunes.addAll(equippedTome.getRunes());

            boolean castable = true;
            int savings = 0;

            for (Map.Entry<Runes, Integer> entry : requiredRunes.entrySet()) {
                if (providedRunes.contains(entry.getKey())) {
                    savings += entry.getValue();
                    continue;
                }
                if (inventoryRunes.getOrDefault(entry.getKey(), 0) < entry.getValue()) {
                    castable = false;
                    break;
                }
            }

            if (castable && savings > maxSavings) {
                maxSavings = savings;
                bestStaffId = staff.getItemID();
                bestProvidedRunes = providedRunes;
            }
        }

        if (bestStaffId != null) {
            if (!Rs2Equipment.isWearing(bestStaffId)) {
                Rs2Inventory.wear(bestStaffId);
            }

            Set<Runes> activeRunes = new HashSet<>(bestProvidedRunes);
            Rs2ItemModel activeShield = Rs2Equipment.get(EquipmentInventorySlot.SHIELD);
            if (activeShield != null) {
                Rs2Tome newTome = getRs2Tome(activeShield.getId());
                if (newTome != Rs2Tome.NONE) activeRunes.addAll(newTome.getRunes());
            }

            return coversRequiredRunes(requiredRunes, activeRunes, inventoryRunes);
        }

        return coversRequiredRunes(requiredRunes, equippedTome.getRunes(), inventoryRunes);
    }

    public static boolean tryEquipBestStaffAndCast(Rs2Spells spell, boolean hasRunePouch) {
        return tryEquipBestStaffAndCast(spell.getRequiredRunes(), hasRunePouch);
    }

    private static boolean coversRequiredRunes(Map<Runes, Integer> requiredRunes, Collection<Runes> providedRunes, Map<Runes, Integer> availableRunes) {
        return requiredRunes.entrySet().stream()
                .allMatch(entry -> providedRunes.contains(entry.getKey())
                        || availableRunes.getOrDefault(entry.getKey(), 0) >= entry.getValue());
    }


    private static boolean interactAt(WorldPoint location, String action) {
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        if (playerLocation == null) return false;
        Rs2TileObjectModel object = Microbot.getRs2TileObjectCache().query()
                .fromWorldView()
                .where(o -> location.equals(o.getTileObject().getWorldLocation()))
                .toList().stream()
                .min(Comparator.comparing((Rs2TileObjectModel o) -> o.getTileObjectType() != TileObjectType.GAME)
                        .thenComparingInt(o -> o.getTileObject().getWorldLocation().distanceTo(playerLocation)))
                .orElse(null);
        return object != null && object.click(action);
    }
}
