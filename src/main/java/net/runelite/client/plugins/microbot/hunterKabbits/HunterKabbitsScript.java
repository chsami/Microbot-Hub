package net.runelite.client.plugins.microbot.hunterKabbits;

import lombok.Getter;
import net.runelite.api.NPC;
import net.runelite.api.Skill;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.antiban.enums.Activity;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Enum representing the current bot state.
 */
enum State {
    CATCHING, RETRIEVING, DROPPING
}

/**
 * Automated script for falconry Kebbit hunting in Old School RuneScape.
 * Manages catching, retrieving falcon, and inventory logic.
 */
public class HunterKabbitsScript extends Script {

    // Falcon NPC IDs - use Set for multiple falcon types
    private static final int GYR_FALCON_NPC_ID = 1342;
    private static final Set<Integer> VALID_FALCON_NPC_IDS = Set.of(1342, 1343, 1344, 1345, 1346);
    static final String INVENTORY_FULL_MESSAGE = "Kebbits stopped: the inventory is full and has no kebbit fur, raw kebbit or bones to drop. "
            + "Free some inventory space, or enable Drop Raw Kebbit if you are keeping the meat.";

    public static int KebbitCaught = 0;
    public boolean hasDied;

    @Getter
    private State currentState = State.CATCHING;
    private boolean droppingInProgress = false;

    /**
     * Main method to start the script with given config and plugin context.
     */
    public void run(HunterKebbitsConfig config, HunterKebbitsPlugin plugin) {
        Rs2Antiban.resetAntibanSettings();
        applyAntiBanSettings();
        Rs2Antiban.setActivity(Activity.GENERAL_HUNTER);

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn() || !this.isRunning()) return;
                if (droppingInProgress) return;

                if (isHintArrowNpcActive() && currentState != State.RETRIEVING) {
                    currentState = State.RETRIEVING;
                    return;
                }

                if (currentState == State.CATCHING && !isFalconWithPlayer()) {
                    return;
                }

                switch (currentState) {
                    case DROPPING:
                        handleDroppingState(config);
                        break;
                    case RETRIEVING:
                        handleRetrievingState(config);
                        break;
                    case CATCHING:
                    default:
                        if (Rs2Inventory.isFull() || Rs2Inventory.emptySlotCount() <= 1) {
                            currentState = State.DROPPING;
                        } else {
                            handleCatchingState(config);
                        }
                        break;
                }
            } catch (Exception e) {
                e.printStackTrace();
                Microbot.status = "Error: " + e.getClass().getSimpleName() + " - " + e.getMessage();
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
    }

    /**
     * Handles dropping or burying items when inventory is full.
     */
    private void handleDroppingState(HunterKebbitsConfig config) {
        int[] dropItemIds = getDropItemIds(getKebbit(config), config.dropRawKebbit());

        if (!Rs2Inventory.contains(dropItemIds) && !Rs2Inventory.contains(ItemID.BONES)) {
            Microbot.log(INVENTORY_FULL_MESSAGE);
            Microbot.showMessage(INVENTORY_FULL_MESSAGE);
            Microbot.stopPlugin(HunterKebbitsPlugin.class);
            return;
        }

        while (Rs2Inventory.contains(dropItemIds) || Rs2Inventory.contains(ItemID.BONES)) {
            if (!isRunning()) break;

            for (int itemId : dropItemIds) {
                if (Rs2Inventory.contains(itemId)) Rs2Inventory.drop(itemId);
            }

            if (Rs2Inventory.contains(ItemID.BONES)) {
                if (config.buryBones()) {
                    Rs2Inventory.interact(ItemID.BONES, "Bury");
                } else {
                    Rs2Inventory.drop(ItemID.BONES);
                }
                sleep(300, 600);
            }
        }
        currentState = State.CATCHING;
    }

    /**
     * Handles retrieving the falcon from the NPC after a catch attempt.
     */
    private void handleRetrievingState(HunterKebbitsConfig config) {
        NPC hintNpc = Microbot.getClient().getHintArrowNpc();

        if (hintNpc != null && VALID_FALCON_NPC_IDS.contains(hintNpc.getId())) {
            Rs2NpcModel model = Microbot.getRs2NpcCache().query()
                    .where(n -> n.getNpc() == hintNpc)
                    .nearest();
            boolean retrieved = false;
            for (int i = 0; i < 5; i++) {
                if (!isRunning()) break;
                if (model == null) break;

                if (model.click("Retrieve")) {
                    retrieved = true;
                    break;
                }
                sleep(200, 300);
            }

            if (retrieved) {
                sleep(config.minSleepAfterCatch(), config.maxSleepAfterCatch());
                KebbitCaught++;
                currentState = State.CATCHING;
            }
        } else {
            boolean anyFalconStillActive = Microbot.getRs2NpcCache().query()
                    .where(npc -> VALID_FALCON_NPC_IDS.contains(npc.getId()))
                    .count() > 0;
            if (!anyFalconStillActive) {
                currentState = State.CATCHING;
            }
        }
    }

    /**
     * Handles interacting with a Kebbit NPC to attempt a catch.
     */
    private void handleCatchingState(HunterKebbitsConfig config) {
        String npcName = getKebbit(config).getNpcName();

        Rs2NpcModel kebbit = Microbot.getRs2NpcCache().query().withName(npcName).nearestOnClientThread();
        if (kebbit != null && kebbit.click("Catch")) {
            boolean falconActive = false;
            for (int i = 0; i < 10; i++) {
                if (!isRunning()) break;

                boolean found = Microbot.getRs2NpcCache().query()
                        .where(npc -> VALID_FALCON_NPC_IDS.contains(npc.getId()))
                        .count() > 0;
                if (found || isHintArrowNpcActive()) {
                    falconActive = true;
                    break;
                }
                sleep(200, 300);
            }

            if (falconActive) {
                currentState = State.RETRIEVING;
                return;
            }
        }
        sleep(config.MinSleepAfterHuntingKebbit(), config.MaxSleepAfterHuntingKebbit());
    }

    /**
     * Returns the proper Kebbit type for the player's level or config.
     */
    private KebbitHunting getKebbit(HunterKebbitsConfig config) {
        int level = Microbot.getClient().getRealSkillLevel(Skill.HUNTER);
        if (config.progressiveHunting()) {
            if (level >= 69) return KebbitHunting.DASHING;
            if (level >= 57) return KebbitHunting.DARK;
            return KebbitHunting.SPOTTED;
        }
        return config.kebbitType() != null ? config.kebbitType() : KebbitHunting.SPOTTED;
    }

    /**
     * Returns the item ID for the fur based on Kebbit type.
     */
    private static Integer getSupportedFurItemId(KebbitHunting kebbit) {
        switch (kebbit) {
            case SPOTTED:
                return ItemID.HUNTINGBEAST_SPEEDY_FUR;
            case DASHING:
                return ItemID.HUNTINGBEAST_SPEEDY2_FUR;
            case DARK:
                return ItemID.HUNTINGBEAST_SILENT_FUR;
            default:
                return null;
        }
    }

    private static Integer getRawKebbitItemId(KebbitHunting kebbit) {
        switch (kebbit) {
            case DASHING:
                return ItemID.HUNTINGBEAST_SPEEDY2_MEAT;
            case BARBTAILED:
                return ItemID.HUNTINGBEAST_BARBED_MEAT;
            default:
                return null;
        }
    }

    static int[] getDropItemIds(KebbitHunting kebbit, boolean dropRawKebbit) {
        Integer furItemId = getSupportedFurItemId(kebbit);
        Integer rawKebbitItemId = dropRawKebbit ? getRawKebbitItemId(kebbit) : null;
        return Stream.of(furItemId, rawKebbitItemId)
                .filter(Objects::nonNull)
                .mapToInt(Integer::intValue)
                .toArray();
    }

    /**
     * Checks if a hint arrow is currently pointing to an NPC.
     */
    private boolean isHintArrowNpcActive() {
        return Microbot.getClient().getHintArrowNpc() != null;
    }

    /**
     * Returns true if falcon is with player (not visible and no active hint arrow).
     */
    private boolean isFalconWithPlayer() {
        boolean falconVisible = Microbot.getRs2NpcCache().query()
                .where(npc -> VALID_FALCON_NPC_IDS.contains(npc.getId()))
                .count() > 0;
        return !falconVisible && !isHintArrowNpcActive();
    }

    /**
     * Sets up all antiban settings.
     */
    private void applyAntiBanSettings() {
        Rs2AntibanSettings.antibanEnabled = true;
        Rs2AntibanSettings.usePlayStyle = true;
        Rs2AntibanSettings.simulateFatigue = true;
        Rs2AntibanSettings.simulateAttentionSpan = true;
        Rs2AntibanSettings.behavioralVariability = true;
        Rs2AntibanSettings.nonLinearIntervals = true;
        Rs2AntibanSettings.naturalMouse = true;
        Rs2AntibanSettings.simulateMistakes = true;
        Rs2AntibanSettings.moveMouseOffScreen = true;
        Rs2AntibanSettings.contextualVariability = true;
        Rs2AntibanSettings.devDebug = false;
        Rs2AntibanSettings.playSchedule = true;
        Rs2AntibanSettings.actionCooldownChance = 0.1;
    }

    /**
     * Called on script shutdown, resets state and status.
     */
    @Override
    public void shutdown() {
        super.shutdown();
        KebbitCaught = 0;
        droppingInProgress = false;
        Microbot.status = "Script stopped.";
    }
}
