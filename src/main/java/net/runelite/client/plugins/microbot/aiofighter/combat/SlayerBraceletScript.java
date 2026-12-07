package net.runelite.client.plugins.microbot.aiofighter.combat;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;

import java.util.concurrent.TimeUnit;

/**
 * Puts on a spare bracelet of slaughter / expeditious bracelet from the inventory once the worn
 * one has crumbled. Only ever fills an empty glove slot, so other gloves are never swapped out.
 */
@Slf4j
public class SlayerBraceletScript extends Script {

    static final String BRACELET_OF_SLAUGHTER = "Bracelet of slaughter";
    static final String EXPEDITIOUS_BRACELET = "Expeditious bracelet";

    /** The bracelet type seen in the glove slot most recently, so a crumbled one is replaced like for like. */
    private String lastWornBracelet = null;

    public boolean run(AIOFighterConfig config) {
        lastWornBracelet = null;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;
                if (!config.reequipSlayerBracelet()) return;
                if (Rs2Bank.isOpen()) return;

                Rs2ItemModel gloves = Rs2Equipment.get(EquipmentInventorySlot.GLOVES);
                if (gloves != null) {
                    if (isSlayerBracelet(gloves.getName())) {
                        lastWornBracelet = braceletType(gloves.getName());
                    }
                    return;
                }

                String bracelet = chooseBracelet(
                        lastWornBracelet,
                        Rs2Inventory.hasItem(BRACELET_OF_SLAUGHTER),
                        Rs2Inventory.hasItem(EXPEDITIOUS_BRACELET));
                if (bracelet == null) return;

                if (Rs2Inventory.wear(bracelet)) {
                    Microbot.log("Equipping spare " + bracelet);
                    sleepUntil(() -> Rs2Equipment.isWearing(EquipmentInventorySlot.GLOVES), 2400);
                }
            } catch (Exception ex) {
                log.error("Slayer bracelet script error", ex);
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    static boolean isSlayerBracelet(String itemName) {
        return braceletType(itemName) != null;
    }

    static String braceletType(String itemName) {
        if (itemName == null) return null;
        String lower = itemName.toLowerCase();
        if (lower.startsWith(BRACELET_OF_SLAUGHTER.toLowerCase())) return BRACELET_OF_SLAUGHTER;
        if (lower.startsWith(EXPEDITIOUS_BRACELET.toLowerCase())) return EXPEDITIOUS_BRACELET;
        return null;
    }

    /**
     * Picks which bracelet to put on for an empty glove slot: the same type that was last worn if a
     * spare of it is carried, otherwise whichever type is in the inventory (slaughter first).
     *
     * @return the bracelet name to wear, or null when no spare is carried
     */
    static String chooseBracelet(String lastWorn, boolean hasSlaughter, boolean hasExpeditious) {
        if (BRACELET_OF_SLAUGHTER.equals(lastWorn) && hasSlaughter) return BRACELET_OF_SLAUGHTER;
        if (EXPEDITIOUS_BRACELET.equals(lastWorn) && hasExpeditious) return EXPEDITIOUS_BRACELET;
        if (hasSlaughter) return BRACELET_OF_SLAUGHTER;
        if (hasExpeditious) return EXPEDITIOUS_BRACELET;
        return null;
    }

    @Override
    public void shutdown() {
        lastWornBracelet = null;
        super.shutdown();
    }
}
