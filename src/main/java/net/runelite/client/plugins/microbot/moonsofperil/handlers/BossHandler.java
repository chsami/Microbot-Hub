package net.runelite.client.plugins.microbot.moonsofperil.handlers;

import net.runelite.api.*;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.widgets.WidgetInfo;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.moonsofperil.enums.Widgets;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilConfig;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilPlugin;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;


import java.util.*;
import java.util.function.BooleanSupplier;

import static net.runelite.client.plugins.microbot.util.Global.sleep;
import static net.runelite.client.plugins.microbot.util.Global.sleepUntil;

public final class BossHandler {

    private final int healthPercentage;
    private final int prayerPercentage;
    private final int cookedBreamMinimum;
    private final boolean debugLogging;
    private static final int EAT_DELAY_TICKS = 3;
    private int nextEatTick;
    private boolean escapeAnnounced;

    public BossHandler(MoonsOfPerilConfig cfg) {
        this.healthPercentage = cfg.healthPercentage();
        this.prayerPercentage = cfg.prayerPercentage();
        this.cookedBreamMinimum = cfg.cookedBreamMinimum();
        this.debugLogging = cfg.debugLogging();
    }

    /** Walks to the chosen boss lobby.
     *
     * Loops the walker with a reached-distance tolerance. The previous implementation called
     * {@code walkWithState(bossWorldPoint, 0)} (exact-tile match) followed by a
     * {@code walkFastCanvas(bossWorldPoint)} fallback; when the walker exited early on a single
     * pass (e.g. cross-region transport, door handler interrupt) the canvas-click fallback tried
     * to click a tile dozens of tiles off-screen, {@code LocalPoint.fromWorld} returned null,
     * and the plugin looped forever without the player ever moving.
     */
    public void walkToBoss(Rs2InventorySetup inventorySetup, String bossName, WorldPoint bossWorldPoint) {
        if (inventorySetup != null) {
            equipInventorySetup(inventorySetup);
        }
        if (debugLogging) {Microbot.log("Walking to " + bossName + " lobby");}

        final int reachedDistance = 3;
        final long deadlineMs = System.currentTimeMillis() + 90_000L;
        while (System.currentTimeMillis() < deadlineMs) {
            WorldPoint loc = Rs2Player.getWorldLocation();
            if (loc != null && loc.distanceTo(bossWorldPoint) <= reachedDistance) {
                break;
            }
            Rs2Walker.walkWithState(bossWorldPoint, reachedDistance);
            sleep(600);
        }

        WorldPoint finalLoc = Rs2Player.getWorldLocation();
        if (finalLoc != null && finalLoc.distanceTo(bossWorldPoint) <= reachedDistance) {
            if (debugLogging) {Microbot.log("Arrived at " + bossName + " lobby");}
            return;
        }
        if (debugLogging) {Microbot.log("Something went wrong. Did not arrive at " + bossName + " lobby");}
    }

    /** True while the “boss check mark” widget is hidden on-screen. i.e. the boss is alive*/
    public boolean bossIsAlive(String bossName, int aliveWidgetId) {
        if (debugLogging) {Microbot.log(bossName + " is alive: " + Rs2Widget.isHidden(aliveWidgetId));}
        return Rs2Widget.isHidden(aliveWidgetId);
    }

    /** Interacts with the Boss statue and waits for the player to be teleported into Boss Arena*/
    public void enterBossArena(String bossName, int bossStatueID, WorldPoint bossWorldPoint) {
        if (!bossWorldPoint.equals(Rs2Player.getWorldLocation())) {
            if (Rs2Walker.walkFastCanvas(bossWorldPoint)) {
                if (debugLogging) {Microbot.log("Walking to statue tile");}
            }
            sleepUntil(() -> bossWorldPoint.equals(Rs2Player.getWorldLocation()));
        }
        if (Microbot.getRs2TileObjectCache().query().interact(bossStatueID, "Use")) {
            if (debugLogging) {Microbot.log("Entering " + bossName + " arena");}
            sleepUntil(() -> !bossWorldPoint.equals(Rs2Player.getWorldLocation()),5_000);
        }
    }

    /** 1. Equips the player's chosen weapon + offhand
     * 2. Eats food if required
     * 3. Drinks potions if required
     * 4. Turns on Player's best offensive melee prayer*/
    public void fightPreparation(Rs2InventorySetup inventorySetup) {
        equipInventorySetup(inventorySetup);
        sleep(600);
        eatIfNeeded();
        sleep(600);
        drinkIfNeeded();
        sleep(600);
        Rs2Player.toggleRunEnergy(true);
        Rs2Camera.resetPitch();
        Rs2Camera.resetZoom();
    }

    /**
     * Equips the inventory setup.
     */
    public void equipInventorySetup(Rs2InventorySetup inventorySetup) {
        if (!inventorySetup.doesEquipmentMatch()) {
            if (Rs2Inventory.isFull()) {
                ResupplyHandler.dropFishingTools();
            }
            inventorySetup.wearEquipment();
        }
    }

    /**
     * Eats food if hitpoints below percentage threshold
     */
    public void eatIfNeeded() {
        int tick = Microbot.getClient().getTickCount();
        if (tick < nextEatTick) {
            return;
        }
        if (Rs2Player.eatAt(healthPercentage)) {
            nextEatTick = tick + EAT_DELAY_TICKS;
        }
    }

    public static boolean isFightActive() {
        return Rs2Widget.isWidgetVisible(Widgets.BOSS_HEALTH_BAR.getID());
    }

    public boolean isOutOfFood() {
        return Rs2Player.getHealthPercentage() < healthPercentage && Rs2Inventory.getInventoryFood().isEmpty();
    }

    public boolean escapeIfOutOfFood(String bossName, WorldPoint bailOutLocation) {
        if (!isOutOfFood()) {
            return false;
        }
        boolean restocks = Rs2Inventory.count(ItemID.BREAM_FISH_COOKED) < cookedBreamMinimum;
        if (!escapeAnnounced) {
            Microbot.log("No food left and HP below " + healthPercentage + "%, leaving the " + bossName + " fight" + (restocks ? " to get more food" : ""));
            escapeAnnounced = true;
        }
        String previousStatus = Microbot.status;
        Microbot.status = "Leaving fight: out of food";
        boolean escaped = bossBailOut(bailOutLocation);
        Microbot.status = previousStatus;
        if (!escaped) {
            Microbot.log("Could not reach the Quick-escape stairs, trying again");
            return false;
        }
        escapeAnnounced = false;
        if (!restocks) {
            String message = "Out of food and Cooked Bream Minimum is " + cookedBreamMinimum + ", so the script cannot restock. Set Cooked Bream Minimum above 0 or bring more food, then start again.";
            Microbot.log(message);
            Microbot.showMessage(message, 8_000);
            Microbot.stopPlugin(MoonsOfPerilPlugin.class);
        }
        return true;
    }

    /**
     * Drinks prayer potion if prayer points below percentage threshold
     */
    public void drinkIfNeeded() {
        int maxPrayer = Rs2Player.getRealSkillLevel(Skill.PRAYER);
        int minimumPrayerPoint = (maxPrayer * prayerPercentage) / 100;
        if (!Rs2Player.hasMoonlightActive()) {
            Rs2Player.drinkPrayerPotion();
        }
        Rs2Player.drinkPrayerPotionAt(minimumPrayerPoint);
    }

    /**
     * Turns on Player's best offensive melee prayer and returns true
     */
    public static void meleePrayerOn() {
        Rs2Prayer.toggle(Objects.requireNonNull(Rs2Prayer.getBestMeleePrayer()), true);
    }

    /**
     * Returns true if the sigil NPC (the highlighted attack tile) is present
     */
    public static boolean isNormalAttackSequence(int sigilNpcID) {
        return Microbot.getRs2NpcCache().query().withId(sigilNpcID).nearest() != null;
    }

    private static boolean hasSigilMoved(int sigilNpcID, WorldPoint knownLocation) {
        Rs2NpcModel sigil = Microbot.getRs2NpcCache().query().withId(sigilNpcID).nearest();
        return sigil == null || !knownLocation.equals(sigil.getWorldLocation());
    }

    /**
     * “Normal” attack phase: follow ≤ 3 sigil squares, stand on the
     * matching attack tile, and keep attacking the boss.
     *
     * @param sigilNpcID  NPC ID of the 2×2 sigil marker
     * @param bossNpcID   NPC ID of the Eclipse boss
     * @param attackTiles WorldPoints from Locations enum
     */
    public void normalAttackSequence(int sigilNpcID,
                                            int bossNpcID,
                                            WorldPoint[] attackTiles, Rs2InventorySetup inventorySetup)
    {
        normalAttackSequence(sigilNpcID, bossNpcID, attackTiles, inventorySetup, () -> false);
    }

    public void normalAttackSequence(int sigilNpcID,
                                            int bossNpcID,
                                            WorldPoint[] attackTiles, Rs2InventorySetup inventorySetup,
                                            BooleanSupplier specialStarted)
    {
        if (debugLogging) {Microbot.log("Script has entered the normal attack sequence loop");}
        WorldPoint lastSigilSW = null;
        WorldPoint currentTarget = null;
        int sigilMoves = 0;
        equipInventorySetup(inventorySetup);
        sleep(150);
        meleePrayerOn();
        Rs2Player.toggleRunEnergy(true);
        sleep(150);

        while (sigilMoves <= 3 && !specialStarted.getAsBoolean() && isNormalAttackSequence(sigilNpcID))
        {
            /* 1 ─ detect a new sigil square */
            Rs2NpcModel sigil = Microbot.getRs2NpcCache().query().withId(sigilNpcID).nearest();
            if (sigil == null) {
                sleep(300);
                if (debugLogging) {Microbot.log("Sigil not found. Breaking out of sequence");}
                break;
            }
            WorldPoint sigilLocation = sigil.getWorldLocation();
            if (!sigilLocation.equals(lastSigilSW)) {
                ++sigilMoves;
                lastSigilSW = sigilLocation;

                /* 2 ─ choose *once* the nearest predefined attack tile ≤1 away */
                currentTarget = sigilLocation;
                for (WorldPoint atk : attackTiles) {
                    if (atk.distanceTo(sigilLocation) <= 1) {
                        currentTarget = atk;
                        break;
                    }
                }
                if (debugLogging) {Microbot.log("Sigil #" + sigilMoves + ": target tile = " + currentTarget);}
            }

            /* 3 ─ run onto the target tile if not already there */
            final WorldPoint dest = currentTarget;
            final BooleanSupplier positionOutdated = () -> specialStarted.getAsBoolean() || hasSigilMoved(sigilNpcID, sigilLocation);
            if (!dest.equals(Rs2Player.getWorldLocation())) {
                if (debugLogging) {Microbot.log("Running to attack tile target location: " + currentTarget);}
                if (Rs2Walker.walkFastCanvas(currentTarget, true)) {
                    sleepUntil(() -> dest.equals(Rs2Player.getWorldLocation()) || positionOutdated.getAsBoolean(), 3_000);
                }
            }

            eatIfNeeded();
            if (!hasSigilMoved(sigilNpcID, sigilLocation)) {
                drinkIfNeeded();
            }

            if (isOutOfFood()) {
                if (debugLogging) {Microbot.log("Out of food with low hitpoints, stopping the attack");}
                break;
            }

            if (!dest.equals(Rs2Player.getWorldLocation())) {
                if (debugLogging) {Microbot.log("Not on the attack tile yet, holding the attack until the walk click lands");}
                sleepUntil(positionOutdated, 300);
                continue;
            }

            if (specialStarted.getAsBoolean()) {
                if (debugLogging) {Microbot.log("Special attack started, stopping the normal attack sequence");}
                break;
            }

            /* 4 ─ attack the boss whenever not in combat */
            Rs2NpcModel boss = Microbot.getRs2NpcCache().query().withId(bossNpcID).nearest();
            if (boss != null && !Rs2Combat.inCombat() && !hasSigilMoved(sigilNpcID, sigilLocation)) {
                if (debugLogging) {Microbot.log("Attacking the boss");}
                Microbot.getRs2NpcCache().query().withId(bossNpcID).interact("Attack");
            }

            sleepUntil(positionOutdated, 300);
        }
        if (debugLogging) {Microbot.log("Breaking out of the normal attack sequence");}
    }

    /** True if the WorldPoint param is located on a dangerous tile*/
    public static boolean inDanger(WorldPoint location) {
        return Rs2Tile.getDangerousGraphicsObjectTiles().containsKey(location);
    }

    /** Runs the player out of the arena */
    public boolean bossBailOut(WorldPoint bailOutLocation) {
        int exitStairsGroundObjectID = 53003;
        long endTime = System.currentTimeMillis() + 10_000;

        while (System.currentTimeMillis() < endTime) {
            if (Microbot.getRs2TileObjectCache().query().interact(exitStairsGroundObjectID)) {
                if (sleepUntil(() -> !Rs2Widget.isWidgetVisible(Widgets.BOSS_HEALTH_BAR.getID()),5_000)) {
                    if (debugLogging) {Microbot.log("Successfully bailed out of the boss arena");}
                    return true;
                }
                continue;
            }

            if (debugLogging) {Microbot.log("Couldn't interact with the door. Attempting to move closer");}
            Rs2Walker.walkFastCanvas(bailOutLocation, true);
            sleep(600);
        }
        if (debugLogging) {Microbot.log("Timeout: Failed to bail out of the boss arena after 10 seconds.");}
        return false;
    }

    /** If current run energy is less than 80%, recharges run energy at a campfire located on the world canvas */
    public static void rechargeRunEnergy() {
        if (Microbot.getRs2TileObjectCache().query().withId(ObjectID.PMOON_RANGE).nearest() != null && Rs2Player.getRunEnergy() <=80) {
            Microbot.getRs2TileObjectCache().query().interact(ObjectID.PMOON_RANGE, "Make-cuppa");
            sleep(600);
        }
    }
}
