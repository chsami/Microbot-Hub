package net.runelite.client.plugins.microbot.varrockcleaner;


import net.runelite.api.ChatMessageType;
import net.runelite.api.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import org.slf4j.event.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

public class VarrockCleanerScript extends Script {

    private enum State {
        TAKE_UNCLEANED,
        CLEAN_FIND,
        STORAGE_CRATE,
        DROP_ITEMS
    }

    static final String[] WORN_KIT = {"Leather gloves", "Leather boots"};
    static final String[] CARRIED_KIT = {"Rock pick", "Trowel", "Specimen brush"};
    static final String KIT_REFUSED_TEXT = "full archaeology kit";
    static final String WEAR_KIT_REASON = "Museum Cleaner stopped: wear Leather gloves and Leather boots, then start again.";
    static final String KIT_REFUSED_REASON = "Museum Cleaner stopped: the specimen table needs the full archaeology kit.";
    static final String CRATE_REASON = "Museum Cleaner stopped: could not add your finds to the Storage crate.";
    private static final int MAX_CRATE_ATTEMPTS = 5;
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

    public boolean run(VarrockCleanerConfig config) {
        shutdown();
        currentState = State.TAKE_UNCLEANED;
        kitRefused = false;
        triedToolsRack = false;
        crateAttempts = 0;

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn() || !super.run()) return;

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

    static boolean isKitRefusal(ChatMessageType type, String message) {
        if (message == null) return false;
        if (type != ChatMessageType.GAMEMESSAGE && type != ChatMessageType.MESBOX && type != ChatMessageType.SPAM) return false;
        return message.toLowerCase().contains(KIT_REFUSED_TEXT);
    }

    static String missingToolsReason(List<String> tools) {
        return "Museum Cleaner stopped: take " + String.join(", ", tools) + " from the Tools rack, then start again.";
    }

    void onKitRefused() {
        kitRefused = true;
    }

    private List<String> missingTools() {
        return missingItems(CARRIED_KIT, item -> Rs2Inventory.contains(item));
    }

    private boolean prepareKit() {
        for (String item : missingItems(WORN_KIT, worn -> Rs2Equipment.isWearing(worn, true))) {
            if (!Rs2Inventory.wield(item) || !sleepUntil(() -> Rs2Equipment.isWearing(item, true), 3000)) {
                stopWithReason(WEAR_KIT_REASON);
                return false;
            }
        }
        if (missingTools().isEmpty()) return true;
        if (!triedToolsRack) {
            triedToolsRack = true;
            takeToolsFromRack();
            if (missingTools().isEmpty()) return true;
        }
        stopWithReason(missingToolsReason(missingTools()));
        return false;
    }

    private void takeToolsFromRack() {
        if (!Microbot.getRs2TileObjectCache().query().interact(ObjectID.TOOLS_24535, "Take")) return;
        sleepUntil(() -> missingTools().isEmpty() || Rs2Dialogue.hasSelectAnOption(), 10000);
        if (Rs2Dialogue.hasSelectAnOption()) {
            Rs2Dialogue.keyPressForDialogueOption(1);
        }
        sleepUntil(() -> missingTools().isEmpty(), 5000);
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

    private void cleanFinds() {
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
        String[] itemsToKeep = {"Antique lamp", "Trowel", "Rock pick", "Specimen brush"};
        if (Rs2Inventory.dropAllExcept(itemsToKeep)) {
            currentState = State.TAKE_UNCLEANED;
        }
    }

    public void stop() {
        Microbot.log("Varrack Cleaner plugin stopped.");
        currentState = State.TAKE_UNCLEANED;
        super.shutdown();
    }
}
