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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class VarrockCleanerScript extends Script {

    enum State {
        TAKE_UNCLEANED,
        CLEAN_FIND,
        STORAGE_CRATE,
        DROP_ITEMS
    }

    static final String[] KIT_WORN = {"Leather gloves", "Leather boots"};
    static final String[] KIT_CARRIED = {"Rock pick", "Trowel", "Specimen brush"};
    static final int MAX_CRATE_ATTEMPTS = 3;
    private static final String STOPPED = "Museum Cleaner stopped: ";
    private static final String KIT_HINT = "Wear leather gloves and boots, carry a rock pick, trowel and specimen brush from the Tools rack, then start again.";
    private static final String KIT_REFUSED_TEXT = "full archaeology kit";
    private static final String UNCLEANED_FIND = "Uncleaned find";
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
    private static final String[] CLEANING_JUNK = {
            "Bones",
            "Big bones",
            "Bowl",
            "Pot",
            "Broken arrow",
            "Broken glass",
            "Iron dagger",
            "Iron arrowtips",
            "Iron bolts",
            "Iron knife",
            "Bronze limbs",
            "Uncut jade",
            "Uncut opal",
            "Tin ore",
            "Copper ore",
            "Iron ore",
            "Mithril ore",
            "Coal"
    };

    State currentState = State.TAKE_UNCLEANED;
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
                    sleepUntil(() -> !Rs2Inventory.isEmpty(), 3000);
                    startingItemIds = broughtItemIds(Rs2Inventory.items());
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

    static String kitProblem(Predicate<String> isWorn, Predicate<String> isCarried) {
        List<String> notWorn = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        boolean missingWorn = false;
        for (String item : KIT_WORN) {
            if (isWorn.test(item)) continue;
            if (isCarried.test(item)) {
                notWorn.add(item);
            } else {
                missing.add(item);
                missingWorn = true;
            }
        }
        for (String item : KIT_CARRIED) {
            if (!isCarried.test(item)) missing.add(item);
        }
        if (missing.isEmpty() && notWorn.isEmpty()) return null;
        if (missing.isEmpty()) {
            return STOPPED + "you are not wearing " + joinList(notWorn) + ". Equip " + itOrThem(notWorn) + " and start again.";
        }
        if (notWorn.isEmpty() && !missingWorn) {
            return STOPPED + "missing " + joinList(missing) + ". Take " + itOrThem(missing) + " from the Tools rack and start again.";
        }
        String notWearing = notWorn.isEmpty() ? "" : " You are not wearing " + joinList(notWorn) + ".";
        return STOPPED + "you are missing " + joinList(missing) + "." + notWearing + " " + KIT_HINT;
    }

    static String kitRefusedReason() {
        return STOPPED + "the game needs a full archaeology kit to clean finds. " + KIT_HINT;
    }

    static String crateFailedReason(List<String> finds) {
        return STOPPED + "could not add your finds (" + joinList(finds) + ") to the Storage crate. Add them yourself with Add finds on the crate, then start again.";
    }

    static String fullInventoryReason(Stream<Rs2ItemModel> items) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        int[] lampCount = {0};
        items.filter(item -> item.getName() != null && !nameIn(item.getName(), KIT_CARRIED) && !nameIn(item.getName(), KIT_WORN))
                .forEach(item -> {
                    int quantity = Math.max(1, item.getQuantity());
                    if (ANTIQUE_LAMP.equalsIgnoreCase(item.getName())) {
                        lampCount[0] += quantity;
                    } else {
                        counts.merge(item.getName(), quantity, Integer::sum);
                    }
                });
        List<String> others = counts.entrySet().stream()
                .map(entry -> entry.getValue() > 1 ? entry.getKey() + " x" + entry.getValue() : entry.getKey())
                .collect(Collectors.toList());
        if (lampCount[0] > 0) {
            String rest = others.isEmpty() ? "" : " Other items taking space: " + joinList(others) + ".";
            return STOPPED + "your inventory is full of Antique lamps (" + lampCount[0] + "). Rub or bank them, then start again." + rest;
        }
        return STOPPED + "your inventory has no free slots for Uncleaned finds. Items taking space: " + joinList(others) + ". Bank some of them (keep your rock pick, trowel and specimen brush) and start again.";
    }

    static String joinList(List<String> items) {
        if (items.size() <= 1) return String.join("", items);
        return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.get(items.size() - 1);
    }

    private static String itOrThem(List<String> items) {
        return items.size() == 1 ? "it" : "them";
    }

    private static boolean nameIn(String name, String[] names) {
        if (name == null) return false;
        for (String candidate : names) {
            if (name.equalsIgnoreCase(candidate)) return true;
        }
        return false;
    }

    static boolean isMuseumItem(String name) {
        return UNCLEANED_FIND.equalsIgnoreCase(name) || nameIn(name, RARE_ITEMS) || nameIn(name, CLEANING_JUNK);
    }

    static Set<Integer> broughtItemIds(Stream<Rs2ItemModel> items) {
        return items.filter(item -> !isMuseumItem(item.getName())).map(Rs2ItemModel::getId).collect(Collectors.toSet());
    }

    static boolean keepsItem(int id, String name, Set<Integer> startingItemIds) {
        if (startingItemIds != null && startingItemIds.contains(id)) return true;
        return ANTIQUE_LAMP.equalsIgnoreCase(name) || nameIn(name, KIT_CARRIED) || nameIn(name, KIT_WORN);
    }

    private boolean hasFullKit() {
        String problem = kitProblem(name -> Rs2Equipment.isWearing(name, true), name -> Rs2Inventory.contains(name));
        if (problem == null) return true;
        stopWithReason(problem);
        return false;
    }

    void takeUncleanedFinds() {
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

    void cleanFinds() {
        if (!hasFullKit()) return;
        if (!Rs2Inventory.contains(UNCLEANED_FIND)) {
            currentState = State.STORAGE_CRATE;
            return;
        }
        kitRefused = false;
        if (Microbot.getRs2TileObjectCache().query().interact(ObjectID.SPECIMEN_TABLE_24556, "Clean")) {
            sleepUntil(() -> kitRefused || !Rs2Inventory.contains(UNCLEANED_FIND), 30000);
            if (kitRefused) {
                stopWithReason(kitRefusedReason());
                return;
            }
            if (!Rs2Inventory.contains(UNCLEANED_FIND)) {
                currentState = State.STORAGE_CRATE;
            }
        }
    }

    private boolean hasRareItems() {
        return Rs2Inventory.contains(RARE_ITEMS);
    }

    void storeFindsInCrate() {
        if (!hasRareItems()) {
            crateAttempts = 0;
            currentState = State.DROP_ITEMS;
            return;
        }
        if (crateAttempts >= MAX_CRATE_ATTEMPTS) {
            List<String> finds = Rs2Inventory.items().map(Rs2ItemModel::getName).filter(name -> nameIn(name, RARE_ITEMS)).distinct().collect(Collectors.toList());
            stopWithReason(crateFailedReason(finds));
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

    void dropUnwantedItems() {
        if (!Rs2Inventory.dropAllExcept(item -> keepsItem(item.getId(), item.getName(), startingItemIds))) return;
        sleepUntil(() -> !Rs2Inventory.isFull(), 1800);
        if (Rs2Inventory.isFull()) {
            stopWithReason(fullInventoryReason(Rs2Inventory.items()));
            return;
        }
        currentState = State.TAKE_UNCLEANED;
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
