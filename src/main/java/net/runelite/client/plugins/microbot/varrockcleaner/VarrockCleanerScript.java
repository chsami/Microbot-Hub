package net.runelite.client.plugins.microbot.varrockcleaner;


import net.runelite.api.ChatMessageType;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.InteractOrder;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import org.slf4j.event.Level;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class VarrockCleanerScript extends Script {

    private enum State {
        TAKE_UNCLEANED,
        CLEAN_FIND,
        STORAGE_CRATE,
        DROP_ITEMS
    }

    static final String[] WORN_KIT = {"Leather gloves", "Leather boots"};
    private static final EquipmentInventorySlot[] WORN_KIT_SLOTS = {EquipmentInventorySlot.GLOVES, EquipmentInventorySlot.BOOTS};
    static final String[] CARRIED_KIT = {"Rock pick", "Trowel", "Specimen brush"};
    static final String KIT_REFUSED_TEXT = "full archaeology kit";
    static final String KIT_REFUSED_REASON = "Museum Cleaner stopped: the specimen table says you need the full archaeology kit. Check that you are wearing Leather gloves and Leather boots and have a Rock pick, Trowel and Specimen brush in your inventory. If you have them all, take a fresh set from the Tools rack, then start again.";
    static final String UNCLEANED_FIND = "Uncleaned find";
    static final String ANTIQUE_LAMP = "Antique lamp";
    static final int MAX_CRATE_ATTEMPTS = 5;
    static final String CRATE_REASON = "Museum Cleaner stopped: your finds did not go into the Storage crate after " + MAX_CRATE_ATTEMPTS + " tries. Add them to the crate yourself, then start again.";
    private static final String[] RARE_ITEMS = {
            "Old symbol",
            "Ancient symbol",
            "Old coin",
            "Ancient coin",
            "Clean necklace",
            "Pottery",
            "Jewellery",
            "Old chipped vase",
            "Arrowheads"
    };

    private State currentState = State.TAKE_UNCLEANED;
    private volatile boolean kitRefused;
    private boolean triedToolsRack;
    private int crateAttempts;
    private String[] itemsToKeep;

    public boolean run(VarrockCleanerConfig config) {
        shutdown();
        currentState = State.TAKE_UNCLEANED;
        kitRefused = false;
        triedToolsRack = false;
        crateAttempts = 0;
        itemsToKeep = null;

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn() || !super.run()) return;

                if (itemsToKeep == null) {
                    itemsToKeep = keptItems(Rs2Inventory.items().map(Rs2ItemModel::getName).collect(Collectors.toList()));
                }

                switch (currentState) {
                    case TAKE_UNCLEANED:
                        takeUncleanedFinds();
                        break;
                    case CLEAN_FIND:
                        cleanFinds();
                        break;
                    case STORAGE_CRATE:
                        storeFindsInCrate();
                        break;
                    case DROP_ITEMS:
                        dropUnwantedItems();
                        break;
                }

            } catch (Exception ex) {
                Microbot.log(ex.getMessage());
            }
        }, 0, 100, TimeUnit.MILLISECONDS);

        return true;
    }

    static List<String> missingItems(String[] items, Predicate<String> has) {
        List<String> missing = new ArrayList<>();
        for (String item : items) {
            if (!has.test(item)) missing.add(item);
        }
        return missing;
    }

    static String[] keptItems(Collection<String> brought) {
        Set<String> kept = new LinkedHashSet<>();
        for (String name : brought) {
            if (name != null && !name.equalsIgnoreCase(UNCLEANED_FIND)) kept.add(name);
        }
        kept.add(ANTIQUE_LAMP);
        kept.addAll(Arrays.asList(WORN_KIT));
        kept.addAll(Arrays.asList(CARRIED_KIT));
        return kept.toArray(new String[0]);
    }

    static boolean isKitRefusal(ChatMessageType type, String message) {
        if (message == null) return false;
        if (type != ChatMessageType.GAMEMESSAGE && type != ChatMessageType.MESBOX && type != ChatMessageType.SPAM) return false;
        return message.toLowerCase().contains(KIT_REFUSED_TEXT);
    }

    static String joinNames(List<String> names) {
        if (names.size() < 2) return String.join("", names);
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }

    static String missingKitReason(List<String> items) {
        return "Museum Cleaner stopped: take " + joinNames(items) + " from the Tools rack next to the specimen table, then start again.";
    }

    static String makeRoomReason(List<String> items) {
        return "Museum Cleaner stopped: make room in your inventory for " + joinNames(items) + " from the Tools rack, then start again.";
    }

    static String takeOffReason(String worn, String kitItem) {
        return "Museum Cleaner stopped: take off your " + worn + " and wear " + kitItem + " instead, then start again.";
    }

    static String wearFailedReason(String kitItem) {
        return "Museum Cleaner stopped: could not put on " + kitItem + ". Wear it yourself, then start again.";
    }

    void onKitRefused() {
        kitRefused = true;
    }

    private List<String> kitNotAtHand() {
        List<String> missing = missingItems(WORN_KIT, item -> Rs2Equipment.isWearing(item, true) || Rs2Inventory.contains(item));
        missing.addAll(missingItems(CARRIED_KIT, item -> Rs2Inventory.contains(item)));
        return missing;
    }

    boolean prepareKit() {
        List<String> notAtHand = kitNotAtHand();
        if (!notAtHand.isEmpty() && !triedToolsRack) {
            triedToolsRack = true;
            if (Rs2Inventory.emptySlotCount() < notAtHand.size()) {
                stopWithReason(makeRoomReason(notAtHand));
                return false;
            }
            Microbot.log("Museum Cleaner: taking " + joinNames(notAtHand) + " from the Tools rack");
            takeToolsFromRack();
            notAtHand = kitNotAtHand();
        }
        if (!notAtHand.isEmpty()) {
            stopWithReason(missingKitReason(notAtHand));
            return false;
        }
        for (int i = 0; i < WORN_KIT.length; i++) {
            if (!Rs2Equipment.isWearing(WORN_KIT[i], true) && !wearKitItem(WORN_KIT[i], WORN_KIT_SLOTS[i])) return false;
        }
        return true;
    }

    private boolean wearKitItem(String item, EquipmentInventorySlot slot) {
        Rs2ItemModel current = Rs2Equipment.get(slot);
        if (current != null) {
            stopWithReason(takeOffReason(current.getName(), item));
            return false;
        }
        Microbot.log("Museum Cleaner: wearing " + item);
        if (!Rs2Inventory.wield(item) || !sleepUntil(() -> Rs2Equipment.isWearing(item, true), 3000)) {
            stopWithReason(wearFailedReason(item));
            return false;
        }
        return true;
    }

    private void takeToolsFromRack() {
        if (!Microbot.getRs2TileObjectCache().query().interact(ObjectID.TOOLS_24535, "Take")) return;
        sleepUntil(() -> kitNotAtHand().isEmpty() || Rs2Dialogue.hasSelectAnOption(), 10000);
        if (Rs2Dialogue.hasSelectAnOption()) {
            Rs2Dialogue.keyPressForDialogueOption(1);
        }
        sleepUntil(() -> kitNotAtHand().isEmpty(), 5000);
    }

    private void stopWithReason(String reason) {
        Microbot.log(reason, Level.WARN);
        Microbot.status = reason;
        Microbot.stopPlugin(VarrockCleanerPlugin.class);
        Microbot.showMessage(reason);
    }

    private boolean hasRareItems() {
        return Rs2Inventory.contains(RARE_ITEMS);
    }

    private void takeUncleanedFinds() {
        if (!prepareKit()) return;
        if (Rs2Inventory.isFull()) {
            currentState = State.CLEAN_FIND;
            return;
        }
        if (Microbot.getRs2TileObjectCache().query().interact(ObjectID.DIG_SITE_SPECIMEN_ROCKS, "Take")) {
            sleepUntil(() -> !Rs2Inventory.isFull(), 5000);
        }
        if (Rs2Inventory.isFull()) {
            currentState = State.CLEAN_FIND;
        }
    }

    void cleanFinds() {
        if (!prepareKit()) return;
        kitRefused = false;
        if (Rs2Inventory.contains("Uncleaned find") && Microbot.getRs2TileObjectCache().query().interact(ObjectID.SPECIMEN_TABLE_24556, "Clean")) {
            sleepUntil(() -> kitRefused || !Rs2Inventory.contains("Uncleaned find"), 30000);
            if (kitRefused) {
                stopWithReason(KIT_REFUSED_REASON);
                return;
            }
            if (!Rs2Inventory.contains("Uncleaned find")) {
                currentState = State.STORAGE_CRATE;
            }
        }
    }

    private void storeFindsInCrate() {
        if (!Rs2Inventory.contains("Uncleaned find") && Microbot.getRs2TileObjectCache().query().interact(ObjectID.STORAGE_CRATE, "Add finds")) {
            sleepUntil(() -> Rs2Dialogue.isInDialogue() || !hasRareItems(), 5000);
            if (Rs2Dialogue.isInDialogue()) {
                Rs2Keyboard.keyPress('2');
            }
            sleepUntil(() -> !hasRareItems(), 3000);

            if (!hasRareItems()) {
                crateAttempts = 0;
                currentState = State.DROP_ITEMS;
            } else if (++crateAttempts >= MAX_CRATE_ATTEMPTS) {
                stopWithReason(CRATE_REASON);
            }
        }
    }

    private void dropUnwantedItems() {
        if (Rs2Inventory.dropAllExcept(true, InteractOrder.STANDARD, itemsToKeep)) {
            currentState = State.TAKE_UNCLEANED;
        }
    }

    public void stop() {
        Microbot.log("Museum Cleaner stopped.");
        currentState = State.TAKE_UNCLEANED;
        super.shutdown();
    }
}
