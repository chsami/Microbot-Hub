package net.runelite.client.plugins.microbot.varrockcleaner;


import net.runelite.api.ChatMessageType;
import net.runelite.api.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import org.slf4j.event.Level;

import java.util.ArrayList;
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

    static final String[] KIT_WORN = {"Leather gloves", "Leather boots"};
    static final String[] KIT_CARRIED = {"Rock pick", "Trowel", "Specimen brush"};
    static final int MAX_CRATE_ATTEMPTS = 3;
    private static final String KIT_REFUSED_TEXT = "full archaeology kit";
    private static final String ANTIQUE_LAMP = "Antique lamp";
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
    private int crateAttempts;
    private Set<Integer> startingItemIds;

    public boolean run(VarrockCleanerConfig config) {
        shutdown();
        currentState = State.TAKE_UNCLEANED;
        kitRefused = false;
        crateAttempts = 0;
        startingItemIds = null;

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn() || !super.run()) return;

                if (startingItemIds == null) {
                    startingItemIds = Rs2Inventory.items().map(Rs2ItemModel::getId).collect(Collectors.toSet());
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

    void onKitRefused() {
        kitRefused = true;
    }

    static boolean isKitRefusal(ChatMessageType type, String message) {
        if (message == null) return false;
        if (type != ChatMessageType.GAMEMESSAGE && type != ChatMessageType.MESBOX && type != ChatMessageType.SPAM) return false;
        return message.toLowerCase().contains(KIT_REFUSED_TEXT);
    }

    static List<String> missingKit(Predicate<String> isWorn, Predicate<String> isCarried) {
        List<String> missing = new ArrayList<>();
        for (String item : KIT_WORN) {
            if (!isWorn.test(item)) missing.add(item);
        }
        for (String item : KIT_CARRIED) {
            if (!isCarried.test(item)) missing.add(item);
        }
        return missing;
    }

    static String missingKitReason(List<String> missing) {
        return "Museum Cleaner stopped: missing " + String.join(", ", missing)
                + ". Wear leather gloves and boots and carry a rock pick, trowel and specimen brush (Take them from the Tools rack).";
    }

    static boolean keepsItem(int id, String name, Set<Integer> startingItemIds) {
        if (startingItemIds != null && startingItemIds.contains(id)) return true;
        if (name == null) return false;
        if (name.equalsIgnoreCase(ANTIQUE_LAMP)) return true;
        for (String item : KIT_CARRIED) {
            if (name.equalsIgnoreCase(item)) return true;
        }
        for (String item : KIT_WORN) {
            if (name.equalsIgnoreCase(item)) return true;
        }
        return false;
    }

    private boolean hasFullKit() {
        List<String> missing = missingKit(name -> Rs2Equipment.isWearing(name, true), name -> Rs2Inventory.contains(name));
        if (missing.isEmpty()) return true;
        stopWithReason(missingKitReason(missing));
        return false;
    }

    private void takeUncleanedFinds() {
        if (!hasFullKit()) return;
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

    private void cleanFinds() {
        if (!hasFullKit()) return;
        if (!Rs2Inventory.contains("Uncleaned find")) {
            currentState = State.STORAGE_CRATE;
            return;
        }
        kitRefused = false;
        if (Microbot.getRs2TileObjectCache().query().interact(ObjectID.SPECIMEN_TABLE_24556, "Clean")) {
            sleepUntil(() -> kitRefused || !Rs2Inventory.contains("Uncleaned find"), 30000);
            if (kitRefused) {
                stopWithReason("Museum Cleaner stopped: the game needs a full archaeology kit to clean finds. Wear leather gloves and boots and carry a rock pick, trowel and specimen brush (Take them from the Tools rack).");
                return;
            }
            if (!Rs2Inventory.contains("Uncleaned find")) {
                currentState = State.STORAGE_CRATE;
            }
        }
    }

    private boolean hasRareItems() {
        return Rs2Inventory.contains(RARE_ITEMS);
    }

    private void storeFindsInCrate() {
        if (!hasRareItems()) {
            crateAttempts = 0;
            currentState = State.DROP_ITEMS;
            return;
        }
        if (crateAttempts >= MAX_CRATE_ATTEMPTS) {
            stopWithReason("Museum Cleaner stopped: could not add finds to the Storage crate after " + MAX_CRATE_ATTEMPTS + " tries.");
            return;
        }
        crateAttempts++;

        if (Microbot.getRs2TileObjectCache().query().interact(ObjectID.STORAGE_CRATE, "Add finds")) {
            sleepUntil(() -> Rs2Dialogue.hasSelectAnOption() || !hasRareItems(), 5000);
            if (Rs2Dialogue.hasSelectAnOption() && Rs2Dialogue.keyPressForDialogueOption(2)) {
                sleepUntil(() -> !hasRareItems(), 3000);
            }
        }
    }

    private void dropUnwantedItems() {
        if (Rs2Inventory.dropAllExcept(item -> keepsItem(item.getId(), item.getName(), startingItemIds))) {
            if (Rs2Inventory.isFull()) {
                stopWithReason("Museum Cleaner stopped: the inventory is full of items you brought. Free some slots for Uncleaned finds.");
                return;
            }
            currentState = State.TAKE_UNCLEANED;
        }
    }

    private void stopWithReason(String reason) {
        Microbot.log(reason, Level.WARN);
        Microbot.status = reason;
        shutdown();
        Microbot.stopPlugin(VarrockCleanerPlugin.class);
        Microbot.showMessage(reason);
    }

    public void stop() {
        Microbot.log("Varrack Cleaner plugin stopped.");
        currentState = State.TAKE_UNCLEANED;
        super.shutdown();
    }
}
