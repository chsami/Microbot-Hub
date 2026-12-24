package net.runelite.client.plugins.microbot.moonsofperil.handlers;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.moonsofperil.enums.State;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilConfig;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilPlugin;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

import static net.runelite.client.plugins.microbot.util.Global.sleep;
import static net.runelite.client.plugins.microbot.util.Global.sleepUntil;

import java.util.List;

public class DeathHandler implements BaseHandler {
    static final int MAX_GRAVE_ATTEMPTS = 3;

    private final boolean shutdownOnDeath;
    private final boolean debugLogging;
    private boolean gravePending;
    private boolean travelItemsReady;
    private int graveAttempts;

    public DeathHandler(MoonsOfPerilConfig cfg) {
        this.shutdownOnDeath = cfg.shutdownOnDeath();
        this.debugLogging = cfg.debugLogging();
    }

    @Override
    public boolean validate() {
        boolean nearLumbridge = isNearLumbridgeSpawn();
        if (nearLumbridge && !shutdownOnDeath) {
            gravePending = true;
            graveAttempts = 0;
            travelItemsReady = false;
        }
        return nearLumbridge || gravePending;
    }

    @Override
    public State execute() {
        if (shutdownOnDeath) {
            String message = "Player is at the Lumbridge respawn point and 'Shutdown on death' is on, so the script stopped.";
            Microbot.log(message);
            Microbot.showMessage(message, 8_000);
            Microbot.stopPlugin(MoonsOfPerilPlugin.class);
            return null;
        }

        if (isNearLumbridgeSpawn()) {
            if (debugLogging) {Microbot.log("Player detected near Lumbridge spawn. Starting death handler sequence");}
        } else {
            graveAttempts++;
            gravePending = graveAttempts < MAX_GRAVE_ATTEMPTS;
            if (debugLogging) {Microbot.log("Grave not looted yet. Retry " + graveAttempts + " of " + MAX_GRAVE_ATTEMPTS);}
        }

        if (!travelItemsReady) {
            travelItemsReady = retrieveTravelItems();
            if (travelItemsReady) {
                sleep(1_200);
            }
        }
        if (travelItemsReady && retrieveDeathItems()) {
            gravePending = false;
            sleep(1_200);
            equipDeathItems();
        } else if (graveAttempts >= MAX_GRAVE_ATTEMPTS) {
            Microbot.log("Could not loot the grave after " + MAX_GRAVE_ATTEMPTS + " retries, continuing without the items left in it.");
        }
        return null;
    }

    private boolean isNearLumbridgeSpawn() {
        return Rs2Player.isInArea(new WorldPoint(3221, 3219, 0), 30);
    }

    /**
     * Travels to nearest bank and retrieves runes required for Civitas illa Fortis teleport.
     */
    private boolean retrieveTravelItems() {
        BreakHandlerScript.setLockState(true);
        Rs2Walker.walkTo(Rs2Bank.getNearestBank().getWorldPoint(), 1);
        sleep(600);
        if (Rs2Bank.openBank()) {
            sleep(600);
            Rs2Bank.withdrawOne(ItemID.FIRERUNE);
            sleep(600);
            Rs2Bank.withdrawOne(ItemID.EARTHRUNE);
            sleep(600);
            Rs2Bank.withdrawX(ItemID.LAWRUNE, 2);
            sleep(600);
            Rs2Bank.closeBank();
            BreakHandlerScript.setLockState(false);
            return true;
        }
        BreakHandlerScript.setLockState(false);
        return false;
    }

    private boolean retrieveDeathItems() {
        WorldPoint graveLocation = new WorldPoint(1440, 9626, 1);
        if (debugLogging) {Microbot.log("Attempting to walk back to grave site");}
        Rs2Walker.walkTo(graveLocation, 2);
        sleepUntil(() -> {
            WorldPoint playerLocation = Rs2Player.getWorldLocation();
            return playerLocation != null && playerLocation.distanceTo(graveLocation) <= 3;
        }, 60_000);
        if (Microbot.getRs2NpcCache().query().withId(NpcID.GRAVESTONE_DEFAULT).interact("Loot")) {
            if (debugLogging) {Microbot.log("Successfully looted gravestone");}
            return true;
        }
        return false;
    }

    private void equipDeathItems() {
        if (debugLogging) {Microbot.log("Attempting to equip items retrieved");}
        List<Rs2ItemModel> items = Rs2Inventory.all();
        for (Rs2ItemModel i:items) {
            Rs2Inventory.equip(i.getId());
            sleep(300);
        }
    }
}
