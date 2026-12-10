package net.runelite.client.plugins.microbot.arrowmaker;

import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.arrowmaker.ArrowConfig;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import java.util.concurrent.TimeUnit;

public class ArrowScript extends Script {

    private static final int ACTION_START_TIMEOUT_MS = 3000;
    private static final int BATCH_IDLE_TIMEOUT_MS = 3000;

    public boolean run(ArrowConfig config) {
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
				if (!super.run()) return;
				if (!Microbot.isLoggedIn()) return;
                if (config.ARROWBool()) {
                    checkAndUseItem(config.ARROW().getItem1(), config.ARROW().getItem2(), config.ARROW().getLvlreq());
                }
                if (config.BOLTBool()) {
                    checkAndUseItem(config.BOLT().getItem1(), config.BOLT().getItem2(), config.BOLT().getLvlreq());
                }
                if (config.DARTBool()) {
                    checkAndUseItem(config.DART().getItem1(), config.DART().getItem2(), config.DART().getLvlreq());
                }
                if (config.TIPPINGBool()) {
                    checkAndUseItem(config.TIP().getItem1(), config.TIP().getItem2(), config.TIP().getLvlreq());
                }
                if (config.DRAGONTIPPINGBool()) {
                    checkAndUseItem(config.DragonTIP().getItem1(), config.DragonTIP().getItem2(), config.DragonTIP().getLvlreq());
                }
            } catch (Exception ex) {
                Microbot.logStackTrace(this.getClass().getSimpleName(), ex);
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    private void checkAndUseItem(String item1, String item2, int levelRequired) {
        if (!isRunning() || !hasMaterials(item1, item2)) return;
        int materialsBefore = materialCount(item1, item2);
        if (!Rs2Inventory.combine(item1, item2)) return;
        boolean started = sleepUntil(() -> Rs2Widget.isProductionWidgetOpen()
                || materialCount(item1, item2) != materialsBefore, ACTION_START_TIMEOUT_MS);
        if (!started) {
            String reason = stopReason(item1, item2, Rs2Player.getBoostedSkillLevel(Skill.FLETCHING), levelRequired, Rs2Inventory.isFull());
            if (reason != null) stop(reason);
            return;
        }
        if (Rs2Widget.isProductionWidgetOpen()) {
            Rs2Keyboard.keyPress('1');
            waitForBatch(item1, item2);
        }
    }

    private void waitForBatch(String item1, String item2) {
        while (isRunning() && hasMaterials(item1, item2)) {
            if (!Rs2Inventory.waitForInventoryChanges(BATCH_IDLE_TIMEOUT_MS) && !Rs2Player.isAnimating()) return;
        }
    }

    private static boolean hasMaterials(String item1, String item2) {
        return Rs2Inventory.count(item1) > 0 && Rs2Inventory.count(item2) > 0;
    }

    private static int materialCount(String item1, String item2) {
        return Rs2Inventory.itemQuantity(item1, false) + Rs2Inventory.itemQuantity(item2, false);
    }

    static String stopReason(String item1, String item2, int fletchingLevel, int levelRequired, boolean inventoryFull) {
        if (fletchingLevel > 0 && fletchingLevel < levelRequired) {
            return "Arrow Maker stopped: using " + item1 + " on " + item2 + " needs Fletching level " + levelRequired
                    + ", you have " + fletchingLevel + ". Pick something you have the level for.";
        }
        if (inventoryFull) {
            return "Arrow Maker stopped: the inventory is full, so there is no space for what you are making. "
                    + "Free an inventory slot and start again.";
        }
        return null;
    }

    private void stop(String reason) {
        Microbot.log(reason);
        Microbot.showMessage(reason);
        Microbot.stopPlugin(ArrowPlugin.class);
    }
}
