/**
 * Credits to Jrod7938
 */

package net.runelite.client.plugins.microbot.vorkath;

import lombok.Getter;
import net.runelite.api.*;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.loottracker.LootTrackerRecord;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsItem;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.grandexchange.Rs2GrandExchange;
import net.runelite.client.plugins.microbot.util.grounditem.LootingParameters;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2GroundItem;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Rs2Spells;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.misc.Rs2Potion;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.microbot.vorkath.enums.Teleport;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;
import org.slf4j.event.Level;

import javax.inject.Inject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static net.runelite.client.plugins.microbot.Microbot.log;


enum State {
    BANKING,
    TELEPORT_TO_RELLEKKA,
    WALK_TO_VORKATH_ISLAND,
    WALK_TO_VORKATH,
    PREPARE_FIGHT,
    FIGHT_VORKATH,
    ZOMBIE_SPAWN,
    ACID,
    LOOT_ITEMS,
    TELEPORT_AWAY,
    DEAD_WALK,
    SELLING_ITEMS
}

public class VorkathScript extends Script {

    private final VorkathConfig config;
    @Getter
    public final int acidProjectileId = 1483;
    final String ZOMBIFIED_SPAWN = "Zombified Spawn";
    static final String NO_RELLEKKA_TELEPORT_MESSAGE = "Vorkath stopped: you died and there is no Rellekka teleport or Teleport to house tab in your inventory or bank, so the script cannot get back to Torfinn for your items. Get your items back from Torfinn in Rellekka yourself, put Rellekka teleport tabs in your bank (or Teleport to house tabs if your house is in Rellekka and 'POH in Rellekka' is on), then start the script again at a bank.";
    static final String NO_AMMO_IN_SETUP_MESSAGE = "Vorkath stopped: your 'vorkath' inventory setup has no bolts in the ammo slot, so the script cannot restock them at the bank. Add your bolts to the ammo slot of the 'vorkath' inventory setup, then start the script again at a bank.";
    static final int MIN_WOOX_RUN = 4;
    static final int ACID_EAT_DELAY_TICKS = 3;
    private static final int[] WOOX_ROW_OFFSETS = {0, 2, 3, 4};
    private final int whiteProjectileId = 395;
    private final int redProjectileId = 1481;
    private final int acidRedProjectileId = 1482;
    @Getter
    private final HashSet<WorldPoint> acidPools = new HashSet<>();
    private WorldPoint acidWalkTarget;
    private WorldPoint lastAcidPlayerLoc;
    private int lastAcidTick = -1;
    private int lastAcidEatTick = -1;
    private Projectile dodgedBomb;
    private boolean teleportAwayMissingLogged = false;
    public int vorkathSessionKills = 0;
    public int tempVorkathKills = 0;
    public int kcPerTrip = 0;
    State state = State.ZOMBIE_SPAWN;
    Rs2NpcModel vorkath;
    boolean hasEquipment = false;
    boolean hasInventory = false;
    boolean init = true;
    String primaryBolts = "";
    Rs2InventorySetup rs2InventorySetup;

    private static void walkToCenter() {
        Rs2Walker.walkFastLocal(
                LocalPoint.fromScene(48, 58, Microbot.getClient().getTopLevelWorldView().getScene())
        );
    }

    private static void drinkPrayer() {
        if ((Microbot.getClient().getBoostedSkillLevel(Skill.PRAYER) * 100) / Microbot.getClient().getRealSkillLevel(Skill.PRAYER) < Rs2Random.between(25, 30)) {
            Rs2Inventory.interact(Rs2Potion.getPrayerPotionsVariants().toArray(String[]::new), "drink");
        }
    }

    private void calculateState() {
        if (Microbot.getRs2NpcCache().query().withId(NpcID.VORKATH).first() != null) {
            state = State.FIGHT_VORKATH;
            return;
        }
        if (Microbot.getRs2NpcCache().query().withId(NpcID.VORKATH_SLEEPING).first() != null) {
            state = State.PREPARE_FIGHT;
            return;
        }
        if (Microbot.getRs2TileObjectCache().query().withId(ObjectID.UNGAEL_CRATER_ENTRANCE).first() != null) {
            state = State.WALK_TO_VORKATH;
            return;
        }
        if (isCloseToRelleka()) {
            state = State.WALK_TO_VORKATH_ISLAND;
            return;
        }
        if (Microbot.getRs2NpcCache().query().withId(NpcID.TORFINN_COLLECT_UNGAEL).first() != null) {
            state = State.WALK_TO_VORKATH;
        }
    }

    @Inject
    public VorkathScript(VorkathConfig config) {
        this.config = config;
    }

    public boolean run() {
        Microbot.enableAutoRunOn = false;
        Microbot.pauseAllScripts.compareAndSet(true, false);
        init = true;
        state = State.BANKING;
        hasEquipment = false;
        hasInventory = false;
        teleportAwayMissingLogged = false;
        tempVorkathKills = config.SellItemsAtXKills();
        Microbot.getSpecialAttackConfigs().setSpecialAttack(true);

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;
                if (Microbot.getClient().getRealSkillLevel(Skill.HITPOINTS) > 0
                        && Microbot.getClient().getBoostedSkillLevel(Skill.HITPOINTS) <= 0) {
                    acidPools.clear();
                    State afterDeath = stateAfterDeath(state);
                    if (afterDeath != state) {
                        log("You died at Vorkath. After respawning the script goes back to Torfinn in Rellekka to collect your items.", Level.WARN);
                        state = afterDeath;
                    }
                    return;
                }
                if (Rs2AntibanSettings.naturalMouse) {
                    Rs2AntibanSettings.naturalMouse = false;
                    log("Woox walk is not compatible with natural mouse.");
                }

                if (init) {
                    rs2InventorySetup = new Rs2InventorySetup("vorkath", mainScheduledFuture)
                            .withMissingSupplyHandler(this::stopForMissingSupply);
                    if (!rs2InventorySetup.hasSpellBook()) {
                        Microbot.showMessage("Your spellbook is not matching the inventory setup.");
                        sleep(10000);
                        return;
                    }
                    calculateState();
                    primaryBolts = Rs2Equipment.get(EquipmentInventorySlot.AMMO) != null ? Rs2Equipment.get(EquipmentInventorySlot.AMMO).getName() : "";
                }

                if (state == State.FIGHT_VORKATH && Rs2Equipment.get(EquipmentInventorySlot.AMMO) == null) {
                    leaveVorkath();
                }

                switch (state) {
                    case BANKING:
                        kcPerTrip = 0;
                        if (checkSellingItems(config)) return;
                        if (isCloseToRelleka() && Rs2Inventory.count() >= 27) {
                            state = State.WALK_TO_VORKATH_ISLAND;
                        }
                        hasEquipment = rs2InventorySetup.doesEquipmentMatch();
                        hasInventory = rs2InventorySetup.doesInventoryMatch();
                        if (!Rs2Bank.isOpen()) {
                            Rs2Bank.walkToBankAndUseBank();
                        }
                        if (!hasEquipment) {
                            hasEquipment = rs2InventorySetup.loadEquipment();
                        }
                        if (!hasInventory && rs2InventorySetup.doesEquipmentMatch()) {
                            hasInventory = rs2InventorySetup.loadInventory();
                            sleep(1000);
                        }
                        if (hasEquipment && hasInventory) {
                            if (!hasTeleportAway()) {
                                String noTeleportMessage = noTeleportAwayMessage(config.teleportMode());
                                log(noTeleportMessage, Level.WARN);
                                Microbot.showMessage(noTeleportMessage);
                                Microbot.stopPlugin(VorkathPlugin.class);
                                return;
                            }
                            Rs2ItemModel ammo = Rs2Equipment.get(EquipmentInventorySlot.AMMO);
                            if (ammo != null) {
                                primaryBolts = ammo.getName();
                            }
                            String tripBlocker = tripStartBlocker(ammo != null, hasRellekkaTravel(), config.pohInRellekka());
                            if (tripBlocker != null) {
                                log(tripBlocker, Level.WARN);
                                Microbot.showMessage(tripBlocker);
                                Microbot.stopPlugin(VorkathPlugin.class);
                                return;
                            }
                            healAndDrinkPrayerPotion();
                            if (hasEquipment && hasInventory) {
                                state = State.TELEPORT_TO_RELLEKKA;
                            }
                        }
                        break;
                    case TELEPORT_TO_RELLEKKA:
                        if (!hasRellekkaTravel()) {
                            state = State.BANKING;
                            return;
                        }
                        if (Rs2Bank.isOpen()) {
                            Rs2Bank.closeBank();
                            sleepUntil(() -> !Rs2Bank.isOpen());
                        }
                        if (!isCloseToRelleka()) {

                            if (config.pohInRellekka()) {
                                teleportToRellekkaThroughPoh();

                            } else {
                                Rs2Inventory.interact("Rellekka teleport", "break");
                                sleepUntil(this::isCloseToRelleka);
                            }
                        }
                        if (isCloseToRelleka()) {
                            state = State.WALK_TO_VORKATH_ISLAND;
                        }
                        break;
                    case WALK_TO_VORKATH_ISLAND:
                        Rs2Player.toggleRunEnergy(true);
                        Rs2Walker.walkTo(new WorldPoint(2640, 3693, 0));
                        Rs2NpcModel torfin = Microbot.getRs2NpcCache().query().withId(NpcID.TORFINN_COLLECT_RELLEKKA).first();
                        if (torfin != null) {
                            torfin.click("Ungael");
                            sleepUntil(() -> Microbot.getRs2NpcCache().query().withId(NpcID.TORFINN_COLLECT_UNGAEL).first() != null);
                        }
                        if (Microbot.getRs2NpcCache().query().withId(NpcID.TORFINN_COLLECT_UNGAEL).first() != null) {
                            state = State.WALK_TO_VORKATH;
                        }
                        break;
                    case WALK_TO_VORKATH:
                        kcPerTrip = 0;
                        Rs2Walker.walkTo(new WorldPoint(2272, 4052, 0));
                        Rs2TileObjectModel iceChunks = Microbot.getRs2TileObjectCache().query().withId(ObjectID.UNGAEL_CRATER_ENTRANCE).first();
                        if (iceChunks != null) {
                            iceChunks.click("Climb-over");
                            sleepUntil(() -> Microbot.getRs2TileObjectCache().query().withId(ObjectID.UNGAEL_CRATER_ENTRANCE).first() == null);
                        }
                        if (Microbot.getRs2TileObjectCache().query().withId(ObjectID.UNGAEL_CRATER_ENTRANCE).first() == null) {
                            state = State.PREPARE_FIGHT;
                        }
                        break;
                    case PREPARE_FIGHT:
                        Rs2Player.toggleRunEnergy(false);

                        boolean result = drinkPotions();

                        if (result) {
                            Rs2NpcModel sleepingVorkath = Microbot.getRs2NpcCache().query().withId(NpcID.VORKATH_SLEEPING).first();
                            if (sleepingVorkath != null) {
                                sleepingVorkath.click("Poke");
                                Rs2Player.waitForWalking();
                                sleepingVorkath = Microbot.getRs2NpcCache().query().withId(NpcID.VORKATH_SLEEPING).first();
                                if (sleepingVorkath != null) {
                                    sleepingVorkath.click("Poke");
                                }
                            }
                            Rs2Player.waitForAnimation(1000);
                            walkToCenter();
                            Rs2Player.waitForWalking();
                            handlePrayer();
                            sleepUntil(() -> Microbot.getRs2NpcCache().query().withId(NpcID.VORKATH).first() != null);
                            if (doesProjectileExistById(redProjectileId)) {
                                handleRedBall();
                                sleep(300);
                            }
                            state = State.FIGHT_VORKATH;
                        }
                        break;
                    case FIGHT_VORKATH:
                        vorkath = Microbot.getRs2NpcCache().query().withId(NpcID.VORKATH).first();
                        if (vorkath == null || vorkath.isDead()) {
                            vorkathSessionKills++;
                            tempVorkathKills--;
                            kcPerTrip++;
                            state = State.LOOT_ITEMS;
                            sleep(300, 600);
                            if (!primaryBolts.isEmpty()) {
                                Rs2Inventory.wield(primaryBolts);
                            }
                            togglePrayer(false);
                            sleepUntil(() -> Microbot.getRs2TileItemCache().query().withName("Superior dragon bones").within(20).first() != null, 15000);
                            return;
                        }
                        if (config.KillsPerTrip() > 0 && kcPerTrip >= config.KillsPerTrip() && leaveVorkath()) {
                            return;
                        }
                        if (Rs2Inventory.getInventoryFood().isEmpty()) {
                            double treshHold = (double) (Microbot.getClient().getBoostedSkillLevel(Skill.HITPOINTS) * 100) / Microbot.getClient().getRealSkillLevel(Skill.HITPOINTS);
                            if (treshHold < 50 && leaveVorkath()) {
                                return;
                            }
                        }
                        if (switchToAcidIfStarting()) {
                            break;
                        }

                        if (!handleRedBall() && !Rs2Combat.inCombat() && vorkath.click("Attack")) {
                            sleepUntil(() -> Rs2Combat.inCombat() || doesProjectileExistById(redProjectileId), 600);
                            handleRedBall();
                        }
                        if (switchToAcidIfStarting()) {
                            break;
                        }
                        if (Microbot.getClient().getLocalPlayer().getLocalLocation().getSceneY() >= 59) {
                            walkToCenter();
                        }
                        drinkPotions();
                        handlePrayer();
                        Rs2Player.eatAt(75);
                        if (doesProjectileExistById(whiteProjectileId)) {
                            state = State.ZOMBIE_SPAWN;
                            walkToCenter();
                            Rs2Tab.switchToMagicTab();
                        }
                        if (vorkath.getHealthRatio() < 60 && vorkath.getHealthRatio() != -1) {
                            Rs2Inventory.wield("diamond bolts (e)", "diamond dragon bolts (e)");
                        } else if (vorkath.getHealthRatio() >= 60 && !primaryBolts.isEmpty() && !Rs2Equipment.isWearing(primaryBolts)) {
                            Rs2Inventory.wield(primaryBolts);
                        }
                        break;
                    case ZOMBIE_SPAWN:
                        if (Microbot.getRs2NpcCache().query().withId(NpcID.VORKATH).first() == null) {
                            state = State.FIGHT_VORKATH;
                        }
                        togglePrayer(false);
                        Rs2Player.eatAt(80);
                        drinkPrayer();
                        Rs2NpcModel zombieSpawn = Microbot.getRs2NpcCache().query().withName(ZOMBIFIED_SPAWN).firstOnClientThread();
                        if (zombieSpawn != null) {
                            Rs2NpcModel currentSpawn;
                            boolean castFailureLogged = false;
                            while ((currentSpawn = Microbot.getRs2NpcCache().query().withName(ZOMBIFIED_SPAWN).firstOnClientThread()) != null
                                    && !currentSpawn.isDead()
                                    && !doesProjectileExistById(146)) {
                                if (!castCrumbleUndead(currentSpawn) && !castFailureLogged) {
                                    log("Could not cast Crumble Undead on the Zombified Spawn. Check that you are on the standard spellbook with 39 Magic and have the runes (Air, Earth, Chaos) or a matching staff. Retrying until the spawn is gone.", Level.WARN);
                                    castFailureLogged = true;
                                }
                                sleep(600);
                            }
                            handleRedBall();
                            Rs2Player.eatAt(75);
                            togglePrayer(true);
                            Rs2Tab.switchTo(InterfaceTab.INVENTORY);
                            state = State.FIGHT_VORKATH;
                            sleepUntil(() -> Microbot.getRs2NpcCache().query().withName(ZOMBIFIED_SPAWN).firstOnClientThread() == null || doesProjectileExistById(redProjectileId));
                            if (doesProjectileExistById(redProjectileId)) {
                                handleRedBall();
                                sleep(300);
                            }

                        }
                        break;
                    case ACID:
                        Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_RANGE, false);
                        handleAcidWalk();
                        break;
                    case LOOT_ITEMS:
                        if (Rs2Inventory.isFull()) {
                            boolean hasFood = !Rs2Inventory.getInventoryFood().isEmpty();
                            if (hasFood) {
                                Rs2Player.eatAt(100);
                                Rs2Player.waitForAnimation();
                            } else {
                                state = State.PREPARE_FIGHT;
                            }
                        }
                        togglePrayer(false);
                        LootingParameters valueParams = new LootingParameters(
                                config.priceOfItemsToLoot(),
                                Integer.MAX_VALUE,
                                20,
                                1,
                                0,
                                false,
                                false
                        );

                        var vorkathHead = Microbot.getRs2TileItemCache().query().withName("Vorkath's head").within(20).first();
                        if (vorkathHead != null) {
                            vorkathHead.pickup();
                        }
                        Rs2GroundItem.lootItemBasedOnValue(valueParams);
                        int foodInventorySize = Rs2Inventory.getInventoryFood().size();
                        boolean hasVenom = Rs2Inventory.hasItem("venom");
                        boolean hasSuperAntifire = Rs2Inventory.hasItem("super antifire");
                        boolean hasPrayerPotion = Rs2Inventory.hasItem(Rs2Potion.getPrayerPotionsVariants().toArray(String[]::new));
                        boolean hasRangePotion = Rs2Inventory.hasItem(Rs2Potion.getRangePotionsVariants().toArray(String[]::new));
                        sleep(600, 2000);
                        if (!Rs2GroundItem.isItemBasedOnValueOnGround(config.priceOfItemsToLoot(), 20)
                                && Microbot.getRs2TileItemCache().query().withName("Vorkath's head").within(20).first() == null) {
                            if (config.KillsPerTrip() > 0 && kcPerTrip >= config.KillsPerTrip()) {
                                leaveVorkath();
                            } else if (foodInventorySize < 3 || !hasVenom || !hasSuperAntifire || !hasRangePotion || (!hasPrayerPotion && !Rs2Player.hasPrayerPoints())) {
                                leaveVorkath();
                            } else {
                                calculateState();
                            }

                        }
                        break;
                    case TELEPORT_AWAY:
                        togglePrayer(false);
                        Rs2Player.toggleRunEnergy(true);
                        if (!primaryBolts.isEmpty()) {
                            Rs2Inventory.wield(primaryBolts);
                        }
                        boolean reachedDestination = Rs2Bank.walkToBank();
                        if (reachedDestination) {
                            healAndDrinkPrayerPotion();
                            state = State.BANKING;
                        }
                        break;
                    case DEAD_WALK:
                        if (isCloseToRelleka()) {
                            Rs2Walker.walkTo(new WorldPoint(2640, 3693, 0));
                            torfin = Microbot.getRs2NpcCache().query().withId(NpcID.TORFINN_COLLECT_RELLEKKA).first();
                            if (torfin != null) {
                                torfin.click("Collect");
                                sleepUntil(() -> Rs2Widget.hasWidget("Retrieval Service"), 1500);
                                if (Rs2Widget.hasWidget("I'm afraid I don't have anything")) { // this means we looted all our stuff
                                    leaveVorkath();
                                    return;
                                }
                                final int invSize = Rs2Inventory.count();
                                Rs2Widget.clickWidget(39452678);
                                sleep(600);
                                Rs2Widget.clickWidget(39452678);
                                sleepUntil(() -> Rs2Inventory.count() != invSize);
                                boolean isWearingOriginalEquipment = rs2InventorySetup.wearEquipment();
                                if (!isWearingOriginalEquipment) {
                                    int finalInvSize = Rs2Inventory.count();
                                    Rs2Widget.clickWidget(39452678);
                                    sleepUntil(() -> Rs2Inventory.count() != finalInvSize);
                                    rs2InventorySetup.wearEquipment();
                                }
                            }
                        } else {
                            togglePrayer(false);
                            if (config.pohInRellekka() && !Rs2Bank.isOpen() && teleportToRellekkaThroughPoh()) {
                                return;
                            }
                            if (Rs2Inventory.hasItem("Rellekka teleport")) {
                                Rs2Inventory.interact("Rellekka teleport", "break");
                                Rs2Player.waitForAnimation();
                                return;
                            }
                            if (!Rs2Bank.isOpen()) {
                                Rs2Bank.walkToBankAndUseBank();
                                return;
                            }
                            sleepUntil(() -> !Rs2Bank.bankItems().isEmpty(), 1800);
                            String deadWalkTeleport = deadWalkTeleportItem(config.pohInRellekka(), Rs2Bank::hasItem);
                            if (deadWalkTeleport == null) {
                                Rs2Bank.closeBank();
                                log(NO_RELLEKKA_TELEPORT_MESSAGE, Level.WARN);
                                Microbot.showMessage(NO_RELLEKKA_TELEPORT_MESSAGE);
                                Microbot.stopPlugin(VorkathPlugin.class);
                                return;
                            }
                            Rs2Bank.withdrawItem(deadWalkTeleport);
                            sleepUntil(() -> Rs2Inventory.hasItem(deadWalkTeleport), 1800);
                            Rs2Bank.closeBank();
                            sleepUntil(() -> !Rs2Bank.isOpen());
                        }
                        break;
                    case SELLING_ITEMS:
                        boolean soldAllItems = Rs2GrandExchange.sellLoot("vorkath", Arrays.stream(config.ItemsToNotSell().split(",")).collect(Collectors.toList()));
                        if (soldAllItems) {
                            state = State.BANKING;
                        }
                        break;
                }

                init = false;

            } catch (Exception ex) {
                System.out.println(ex.getMessage());
            }
        }, 0, 80, TimeUnit.MILLISECONDS);
        return true;
    }

    /**
     * Checks if we have killed x amount of vorkaths based on a config to sell items
     *
     * @param config
     * @return true if we need to sell items
     */
    private boolean checkSellingItems(VorkathConfig config) {
        if (tempVorkathKills > 0) return false;
        LootTrackerRecord lootRecord = Microbot.getAggregateLootRecords("vorkath");
        if (lootRecord != null) {
            if (tempVorkathKills % config.SellItemsAtXKills() == 0) {
                state = State.SELLING_ITEMS;
                tempVorkathKills = config.SellItemsAtXKills();
                return true;
            }
        }
        return false;
    }

    /**
     * will heal and drink pray pots
     */
    private void healAndDrinkPrayerPotion() {
        while (!Rs2Player.isFullHealth() && !Rs2Inventory.getInventoryFood().isEmpty()) {
            Rs2Bank.closeBank();
            Rs2Player.eatAt(99);
            Rs2Player.waitForAnimation();
            hasInventory = false;
        }
        while (Microbot.getClient().getRealSkillLevel(Skill.PRAYER) != Microbot.getClient().getBoostedSkillLevel(Skill.PRAYER) && Rs2Inventory.hasItem(Rs2Potion.getPrayerPotionsVariants().toArray(String[]::new))) {
            Rs2Bank.closeBank();
            Rs2Inventory.interact(Rs2Potion.getPrayerPotionsVariants().toArray(String[]::new), "drink");
            Rs2Player.waitForAnimation();
            hasInventory = false;
        }
    }

    private boolean leaveVorkath() {
        kcPerTrip = 0;
        if (!hasTeleportAway() && isVorkathAwake()) {
            if (!teleportAwayMissingLogged) {
                log(noTeleportMidFightMessage(config.teleportMode()), Level.WARN);
                teleportAwayMissingLogged = true;
            }
            return false;
        }
        togglePrayer(false);
        Rs2Player.toggleRunEnergy(true);
        switch (config.teleportMode()) {
            case VARROCK_TAB:
                Rs2Inventory.interact(config.teleportMode().getItemName(), config.teleportMode().getAction());
                break;
            case CRAFTING_CAPE:
                if (Rs2Equipment.isWearing("crafting cape")) {
                    Rs2Equipment.interact("crafting cape", "teleport");
                } else {
                    Rs2Inventory.interact("crafting cape", "teleport");
                }
                break;
            case JEWELLERY_BOX:
                teleToPoh();
                if (config.rejuvinationPool()) {
                    Rs2TileObjectModel pool = Microbot.getRs2TileObjectCache().query().withId(29241).first();
                    if (pool != null) {
                        pool.click("Drink");
                        sleepUntil(() -> Rs2Player.isFullHealth());
                    }
                }
                Rs2TileObjectModel jewelleryBox = Microbot.getRs2TileObjectCache().query().withId(29156).first();
                if (jewelleryBox != null) {
                    jewelleryBox.click("Teleport Menu");
                }
                sleepUntil(() -> Rs2Widget.hasWidget("Castle Wars"));
                Rs2Widget.clickWidget("Castle Wars");
                break;
        }
        Rs2Player.waitForAnimation();
        sleepUntil(() -> !Microbot.getClient().isInInstancedRegion());
        if (isVorkathAwake()) {
            return true;
        }
        state = State.TELEPORT_AWAY;
        return true;
    }

    private boolean isVorkathAwake() {
        if (!Microbot.getClient().isInInstancedRegion()) {
            return false;
        }
        Rs2NpcModel awakeVorkath = Microbot.getRs2NpcCache().query().withId(NpcID.VORKATH).first();
        return awakeVorkath != null && !awakeVorkath.isDead();
    }

    private boolean hasTeleportAway() {
        return canTeleportAway(config.teleportMode(),
                name -> Rs2Inventory.hasItem(name) || Rs2Equipment.isWearing(name),
                Rs2Magic.canCast(MagicAction.TELEPORT_TO_HOUSE));
    }

    static boolean canTeleportAway(Teleport mode, Predicate<String> carried, boolean canCastHouseTeleport) {
        switch (mode) {
            case VARROCK_TAB:
                return carried.test(mode.getItemName());
            case CRAFTING_CAPE:
                return carried.test("crafting cape");
            case JEWELLERY_BOX:
                return canCastHouseTeleport || carried.test("Teleport to house");
            default:
                return false;
        }
    }

    private boolean hasRellekkaTravel() {
        return canTravelToRellekka(config.pohInRellekka(), name -> Rs2Inventory.hasItem(name),
                () -> Rs2Magic.hasRequiredRunes(Rs2Spells.TELEPORT_TO_HOUSE));
    }

    static boolean canTravelToRellekka(boolean pohInRellekka, Predicate<String> carried, BooleanSupplier hasHouseTeleportRunes) {
        if (pohInRellekka) {
            return hasHouseTeleportRunes.getAsBoolean() || carried.test("Teleport to house");
        }
        return carried.test("Rellekka teleport");
    }

    static String tripStartBlocker(boolean hasAmmo, boolean hasRellekkaTravel, boolean pohInRellekka) {
        if (!hasAmmo) {
            return NO_AMMO_IN_SETUP_MESSAGE;
        }
        if (!hasRellekkaTravel) {
            return noRellekkaTravelMessage(pohInRellekka);
        }
        return null;
    }

    static String noRellekkaTravelMessage(boolean pohInRellekka) {
        String missing = pohInRellekka
                ? "Teleport to house tabs or the runes for Teleport to House ('POH in Rellekka' is on)"
                : "Rellekka teleport tabs";
        return "Vorkath stopped: you do not have " + missing + ", so the script cannot get to Rellekka. Add "
                + missing + " to your 'vorkath' inventory setup, then start the script again at a bank.";
    }

    static String noTeleportAwayMessage(Teleport mode) {
        return "Vorkath: the 'Teleport' setting is " + mode + " but you do not have " + missingTeleport(mode)
                + ", so the script cannot leave Vorkath when your food runs out or the trip ends. Add "
                + teleportToCarry(mode) + " to your 'vorkath' inventory setup or pick another Teleport, then start the script again at a bank.";
    }

    private void stopForMissingSupply(String itemName) {
        String message = missingItemMessage(itemName, rs2InventorySetup.getInventoryItems(), rs2InventorySetup.getEquipmentItems(),
                Rs2Bank.count(itemName, true), Rs2Inventory.itemQuantity(itemName));
        log(message, Level.WARN);
        Microbot.showMessage(message);
        Microbot.stopPlugin(VorkathPlugin.class);
    }

    static String missingItemMessage(String itemName, List<InventorySetupsItem> inventoryItems, List<InventorySetupsItem> equipmentItems,
                                     int bankCount, int carriedCount) {
        int inventoryQuantity = setupQuantity(inventoryItems, itemName);
        int wornQuantity = setupQuantity(equipmentItems, itemName);
        if (inventoryQuantity == 0 && wornQuantity > 0) {
            return missingGearMessage(itemName);
        }
        return missingSupplyMessage(itemName, bankCount, carriedCount, inventoryQuantity + wornQuantity);
    }

    static int setupQuantity(List<InventorySetupsItem> setupItems, String itemName) {
        return setupItems.stream()
                .filter(item -> item.getName() != null && item.getName().equalsIgnoreCase(itemName))
                .mapToInt(InventorySetupsItem::getQuantity)
                .sum();
    }

    static String missingSupplyMessage(String itemName, int bankCount, int carriedCount, int setupCount) {
        String counts = carriedCount > 0
                ? " (bank " + bankCount + ", carried " + carriedCount + ", "
                : " in the bank (you have " + bankCount + ", ";
        int shortfall = setupCount - bankCount - Math.max(carriedCount, 0);
        String getMore = shortfall > 0 ? "Get " + shortfall + " more " : "Get more ";
        return "Vorkath stopped: not enough " + itemName + counts
                + "your 'vorkath' inventory setup needs " + setupCount + "). " + getMore + itemName
                + " or lower the amount in the setup, then start the script again at a bank.";
    }

    static String missingGearMessage(String itemName) {
        return "Vorkath stopped: your 'vorkath' inventory setup wears " + itemName
                + ", but it is not in your bank or inventory. If you own it, check that it is charged or repaired and in your bank, or change the setup. Then start the script again at a bank.";
    }

    static String noTeleportMidFightMessage(Teleport mode) {
        return "Vorkath: it is time to leave but you do not have " + missingTeleport(mode)
                + ", so the script will keep fighting and dodging. Do not stop the script now. After this trip, add "
                + teleportToCarry(mode) + " to your 'vorkath' inventory setup.";
    }

    private static String missingTeleport(Teleport mode) {
        switch (mode) {
            case CRAFTING_CAPE:
                return "a crafting cape";
            case JEWELLERY_BOX:
                return "Teleport to house tabs, or the runes and 40 Magic to cast Teleport to House on the standard spellbook";
            default:
                return "Varrock teleport tabs";
        }
    }

    private static String teleportToCarry(Teleport mode) {
        switch (mode) {
            case CRAFTING_CAPE:
                return "a crafting cape";
            case JEWELLERY_BOX:
                return "Teleport to house tabs or the runes for Teleport to House";
            default:
                return "Varrock teleport tabs";
        }
    }

    private boolean drinkPotions() {
        if (Rs2Player.isAnimating()) return false;
        boolean drinkRangePotion = !Rs2Player.hasDivineBastionActive() && !Rs2Player.hasDivineRangedActive() && !Rs2Player.hasRangingPotionActive(5);
        boolean drinkAntiFire = !Rs2Player.hasAntiFireActive() && !Rs2Player.hasSuperAntiFireActive();
        boolean drinkAntiVenom = !Rs2Player.hasAntiVenomActive();

        if (drinkRangePotion) {
            Rs2Inventory.interact(Rs2Potion.getRangePotionsVariants().toArray(String[]::new), "drink");
        }
        if (drinkAntiFire) {
            Rs2Inventory.interact("super antifire", "drink");
        }
        if (drinkAntiVenom) {
            Rs2Inventory.interact("venom", "drink");
        }

        if (!Microbot.getClient().getLocalPlayer().isInteracting() && state == State.PREPARE_FIGHT && (drinkRangePotion || drinkAntiFire || drinkAntiVenom))
            Rs2Player.waitForAnimation();

        return !drinkRangePotion && !drinkAntiFire && !drinkAntiVenom;
    }

    public void togglePrayer(boolean onOff) {
        if (Rs2Prayer.isOutOfPrayer()) return;
        if (Microbot.getClient().getRealSkillLevel(Skill.PRAYER) >= 74 && Microbot.getClient().getRealSkillLevel(Skill.DEFENCE) >= 70 && config.activateRigour()) {
            Rs2Prayer.toggle(Rs2PrayerEnum.RIGOUR, onOff);
        } else {
            Rs2Prayer.toggle(Rs2PrayerEnum.EAGLE_EYE, onOff);
        }
        Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_RANGE, onOff);
    }

    private boolean handleRedBall() {
        Projectile bomb = undodgedProjectile(Microbot.getClient().getProjectiles(), redProjectileId, dodgedBomb);
        if (bomb == null) {
            return false;
        }
        dodgedBomb = bomb;
        redBallWalk();
        if (isAcidPhaseStarting()) {
            return true;
        }
        Rs2NpcModel vorkathNpc = Microbot.getRs2NpcCache().query().withName("Vorkath").firstOnClientThread();
        if (vorkathNpc != null) {
            vorkathNpc.click("Attack");
        }
        return true;
    }

    static boolean castCrumbleUndead(Rs2NpcModel spawn) {
        if (spawn == null || spawn.getNpc() == null) return false;
        return Rs2Magic.castOn(MagicAction.CRUMBLE_UNDEAD, new net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel(spawn.getNpc()));
    }

    static State stateAfterDeath(State current) {
        switch (current) {
            case PREPARE_FIGHT:
            case FIGHT_VORKATH:
            case ZOMBIE_SPAWN:
            case ACID:
            case LOOT_ITEMS:
                return State.DEAD_WALK;
            default:
                return current;
        }
    }

    private void handlePrayer() {
        drinkPrayer();
        togglePrayer(true);
    }

    private boolean doesProjectileExistById(int id) {
        for (Projectile projectile : Microbot.getClient().getProjectiles()) {
            if (projectile.getId() == id) {
                return true;
            }
        }
        return false;
    }

    private boolean isAcidPhaseStarting() {
        return doesProjectileExistById(acidProjectileId) || doesProjectileExistById(acidRedProjectileId);
    }

    boolean switchToAcidIfStarting() {
        if (!isAcidPhaseStarting()) {
            return false;
        }
        resetAcidWalk();
        state = State.ACID;
        return true;
    }

    static Projectile undodgedProjectile(Iterable<Projectile> projectiles, int id, Projectile dodged) {
        for (Projectile projectile : projectiles) {
            if (projectile.getId() == id && projectile != dodged) {
                return projectile;
            }
        }
        return null;
    }

    private boolean isCloseToRelleka() {
        if (Microbot.getClient().getLocalPlayer() == null) return false;
        return Microbot.getClientThread().invoke(() -> Microbot.getClient().getLocalPlayer().getWorldLocation().distanceTo(new WorldPoint(2670, 3634, 0))) < 80;
    }

    static String deadWalkTeleportItem(boolean pohInRellekka, Predicate<String> inBank) {
        if (pohInRellekka && inBank.test("Teleport to house")) {
            return "Teleport to house";
        }
        if (inBank.test("Rellekka teleport")) {
            return "Rellekka teleport";
        }
        return null;
    }

    private boolean teleportToRellekkaThroughPoh() {
        if (Microbot.getRs2TileObjectCache().query().withId(4525).first() == null && !teleToPoh()) {
            return false;
        }
        Rs2TileObjectModel pohPortal = Microbot.getRs2TileObjectCache().query().withId(4525).first();
        if (pohPortal != null) {
            pohPortal.click("Enter");
        }
        sleepUntil(this::isCloseToRelleka);
        return true;
    }

    private boolean teleToPoh() {
        if (Rs2Magic.canCast(MagicAction.TELEPORT_TO_HOUSE)) {
            Rs2Magic.cast(MagicAction.TELEPORT_TO_HOUSE);
            sleepUntil(() -> Microbot.getRs2TileObjectCache().query().withId(4525).first() != null);
            return true;
        } else if (Rs2Inventory.hasItem("Teleport to house")) {
            Rs2Inventory.interact("Teleport to house", "break");
            sleepUntil(() -> Microbot.getRs2TileObjectCache().query().withId(4525).first() != null);
            return true;
        }
        return false;
    }

    private void redBallWalk() {
        WorldPoint currentPlayerLocation = Microbot.getClientThread().invoke(() -> Microbot.getClient().getLocalPlayer().getWorldLocation());
        final WorldPoint _sideStepLocation = sideStepTile(currentPlayerLocation, Rs2Random.between(0, 2) == 1, Rs2Tile::isWalkable);
        Rs2Walker.walkFastLocal(LocalPoint.fromWorld(Microbot.getClient(), _sideStepLocation));
        Rs2Player.waitForWalking();
        sleepUntil(() -> _sideStepLocation.equals(Microbot.getClientThread().invoke(() -> Microbot.getClient().getLocalPlayer().getWorldLocation())));
    }

    static WorldPoint sideStepTile(WorldPoint from, boolean west, Predicate<WorldPoint> walkable) {
        WorldPoint preferred = new WorldPoint(from.getX() + (west ? -2 : 2), from.getY(), 0);
        WorldPoint other = new WorldPoint(from.getX() + (west ? 2 : -2), from.getY(), 0);
        return walkable.test(preferred) || !walkable.test(other) ? preferred : other;
    }

    WorldPoint findSafeTile(WorldPoint vorkathLoc, WorldPoint playerLoc) {
        List<WorldPoint> laneTiles = safeWooxTiles(vorkathLoc, true);
        List<WorldPoint> otherTiles = safeWooxTiles(vorkathLoc, false);
        Predicate<WorldPoint> longRun = tile -> safeRunLength(vorkathLoc, tile) >= MIN_WOOX_RUN;

        List<List<WorldPoint>> candidates = List.of(
                laneTiles.stream().filter(longRun).collect(Collectors.toList()),
                otherTiles.stream().filter(longRun).collect(Collectors.toList()),
                laneTiles,
                otherTiles);
        Predicate<WorldPoint> safePath = tile -> isPathSafe(playerLoc, tile);
        return Stream.concat(
                        candidates.stream().map(tiles -> closestTile(playerLoc, tiles, safePath)),
                        candidates.stream().map(tiles -> closestTile(playerLoc, tiles, tile -> true)))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private WorldPoint closestTile(WorldPoint playerLoc, List<WorldPoint> tiles, Predicate<WorldPoint> allowed) {
        Comparator<WorldPoint> closest = Comparator.<WorldPoint>comparingInt(tile -> tile.distanceTo2D(playerLoc))
                .thenComparingInt(tile -> Math.abs(tile.getX() - playerLoc.getX()));
        return tiles.stream()
                .filter(allowed)
                .min(closest)
                .orElse(null);
    }

    private List<WorldPoint> safeWooxTiles(WorldPoint vorkathLoc, boolean laneRow) {
        List<WorldPoint> tiles = new ArrayList<>();
        for (int offset : WOOX_ROW_OFFSETS) {
            if ((offset == 0) != laneRow) {
                continue;
            }
            WorldPoint swPoint = new WorldPoint(vorkathLoc.getX() + 1, vorkathLoc.getY() - 8 + offset, 0);
            new WorldArea(swPoint, 5, 1).toWorldPointList().stream().filter(this::isTileSafe).forEach(tiles::add);
        }
        return tiles;
    }

    boolean isWooxTile(WorldPoint vorkathLoc, WorldPoint tile) {
        int offset = tile.getY() - (vorkathLoc.getY() - 8);
        return tile.getX() >= vorkathLoc.getX() + 1 && tile.getX() <= vorkathLoc.getX() + 5
                && Arrays.stream(WOOX_ROW_OFFSETS).anyMatch(rowOffset -> rowOffset == offset);
    }

    private int[] safeRun(WorldPoint vorkathLoc, WorldPoint tile) {
        int minX = vorkathLoc.getX() + 1;
        int maxX = vorkathLoc.getX() + 5;
        int west = tile.getX();
        while (west - 1 >= minX && isTileSafe(new WorldPoint(west - 1, tile.getY(), 0))) {
            west--;
        }
        int east = tile.getX();
        while (east + 1 <= maxX && isTileSafe(new WorldPoint(east + 1, tile.getY(), 0))) {
            east++;
        }
        return new int[]{west, east};
    }

    int safeRunLength(WorldPoint vorkathLoc, WorldPoint tile) {
        int[] run = safeRun(vorkathLoc, tile);
        return run[1] - run[0] + 1;
    }

    boolean canAttackDuringAcid(WorldPoint vorkathLoc, WorldPoint playerLoc, boolean rapidFireInFlight) {
        return !rapidFireInFlight
                && playerLoc.getY() == vorkathLoc.getY() - 8
                && isWooxTile(vorkathLoc, playerLoc)
                && isTileSafe(playerLoc)
                && safeRunLength(vorkathLoc, playerLoc) >= MIN_WOOX_RUN;
    }

    boolean isTileSafe(WorldPoint tile) {
        return !acidPools.contains(tile)
                && !acidPools.contains(new WorldPoint(tile.getX(), tile.getY() + 1, tile.getPlane()));
    }

    boolean isPathSafe(WorldPoint from, WorldPoint to) {
        int x = from.getX();
        int y = from.getY();
        while (x != to.getX() || y != to.getY()) {
            x += Integer.signum(to.getX() - x);
            y += Integer.signum(to.getY() - y);
            if (acidPools.contains(new WorldPoint(x, y, to.getPlane()))) {
                return false;
            }
        }
        return true;
    }

    WorldPoint wooxWalkTarget(WorldPoint vorkathLoc, WorldPoint playerLoc, WorldPoint currentTarget) {
        int rowY = vorkathLoc.getY() - 8;
        int laneY = playerLoc.getY() == rowY + 1 ? rowY : playerLoc.getY();
        WorldPoint rowTile = new WorldPoint(playerLoc.getX(), laneY, 0);
        if (!isWooxTile(vorkathLoc, rowTile) || !isTileSafe(rowTile)) {
            return findSafeTile(vorkathLoc, playerLoc);
        }

        int[] run = safeRun(vorkathLoc, rowTile);
        int west = run[0];
        int east = run[1];
        if (east - west + 1 < MIN_WOOX_RUN) {
            WorldPoint longerRun = findSafeTile(vorkathLoc, playerLoc);
            if (longerRun != null && isPathSafe(playerLoc, longerRun)
                    && safeRunLength(vorkathLoc, longerRun) > east - west + 1) {
                return longerRun;
            }
        }

        if (currentTarget != null && !currentTarget.equals(rowTile) && currentTarget.getY() == laneY
                && currentTarget.getX() >= west && currentTarget.getX() <= east) {
            return currentTarget;
        }
        int farX = east - rowTile.getX() >= rowTile.getX() - west ? east : west;
        return new WorldPoint(farX, laneY, 0);
    }

    boolean shouldTurnEarly(WorldPoint vorkathLoc, WorldPoint playerLoc, WorldPoint currentTarget, boolean rapidFireInFlight) {
        return rapidFireInFlight
                && currentTarget != null
                && currentTarget.getY() == playerLoc.getY()
                && Math.abs(currentTarget.getX() - playerLoc.getX()) == 1
                && isWooxTile(vorkathLoc, playerLoc)
                && isTileSafe(playerLoc)
                && safeRunLength(vorkathLoc, playerLoc) > MIN_WOOX_RUN;
    }

    WorldPoint nextAcidWalkTarget(WorldPoint vorkathLoc, WorldPoint playerLoc, WorldPoint currentTarget, boolean rapidFireInFlight) {
        boolean turnEarly = shouldTurnEarly(vorkathLoc, playerLoc, currentTarget, rapidFireInFlight);
        return wooxWalkTarget(vorkathLoc, playerLoc, turnEarly ? null : currentTarget);
    }

    void resetAcidWalk() {
        acidWalkTarget = null;
        lastAcidPlayerLoc = null;
        lastAcidTick = -1;
        lastAcidEatTick = -1;
    }

    static boolean acidEatReady(int tick, int lastEatTick) {
        return lastEatTick < 0 || tick - lastEatTick >= ACID_EAT_DELAY_TICKS;
    }

    void handleAcidWalk() {
        Object[] clientState = Microbot.getClientThread().invoke(() -> {
            boolean hasAcidProj = doesProjectileExistById(acidProjectileId);
            boolean hasRedAcidProj = doesProjectileExistById(acidRedProjectileId);

            List<WorldPoint> acidTiles = Microbot.getRs2TileObjectCache().query()
                    .withIds(ObjectID.VORKATH_ACID, ObjectID.OLM_ACID_POOL, ObjectID.MYQ5_ACID_POOL)
                    .toList()
                    .stream()
                    .map(Rs2TileObjectModel::getWorldLocation)
                    .collect(Collectors.toCollection(ArrayList::new));

            WorldPoint playerLoc = Microbot.getClient().getLocalPlayer().getWorldLocation();
            WorldPoint vorkathLoc = vorkath.getWorldLocation();

            return new Object[]{hasAcidProj, hasRedAcidProj, acidTiles, playerLoc, vorkathLoc};
        });

        boolean hasAcidProj = (boolean) clientState[0];
        boolean hasRedAcidProj = (boolean) clientState[1];
        @SuppressWarnings("unchecked")
        List<WorldPoint> acidTiles = (List<WorldPoint>) clientState[2];
        WorldPoint playerLocation = (WorldPoint) clientState[3];
        WorldPoint vorkathLoc = (WorldPoint) clientState[4];

        if (!hasAcidProj && !hasRedAcidProj && acidTiles.isEmpty()) {
            vorkath.click("Attack");
            state = State.FIGHT_VORKATH;
            acidPools.clear();
            resetAcidWalk();
            return;
        }

        acidPools.addAll(acidTiles);

        int tick = Microbot.getClient().getTickCount();
        if (tick == lastAcidTick) {
            return;
        }
        lastAcidTick = tick;

        boolean attack = walkAcidLane(vorkathLoc, playerLocation, hasRedAcidProj);

        if (acidEatReady(tick, lastAcidEatTick) && Rs2Player.eatAt(60)) {
            lastAcidEatTick = tick;
        }

        if (attack) {
            vorkath.click("Attack");
        }
    }

    private boolean walkAcidLane(WorldPoint vorkathLoc, WorldPoint playerLocation, boolean rapidFireInFlight) {
        boolean moved = !playerLocation.equals(lastAcidPlayerLoc);
        lastAcidPlayerLoc = playerLocation;

        if (playerLocation.equals(acidWalkTarget) && isTileSafe(acidWalkTarget)) {
            acidWalkTarget = null;
            if (canAttackDuringAcid(vorkathLoc, playerLocation, rapidFireInFlight)) {
                return true;
            }
        }

        WorldPoint target = nextAcidWalkTarget(vorkathLoc, playerLocation, acidWalkTarget, rapidFireInFlight);
        if (target == null) {
            return false;
        }
        if (target.equals(playerLocation)) {
            acidWalkTarget = null;
            return canAttackDuringAcid(vorkathLoc, playerLocation, rapidFireInFlight);
        }
        if (!target.equals(acidWalkTarget) || !moved) {
            acidWalkTarget = target;
            Rs2Walker.walkFastLocal(LocalPoint.fromWorld(Microbot.getClient(), target));
        }
        return false;
    }
}