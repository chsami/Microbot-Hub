package net.runelite.client.plugins.microbot.aiocamdozaal;

import net.runelite.api.Actor;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.Point;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.grounditem.LootingParameters;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2GroundItem;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.misc.Rs2Food;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class AIOCamdozScript extends Script {
    enum State {
        BANKING,
        MINING,
        WALKING_TO_ROCKS,
        WALKING_TO_ANVIL,
        WALKING_TO_BANK,
        WALKING_TO_FISH,
        WALKING_TO_GOLEM,
        FISHING,
        PROCESSING
    }

    State state = State.WALKING_TO_BANK;

    List<Rs2TileObjectModel> mineableRocks = new ArrayList<>();

    int[] pickaxeIds = new int[0];
    int netToUse;

    int lastInteractedBarroniteID = 41548;
    int[] miningAnimationIds = new int[0];

    int targetFishingAnimationID = 0;
    boolean processTwice = false;

    WorldPoint bankLocation = new WorldPoint(2978, 5798, 0);

    static final WorldPoint FISHING_LOCATION = new WorldPoint(2930, 5776, 0);
    static final int FISHING_AREA_RANGE = 5;
    static final int FISHING_SPOT_ID = 10686;

    static final int RUBBLE_WAKING_ANIMATION_ID = 8944;
    static final int GOLEM_AWAKEN_TIMEOUT_MS = 10000;

    List<Rs2NpcModel> golems = new ArrayList<>();
    List<Rs2NpcModel> rubbles = new ArrayList<>();
    List<Rs2NpcModel> golemsAttackingPlayer = new ArrayList<>();

    public boolean run(AIOCamdozConfig config) {
        Microbot.enableAutoRunOn = false;
        SetMyAntiban(0.08, 2, 15, 0.6);
        state = State.WALKING_TO_BANK;

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;
                if (Microbot.pauseAllScripts.get()) return;
                if (Rs2AntibanSettings.microBreakActive) return;
                long startTime = System.currentTimeMillis();

                switch (config.CurrentActivity()) {
                    case MINE_AND_SMITH:
                        GetConfigPickaxe(config);
                        MineAndSmith();
                        break;
                    case FISH_AND_PROCESS:
                        GetConfigNet(config);
                        FishAndCook();
                        break;
                    case FIGHT_GOLEM:
                        FightGolem(config);
                        break;
                }

                long endTime = System.currentTimeMillis();
                long totalTime = endTime - startTime;
                //System.out.println("Total time for loop " + totalTime);

            } catch (Exception ex) {
                System.out.println(ex.getMessage());
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    @Override
    public void shutdown() {
        super.shutdown();
    }

    private void MineAndSmith() {
        boolean hasPickaxe, hasHammer;
        WorldPoint barroniteLocation = new WorldPoint(2938, 5810, 0);
        int tileDistance = 5;

        int[] miningObjectIDs = {41547, 41548};
        int[] miningObjectIDsReverse = {41548, 41547};

        WorldPoint barroniteCrusherLocation = new WorldPoint(2957, 5807, 0);
        int crusherID = ObjectID.CAMDOZAAL_ANVIL;
        int smithingAnimationID = 898;

        int[] possibleBarroniteDepositLoots = {
                ItemID.BARRONITE_MACE_1,
                ItemID.IMCANDO_HAMMER_BROKEN,
                ItemID.CAMDOZAAL_RELIC_3,
                ItemID.CAMDOZAAL_RELIC_5,
                ItemID.CAMDOZAAL_RELIC_1,
                ItemID.CAMDOZAAL_RELIC_2,
                ItemID.CAMDOZAAL_RELIC_4
        };

        switch (state) {
            case WALKING_TO_ROCKS:
                if (!Rs2Equipment.isWearing(pickaxeIds)) {
                    state = State.WALKING_TO_BANK;
                }
                if (Rs2Inventory.isFull()) {
                    if (Rs2Inventory.hasItem(ItemID.CAMDOZAAL_BARRONITE_DEPOSIT)) {
                        state = State.WALKING_TO_ANVIL;
                    } else {
                        state = State.WALKING_TO_BANK;
                    }
                }

                if (!Rs2Walker.isInArea(barroniteLocation, tileDistance)) {
                    Rs2Walker.walkTo(barroniteLocation);
                    Microbot.status = "Walking to Barronite rocks";
                } else {
                    state = State.MINING;
                }
                break;

            case MINING:
                if (!Rs2Equipment.isWearing(pickaxeIds) && !Rs2Inventory.hasItem(pickaxeIds)) {
                    state = State.WALKING_TO_BANK;
                    break;
                }
                // If inventory full, go and smith
                if (Rs2Inventory.isFull()) {
                    if (Rs2Inventory.hasItem(ItemID.CAMDOZAAL_BARRONITE_DEPOSIT)) {
                        state = State.WALKING_TO_ANVIL;
                    } else {
                        state = State.WALKING_TO_BANK;
                    }
                }

                // Look at our chosen rock
                if (!mineableRocks.isEmpty()) {
                    LocalPoint mineLocation = mineableRocks.get(0).getLocalLocation();

                    Rs2Camera.turnTo(mineLocation);
                    if (Rs2Camera.cameraPitchPercentage() < 0.75f) {
                        Rs2Camera.adjustPitch(0.75f);
                    }
                }

                if (!Rs2Player.isMoving()) {
                    if (!isMiningAnimation(Rs2Player.getAnimation())) {
                        // Wait a moment. If we get an xp drop, we will be mining. otherwise will continue to click on rock.
                        Rs2Player.waitForXpDrop(Skill.MINING, 1000);
                        int sleepBetween = 2200 + (int) (Math.random() * (4000 - 2200));
                        if (sleepUntil(() -> !isMiningAnimation(Rs2Player.getAnimation()), sleepBetween)) {
                            // Mine the available rocks
                            mineableRocks.clear();
                            if (lastInteractedBarroniteID == 41547) {
                                //System.out.println(("Last Interacted Rock: LEFT Barronite Vein"));
                                for (int miningObjectID : miningObjectIDsReverse) {
                                    mineableRocks.addAll(Microbot.getRs2TileObjectCache().query().withId(41548).toList());
                                }
                            } else if (lastInteractedBarroniteID == 41548) {
                                //System.out.println(("Last Interacted Rock: RIGHT Barronite Vein"));
                                for (int miningObjectID : miningObjectIDs) {
                                    mineableRocks.addAll(Microbot.getRs2TileObjectCache().query().withId(41547).toList());
                                }
                            }

                            if (!mineableRocks.isEmpty()) {
                                mineableRocks.get(0).click("Mine");
                                lastInteractedBarroniteID = mineableRocks.get(0).getId();
                                Microbot.status = "Mining Barronite rocks";
                            }
                        }
                    }
                }

                break;

            case WALKING_TO_ANVIL:
                // ExactLocation = 2956, 5807, 0
                // In front = 2957, 5807, 0

                if (!Rs2Walker.isInArea(barroniteCrusherLocation, tileDistance)) {
                    Rs2Walker.walkTo(barroniteCrusherLocation);
                    Microbot.status = "Walking to Barronite Crusher";
                } else {
                    state = State.PROCESSING;
                }
                break;

            case PROCESSING:
                // ObjectName = "Barronite Crusher"
                // Check if the inventory contains barronite to crush
                // "Barronite deposit" ItemID = 25684
                // "Barronite shards" ItemID = 25676
                if (Rs2Player.getAnimation() != smithingAnimationID) {
                    if (Rs2Inventory.hasItem(ItemID.CAMDOZAAL_BARRONITE_DEPOSIT)) {
                        if (!sleepUntil(() -> Rs2Player.waitForXpDrop(Skill.SMITHING), 3000)) {
                            Microbot.getRs2TileObjectCache().query().interact(crusherID, "Smith");
                            Microbot.status = "Smithing Barronite deposits";
                        }
                    } else {
                        state = State.WALKING_TO_BANK;
                    }
                }

                break;

            case WALKING_TO_BANK:
                // Walkable location = 2978, 5798, 0
                // Exact object location = 2979, 5798, 0
                if (!Rs2Inventory.contains(possibleBarroniteDepositLoots)) {
                    if (Rs2Inventory.hasItem(ItemID.HAMMER) || Rs2Inventory.hasItem(ItemID.IMCANDO_HAMMER) || Rs2Inventory.hasItem(ItemID.IMCANDO_HAMMER_OFFHAND)
                            || Rs2Equipment.isWearing(ItemID.IMCANDO_HAMMER) || Rs2Equipment.isWearing(ItemID.IMCANDO_HAMMER_OFFHAND)) {
                        // We have some form of hammer
                        if (Rs2Inventory.hasItem(pickaxeIds) || Rs2Equipment.isWearing(pickaxeIds)) {
                            // We have a pickaxe
                            state = State.WALKING_TO_ROCKS;
                            break;
                        }
                    }
                }

                if (!Rs2Walker.isInArea(bankLocation, tileDistance)) {
                    Rs2Walker.walkTo(bankLocation);
                    Microbot.status = "Walking to Bank";
                } else {
                    state = State.BANKING;
                }
                break;

            case BANKING:
                // Bank objectID = 41493
                // "Bank chest"
                if (Rs2Inventory.hasItem(ItemID.HAMMER) || Rs2Inventory.hasItem(ItemID.IMCANDO_HAMMER)
                        || Rs2Inventory.hasItem(ItemID.IMCANDO_HAMMER_OFFHAND) || Rs2Equipment.isWearing(ItemID.IMCANDO_HAMMER)
                        || Rs2Equipment.isWearing(ItemID.IMCANDO_HAMMER_OFFHAND)) {
                    hasHammer = true;
                } else {
                    hasHammer = false;
                }
                if (Rs2Equipment.isWearing(pickaxeIds)) {
                    hasPickaxe = true;
                } else {
                    if (Rs2Inventory.hasItem(pickaxeIds)) {
                        hasPickaxe = true;
                        Rs2Inventory.equip(pickaxeIds);
                    } else {
                        hasPickaxe = false;
                    }
                }

                // Do I have a pickaxe?
                // 1. Is one equipped?
                // Yes? Okay done.
                // No? Do we have one in our inventory?

                if (!Rs2Bank.isOpen()) {
                    if (!Rs2Widget.isWidgetVisible(213, 0)) {
                        Rs2Bank.openBank();
                    }
                } else {
                    Rs2Bank.depositAllExcept(ItemID.HAMMER, ItemID.CAMDOZAAL_BARRONITE_SHARD);
                    if (!hasHammer) {
                        if (Rs2Bank.hasItem(ItemID.IMCANDO_HAMMER)) {
                            Rs2Bank.withdrawOne(ItemID.IMCANDO_HAMMER);
                        } else if (Rs2Bank.hasItem(ItemID.IMCANDO_HAMMER_OFFHAND)) {
                            Rs2Bank.withdrawOne(ItemID.IMCANDO_HAMMER_OFFHAND);
                        } else {
                            Rs2Bank.withdrawOne(ItemID.HAMMER);
                        }
                    }
                    if (!hasPickaxe) {
                        Arrays.stream(pickaxeIds).filter(Rs2Bank::hasItem).findFirst().ifPresent(Rs2Bank::withdrawOne);
                    }
                    Rs2Bank.closeBank();
                    if (Rs2Inventory.hasItem(pickaxeIds)) {
                        hasPickaxe = true;
                        Rs2Inventory.equip(pickaxeIds);
                    }
                    if (Rs2Inventory.hasItem(ItemID.IMCANDO_HAMMER)) {
                        Rs2Inventory.interact(ItemID.IMCANDO_HAMMER, "Swap");
                        Rs2Inventory.equip(ItemID.IMCANDO_HAMMER_OFFHAND);
                    } else if (Rs2Inventory.hasItem(ItemID.IMCANDO_HAMMER_OFFHAND)) {
                        Rs2Inventory.equip(ItemID.IMCANDO_HAMMER_OFFHAND);
                    }

                    state = State.WALKING_TO_ROCKS;
                }
                Microbot.status = "Banking";

                break;
            case FISHING:
            case WALKING_TO_FISH:
            case WALKING_TO_GOLEM:
                state = State.WALKING_TO_BANK;
                break;
        }
    }

    private void FishAndCook() {
        WorldPoint fishingLocation = FISHING_LOCATION;
        WorldPoint processingLocation = new WorldPoint(2934, 5772, 0);
        //Microbot.log(state.name());
        switch (state) {
            case WALKING_TO_FISH:
                if (Rs2Inventory.isFull()) {
                    if (Rs2Inventory.hasItem(ItemID.RAW_GUPPY) || Rs2Inventory.hasItem(ItemID.RAW_CAVEFISH) || Rs2Inventory.hasItem(ItemID.RAW_TETRA)) {
                        state = State.PROCESSING;
                        break;
                    }
                }
                if (!Rs2Inventory.hasItem(netToUse)) {
                    state = State.WALKING_TO_BANK;
                    break;
                }

                if (!Rs2Walker.isInArea(fishingLocation, FISHING_AREA_RANGE)) {
                    //Microbot.log("Trying to walk to fishingLocation");
                    Rs2Walker.walkTo(fishingLocation);
                } else {
                    state = State.FISHING;
                }
                Microbot.status = "Walking to fishing location";
                break;

            case FISHING:
                if (!Rs2Inventory.hasItem(netToUse)) {
                    state = State.WALKING_TO_BANK;
                    break;
                }
                if (!Rs2Walker.isInArea(fishingLocation, FISHING_AREA_RANGE)) {
                    state = State.WALKING_TO_FISH;
                    break;
                }
                if (Rs2Inventory.isFull()) {
                    state = State.PROCESSING;
                }
                boolean fishingSpotClicked = true;
                if (!Rs2Player.isInteracting() && !Rs2Player.isMoving()) {
                    if (netToUse == 303) {
                        fishingSpotClicked = clickFishingSpot("Small Net");
                    } else if (netToUse == 305) {
                        fishingSpotClicked = clickFishingSpot("Big Net");

                    }
                }
                Microbot.status = fishingSpotClicked ? "Fishing" : "Waiting for a fishing spot near the fishing area";
                break;

            case PROCESSING:
                if (!Rs2Walker.isInArea(processingLocation, 5)) {
                    Rs2Walker.walkTo(processingLocation);
                } else {
                    if (!processTwice) {
                        if (Rs2Player.getAnimation() != AnimationID.HUMAN_COOKING) {
                            if (Rs2Inventory.hasItem(ItemID.RAW_GUPPY) || Rs2Inventory.hasItem(ItemID.RAW_CAVEFISH)
                                    || Rs2Inventory.hasItem(ItemID.RAW_TETRA) || Rs2Inventory.hasItem(ItemID.RAW_CATFISH)) {
                                if (Rs2Widget.isProductionWidgetOpen()) {
                                    Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
                                    Rs2Player.waitForXpDrop(Skill.COOKING, 3000);
                                } else if (!Rs2Player.isMoving()) {
                                    Microbot.getRs2TileObjectCache().query().interact(41545, "Prepare-fish");

                                }
                            } else {
                                processTwice = true;
                            }
                        }
                    } else {
                        if (Rs2Player.getAnimation() != AnimationID.HUMAN_BONE_SACRIFICE) {
                            if (Rs2Inventory.hasItem(ItemID.RUINED_GUPPY) || Rs2Inventory.hasItem(ItemID.RUINED_CAVEFISH)
                                    || Rs2Inventory.hasItem(ItemID.RUINED_TETRA) || Rs2Inventory.hasItem(ItemID.RUINED_CATFISH)) {
                                Rs2Inventory.dropAll(ItemID.RUINED_GUPPY, ItemID.RUINED_CAVEFISH, ItemID.RUINED_TETRA, ItemID.RUINED_CATFISH);
                            } else if (Rs2Inventory.hasItem(ItemID.GUPPY) || Rs2Inventory.hasItem(ItemID.CAVEFISH)
                                    || Rs2Inventory.hasItem(ItemID.TETRA) || Rs2Inventory.hasItem(ItemID.CATFISH)) {
                                if (Rs2Widget.isProductionWidgetOpen()) {
                                    Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
                                    Rs2Player.waitForXpDrop(Skill.PRAYER, 3000);
                                } else if (!Rs2Player.isMoving()) {
                                    Microbot.getRs2TileObjectCache().query().interact(41546, "Offer-fish");
                                }
                            } else {
                                if (Rs2Inventory.hasItem(ItemID.BARRONITE_MACE_2)) {
                                    state = State.WALKING_TO_BANK;
                                } else {
                                    state = State.WALKING_TO_FISH;
                                }
                                processTwice = false;
                            }
                        }
                    }
                }
                Microbot.status = "Processing fish";
                break;

            case WALKING_TO_BANK:
                if (Rs2Inventory.hasItem(netToUse) && Rs2Inventory.hasItem(ItemID.KNIFE) && !Rs2Inventory.hasItem(ItemID.BARRONITE_MACE_2)) {
                    state = State.WALKING_TO_FISH;
                    break;
                }
                if (!Rs2Walker.isInArea(bankLocation, 5)) {
                    Rs2Walker.walkTo(bankLocation);
                } else {
                    state = State.BANKING;
                }
                Microbot.status = "Walking to bank";
                break;

            case BANKING:
                boolean hasNet = false;
                boolean hasKnife = false;
                if (Rs2Inventory.hasItem(netToUse)) {
                    hasNet = true;
                }
                if (Rs2Inventory.hasItem(ItemID.KNIFE)) {
                    hasKnife = true;
                }
                if (!Rs2Inventory.hasItem(ItemID.BARRONITE_MACE_2) && !Rs2Inventory.isFull() && hasNet && hasKnife) {
                    state = State.WALKING_TO_FISH;
                    break;
                }

                if (!Rs2Bank.isOpen()) {
                    Rs2Bank.openBank();
                } else {
                    Rs2Bank.depositAllExcept(netToUse, ItemID.KNIFE, ItemID.CAMDOZAAL_BARRONITE_SHARD);
                    if (!hasNet) {
                        Rs2Bank.withdrawOne(netToUse);
                    }
                    if (!hasKnife) {
                        Rs2Bank.withdrawOne(ItemID.KNIFE);
                    }
                    Rs2Bank.closeBank();
                }
                Microbot.status = "Banking";
                break;
            case WALKING_TO_ROCKS:
            case WALKING_TO_ANVIL:
            case MINING:
            case WALKING_TO_GOLEM:
                state = State.WALKING_TO_BANK;
                break;
        }
    }

    private void FightGolem(AIOCamdozConfig _config) {
        // FLAWED GOLEM IDs
        // Rubble: 10696 | Golem: 10695
        WorldPoint flawedGolemLocation = new WorldPoint(2981, 5777, 0);

        // MIND GOLEM IDs
        // Rubble: 10694 | Golem: 10693
        WorldPoint mindGolemLocation = new WorldPoint(3001, 5784, 0);

        // BODY GOLEM IDs
        // Rubble: 10692 | Golem: 10691
        WorldPoint bodyGolemLocation = new WorldPoint(3019, 5806, 0);

        // CHAOS GOLEM IDs
        // Rubble: 10690 | Golem: 10689
        WorldPoint chaosGolemLocation = new WorldPoint(3021, 5786, 0);

        // Waking anim ID: 8944 (Rubble NPC is animating)
        // Death anim ID: 8943
        // Golem Attack anim ID: 8942
        // Player wake up anim ID: 1606

        // If health is below our eat threshold -> Eat food
        if (!Rs2Player.eatAt(_config.EatFoodAtPercent())) {
            // If FALSE then we didn't eat
            // Do we have food in inventory?
            // If yes, resolve nothing
            // If no, run away to bank
            List<Rs2ItemModel> foods = Rs2Inventory.getInventoryFood();
            double healthPercent = (double) Rs2Player.getBoostedSkillLevel(Skill.HITPOINTS) / Rs2Player.getRealSkillLevel(Skill.HITPOINTS) * 100;
            if (foods.isEmpty() && (state != State.WALKING_TO_BANK && state != State.BANKING) && healthPercent < 50) {
                state = State.WALKING_TO_BANK;
                Microbot.log("[AIO Camdozaal]: Out of food & less than half HP! Walking to bank!]");
            } else {
                // Only respect the actionCooldown if we aren't wanting to run for our life
                if (Rs2AntibanSettings.actionCooldownActive) return;
            }
        }

        switch (_config.SelectedGolemType()) {
            case FLAWED:
                HandleGolemFightingState(flawedGolemLocation, 10696, 10695, _config);
                break;
            case MIND:
                HandleGolemFightingState(mindGolemLocation, 10694, 10693, _config);
                break;
            case BODY:
                HandleGolemFightingState(bodyGolemLocation, 10692, 10691, _config);
                break;
            case CHAOS:
                HandleGolemFightingState(chaosGolemLocation, 10690, 10689, _config);
                break;
        }
    }

    void HandleGolemFightingState(WorldPoint _golemLocation, int _rubbleID, int _golemID, AIOCamdozConfig _config) {
        switch (state) {
            case WALKING_TO_GOLEM:
                // Walk to _golemLocation
                if (!Rs2Walker.isInArea(_golemLocation, 10)) {
                    Microbot.status = "Walking to golems";
                    Rs2Walker.walkTo(_golemLocation);
                } else {
                    state = State.PROCESSING;
                }
                break;

            case PROCESSING:
                // FIGHTING

                if (!Rs2Inventory.isFull()) {
                    LootItems(_config);
                } else {
                    state = State.WALKING_TO_BANK;
                }

                golemsAttackingPlayer = Microbot.getRs2NpcCache().query().where(n -> n.isInteractingWithPlayer()).toList();

                if (!Rs2Combat.inCombat()) {
                    // Not in combat
                    if (!golemsAttackingPlayer.isEmpty()) {
                        // Filter by things with an Attack option
                        Rs2NpcModel targetGolem = golemsAttackingPlayer.stream()
                                .filter(npc -> npc.getNpc().getTransformedComposition() != null &&
                                        Arrays.stream(npc.getNpc().getTransformedComposition().getActions())
                                                .anyMatch(action -> action != null && action.toLowerCase().contains("attack")))
                                .findFirst().orElse(null);

                        if (targetGolem != null) {
                            if (!Rs2Camera.isTileOnScreen(targetGolem.getLocalLocation())) {
                                Rs2Camera.turnTo(targetGolem);
                            }

                            Microbot.status = "Fighting golem";
                            targetGolem.click("Attack");
                            Rs2Antiban.actionCooldown();
                        }
                        break;
                    }

                    golems = Microbot.getRs2NpcCache().query().withId(_golemID).where(this::isGolemAvailable).toList();
                    rubbles = Microbot.getRs2NpcCache().query().withId(_rubbleID)
                            .where(n -> n.getAnimation() != RUBBLE_WAKING_ANIMATION_ID).toList();

                    if (!golems.isEmpty()) {
                        Rs2NpcModel golem = golems.stream().findFirst().orElse(null);

                        if (!Rs2Camera.isTileOnScreen(golem.getLocalLocation())) {
                            Rs2Camera.turnTo(golem);
                        }

                        Microbot.status = "Fighting golem";
                        golem.click("Attack");
                        Rs2Antiban.actionCooldown();
                    } else {
                        if (!rubbles.isEmpty()) {
                            Rs2NpcModel rubble = rubbles.stream().findFirst().orElse(null);

                            if (!Rs2Camera.isTileOnScreen(rubble.getLocalLocation())) {
                                Rs2Camera.turnTo(rubble);
                            }

                            Microbot.status = "Awakening golem";
                            rubble.click("Awaken");
                            Rs2Antiban.actionCooldown();
                            sleepUntil(() -> Microbot.getRs2NpcCache().query().withId(_golemID)
                                    .where(n -> n.getIndex() == rubble.getIndex() || n.isInteractingWithPlayer())
                                    .first() != null, GOLEM_AWAKEN_TIMEOUT_MS);
                        } else {
                            Microbot.status = "Waiting for a free golem or rubble. If this lasts, try another world";
                        }

                    }
                } else {
                    Microbot.status = "Fighting golem";
                }
                break;

            case WALKING_TO_BANK:
                if (!Rs2Walker.isInArea(bankLocation, 5)) {
                    Microbot.status = "Walking to bank";
                    Rs2Walker.walkTo(bankLocation);
                } else {
                    Rs2Antiban.takeMicroBreakByChance();
                    state = State.BANKING;
                }
                break;

            case BANKING:
                Microbot.status = "Banking";
                if (!Rs2Bank.isOpen()) {
                    Rs2Bank.openBank();
                } else {
                    Rs2Bank.depositAll();

                    boolean foodWithdrawn = false;
                    if (_config.GetFood()) {

                        for (Rs2Food food : Arrays.stream(Rs2Food.values()).sorted(Comparator.comparingInt(Rs2Food::getHeal)).collect(Collectors.toList())) {
                            if (Rs2Bank.hasBankItem(food.getId(), _config.NumberOfFood())) {
                                Rs2Bank.withdrawX(food.getId(), _config.NumberOfFood());
                                foodWithdrawn = true;
                                break;
                            }
                        }
                        Rs2Bank.closeBank();
                        if (foodWithdrawn) {
                            state = State.WALKING_TO_GOLEM;
                            Rs2Antiban.takeMicroBreakByChance();
                        } else {
                            Microbot.showMessage("Not enough food found in bank!");
                            shutdown();
                        }
                    } else {
                        Rs2Bank.closeBank();
                        state = State.WALKING_TO_GOLEM;
                        Rs2Antiban.takeMicroBreakByChance();
                    }
                }
                break;

            case WALKING_TO_ROCKS:
            case WALKING_TO_ANVIL:
            case WALKING_TO_FISH:
            case MINING:
            case FISHING:
                state = State.WALKING_TO_BANK;
                break;
        }
    }

    private boolean isGolemAvailable(Rs2NpcModel golem) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> isGolemAvailable(
                golem.getNpc(),
                Microbot.getClient().getLocalPlayer(),
                Microbot.getClient().getTopLevelWorldView().players())).orElse(false);
    }

    static boolean isGolemAvailable(NPC golem, Player localPlayer, Iterable<? extends Player> players) {
        if (golem.isDead()) return false;

        NPCComposition composition = golem.getTransformedComposition();
        if (composition == null || composition.getActions() == null
                || Arrays.stream(composition.getActions()).noneMatch("Attack"::equalsIgnoreCase)) {
            return false;
        }

        Actor target = golem.getInteracting();
        if (target != null && target != localPlayer) return false;

        for (Player player : players) {
            if (player != null && player != localPlayer && player.getInteracting() == golem) return false;
        }
        return true;
    }

    private void LootItems(AIOCamdozConfig _config) {
        if (_config.PickupUntradeables()) {
            LootingParameters untradeableItemParams = new LootingParameters(
                    10,
                    1,
                    1,
                    1,
                    false,
                    _config.LootOnlyMyDrops(),
                    "untradeable"
            );
            Rs2GroundItem.lootUntradables(untradeableItemParams);
        }

        if (_config.PickupRunes()) {
            LootingParameters runesItemParams = new LootingParameters(
                    10,
                    1,
                    1,
                    1,
                    false,
                    _config.LootOnlyMyDrops(),
                    " rune"
            );
            Rs2GroundItem.lootItemsBasedOnNames(runesItemParams);
        }

        if (_config.PickupGems()) {
            LootingParameters gemItemParams = new LootingParameters(
                    10,
                    1,
                    1,
                    1,
                    false,
                    _config.LootOnlyMyDrops(),
                    "uncut "
            );
            Rs2GroundItem.lootItemsBasedOnNames(gemItemParams);
        }
    }

    private void GetConfigPickaxe(AIOCamdozConfig _config) {
        pickaxeIds = pickaxeIds(_config.SelectedPickaxe());
        miningAnimationIds = miningAnimationIds(_config.SelectedPickaxe());
    }

    private boolean isMiningAnimation(int animationId) {
        return Arrays.stream(miningAnimationIds).anyMatch(id -> id == animationId);
    }

    static int[] pickaxeIds(AIOCamdozConfig.Pickaxes pickaxe) {
        switch (pickaxe) {
            case BRONZE:
                return new int[]{ItemID.BRONZE_PICKAXE};
            case IRON:
                return new int[]{ItemID.IRON_PICKAXE};
            case STEEL:
                return new int[]{ItemID.STEEL_PICKAXE};
            case BLACK:
                return new int[]{ItemID.BLACK_PICKAXE};
            case MITHRIL:
                return new int[]{ItemID.MITHRIL_PICKAXE};
            case ADAMANT:
                return new int[]{ItemID.ADAMANT_PICKAXE};
            case RUNE:
                return new int[]{ItemID.RUNE_PICKAXE};
            case GILDED_PICKAXE:
                return new int[]{ItemID.TRAIL_GILDED_PICKAXE};
            case DRAGON_PICKAXE:
                return new int[]{ItemID.DRAGON_PICKAXE, ItemID.DRAGON_PICKAXE_PRETTY, ItemID.ZALCANO_PICKAXE,
                        ItemID.ZALCANO_PICKAXE_SPECIAL_GLOW, ItemID.TRAILBLAZER_PICKAXE_NO_INFERNAL,
                        ItemID.TRAILBLAZER_RELOADED_PICKAXE_NO_INFERNAL};
            case DRAGON_PICKAXE_OR:
                return new int[]{ItemID.DRAGON_PICKAXE_PRETTY, ItemID.DRAGON_PICKAXE, ItemID.ZALCANO_PICKAXE,
                        ItemID.ZALCANO_PICKAXE_SPECIAL_GLOW, ItemID.TRAILBLAZER_PICKAXE_NO_INFERNAL,
                        ItemID.TRAILBLAZER_RELOADED_PICKAXE_NO_INFERNAL};
            case INFERNAL_PICKAXE:
                return new int[]{ItemID.INFERNAL_PICKAXE, ItemID.INFERNAL_PICKAXE_EMPTY, ItemID.TRAILBLAZER_PICKAXE,
                        ItemID.TRAILBLAZER_PICKAXE_EMPTY, ItemID.TRAILBLAZER_RELOADED_PICKAXE,
                        ItemID.TRAILBLAZER_RELOADED_PICKAXE_EMPTY};
            case INFERNAL_PICKAXE_OR:
            case TRAILBLAZER_PICKAXE:
                return new int[]{ItemID.TRAILBLAZER_PICKAXE, ItemID.TRAILBLAZER_RELOADED_PICKAXE,
                        ItemID.TRAILBLAZER_PICKAXE_EMPTY, ItemID.TRAILBLAZER_RELOADED_PICKAXE_EMPTY,
                        ItemID.INFERNAL_PICKAXE, ItemID.INFERNAL_PICKAXE_EMPTY, ItemID.TRAILBLAZER_PICKAXE_NO_INFERNAL,
                        ItemID.TRAILBLAZER_RELOADED_PICKAXE_NO_INFERNAL};
            case THIRD_AGE_PICKAXE:
                return new int[]{ItemID._3A_PICKAXE};
            case CRYSTAL_PICKAXE:
                return new int[]{ItemID.CRYSTAL_PICKAXE, ItemID.CRYSTAL_PICKAXE_INACTIVE, ItemID.CRYSTAL_PICKAXE_GLOW};
            default:
                return new int[0];
        }
    }

    static int[] miningAnimationIds(AIOCamdozConfig.Pickaxes pickaxe) {
        switch (pickaxe) {
            case BRONZE:
                return new int[]{AnimationID.HUMAN_MINING_BRONZE_PICKAXE_WALL};
            case IRON:
                return new int[]{AnimationID.HUMAN_MINING_IRON_PICKAXE_WALL};
            case STEEL:
                return new int[]{AnimationID.HUMAN_MINING_STEEL_PICKAXE_WALL};
            case BLACK:
                return new int[]{AnimationID.HUMAN_MINING_BLACK_PICKAXE_WALL};
            case MITHRIL:
                return new int[]{AnimationID.HUMAN_MINING_MITHRIL_PICKAXE_WALL};
            case ADAMANT:
                return new int[]{AnimationID.HUMAN_MINING_ADAMANT_PICKAXE_WALL};
            case RUNE:
                return new int[]{AnimationID.HUMAN_MINING_RUNE_PICKAXE_WALL};
            case GILDED_PICKAXE:
                return new int[]{AnimationID.HUMAN_MINING_GILDED_PICKAXE_WALL};
            case DRAGON_PICKAXE:
            case DRAGON_PICKAXE_OR:
                return new int[]{AnimationID.HUMAN_MINING_DRAGON_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_DRAGON_PICKAXE_PRETTY_WALL, AnimationID.HUMAN_MINING_ZALCANO_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_TRAILBLAZER_PICKAXE_NO_INFERNAL_WALL,
                        AnimationID.HUMAN_MINING_TRAILBLAZER_RELOADED_PICKAXE_NO_INFERNAL_WALL};
            case INFERNAL_PICKAXE:
                return new int[]{AnimationID.HUMAN_MINING_INFERNAL_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_LEAGUE_TRAILBLAZER_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_TRAILBLAZER_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_TRAILBLAZER_RELOADED_PICKAXE_WALL};
            case INFERNAL_PICKAXE_OR:
            case TRAILBLAZER_PICKAXE:
                return new int[]{AnimationID.HUMAN_MINING_INFERNAL_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_LEAGUE_TRAILBLAZER_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_TRAILBLAZER_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_TRAILBLAZER_RELOADED_PICKAXE_WALL,
                        AnimationID.HUMAN_MINING_TRAILBLAZER_PICKAXE_NO_INFERNAL_WALL,
                        AnimationID.HUMAN_MINING_TRAILBLAZER_RELOADED_PICKAXE_NO_INFERNAL_WALL};
            case THIRD_AGE_PICKAXE:
                return new int[]{AnimationID.HUMAN_MINING_3A_PICKAXE_WALL};
            case CRYSTAL_PICKAXE:
                return new int[]{AnimationID.HUMAN_MINING_CRYSTAL_PICKAXE_WALL};
            default:
                return new int[0];
        }
    }

    static boolean clickFishingSpot(String action) {
        Rs2NpcModel fishingSpot = Microbot.getRs2NpcCache().query()
                .withId(FISHING_SPOT_ID)
                .where(spot -> isFishingSpotInArea(spot.getWorldLocation()))
                .nearestOnClientThread();
        return fishingSpot != null && fishingSpot.click(action);
    }

    static boolean isFishingSpotInArea(WorldPoint spot) {
        return spot != null && spot.distanceTo(FISHING_LOCATION) < FISHING_AREA_RANGE;
    }

    private void GetConfigNet(AIOCamdozConfig config) {
        switch (config.SelectedNet()) {
            case SMALL_NET:
                netToUse = ItemID.NET;
                targetFishingAnimationID = AnimationID.HUMAN_SMALLNET;
                break;
            case BIG_NET:
                netToUse = ItemID.BIG_NET;
                targetFishingAnimationID = AnimationID.HUMAN_LARGENET;
                break;
        }
    }

    private static void SetMyAntiban(double _microbreakChance, int _mbreakDurationLow, int _mbreakDurationHigh, double _actionCooldownChance)
    {
        Rs2Antiban.resetAntibanSettings();

        Rs2AntibanSettings.antibanEnabled = true;
        Rs2AntibanSettings.usePlayStyle = true;
        Rs2AntibanSettings.randomIntervals = true;
        Rs2AntibanSettings.simulateFatigue = true;
        Rs2AntibanSettings.simulateAttentionSpan = true;
        Rs2AntibanSettings.behavioralVariability = true;
        Rs2AntibanSettings.nonLinearIntervals = true;
        Rs2AntibanSettings.dynamicIntensity = false;
        Rs2AntibanSettings.dynamicActivity = false;
        Rs2AntibanSettings.naturalMouse = true;
        Rs2AntibanSettings.simulateMistakes = true;
        Rs2AntibanSettings.moveMouseOffScreen = true;
        Rs2AntibanSettings.moveMouseRandomly = true;
        Rs2AntibanSettings.moveMouseRandomlyChance = 0.1;
        Rs2AntibanSettings.takeMicroBreaks = true;
        Rs2AntibanSettings.microBreakDurationLow = _mbreakDurationLow;
        Rs2AntibanSettings.microBreakDurationHigh = _mbreakDurationHigh;
        Rs2AntibanSettings.microBreakChance = _microbreakChance;

        Rs2AntibanSettings.contextualVariability = true;
        Rs2AntibanSettings.actionCooldownChance = _actionCooldownChance;

        Rs2AntibanSettings.devDebug = false;
    }
}
