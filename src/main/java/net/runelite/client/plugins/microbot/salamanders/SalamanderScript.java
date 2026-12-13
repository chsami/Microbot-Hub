package net.runelite.client.plugins.microbot.salamanders;

import net.runelite.api.Skill;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.hunter.HunterTrap;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.antiban.enums.Activity;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import java.awt.event.KeyEvent;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

public class SalamanderScript extends Script {
    public static final int NET_TRAP = 34631;
    public static final int ROPE = 954;
    public static final int SMALL_FISHING_NET = 303;
    static final int MAX_FAILED_COMBINES = 3;
    static final String NO_NET_TRAPS_STOP_REASON = "Salamanders stopped: no net traps, and no rope with a small fishing net to combine, in your bank or inventory. "
            + "Bank net traps, or ropes and small fishing nets, then start again.";
    static final String COMBINE_FAILED_STOP_REASON = "Salamanders stopped: could not combine your rope and small fishing net into a net trap. "
            + "Make the net traps by hand, then start again.";
    static final double FAILED_TRAP_GIVE_UP_TIME = 0.5;
    private static final int[] FAILED_TRAP_RESET_IDS = {
            ObjectID.HUNTING_SAPLING_NET_RESET_SWAMP,
            ObjectID.HUNTING_SAPLING_NET_RESET_ORANGE,
            ObjectID.HUNTING_SAPLING_NET_RESET_RED,
            ObjectID.HUNTING_SAPLING_NET_RESET_BLACK,
            ObjectID.HUNTING_SAPLING_NET_RESET_MOUNTAIN,
            ObjectID.HUNTING_SAPLING_UP_RESET_SWAMP,
            ObjectID.HUNTING_SAPLING_UP_RESET_ORANGE,
            ObjectID.HUNTING_SAPLING_UP_RESET_RED,
            ObjectID.HUNTING_SAPLING_UP_RESET_BLACK,
            ObjectID.HUNTING_SAPLING_UP_RESET_MOUNTAIN
    };
    public static int SalamandersCaught = 0;
    public boolean hasDied = false;
    private int failedCombines = 0;

    public boolean run(SalamanderConfig config, SalamanderPlugin plugin) {
        Rs2Antiban.resetAntibanSettings();
        applyAntiBanSettings();
        Rs2Antiban.setActivity(Activity.GENERAL_HUNTER);
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!super.run()) return;
                if (!Microbot.isLoggedIn()) return;
                if (!this.isRunning()) return;

                if (canCombineNetTrap(Rs2Inventory.count(ROPE), Rs2Inventory.count(SMALL_FISHING_NET))) {
                    combineNetTrap();
                    return;
                }

                // Check if we have enough supplies
                if (config.salamanderHunting().getName().equals("Black salamander") && hasDied) {
                    Microbot.log("We died - Restocking supplies");
                    handleBanking(config);
                } else if (needsRestock(Rs2Inventory.count(NET_TRAP), plugin.getActiveTrapCount())) {
                    Microbot.log("Not enough supplies, need net traps");
                    handleBanking(config);
                    return;
                }


                // Get selected salamander type from config
                SalamanderHunting salamanderType = getSalamander(config);
                if (salamanderType == null) {
                    return;
                }

                // Walk to area if not nearby
                if (!isNearSalamanderArea(salamanderType)) {
                    Microbot.log("Walking to " + salamanderType.getName() + " hunting area");
                    Rs2Walker.walkTo(salamanderType.getHuntingPoint());
                    return;
                }

                // Count existing traps from plugin's trap map
                int activeTrapCount = plugin.getActiveTrapCount();
                int maxTraps = getMaxTrapsForHunterLevel(config);

                // Tend to active traps
                boolean handledTrap = handleExistingTraps(plugin, config);
                if (handledTrap) return;

                // Set new traps if we have space and supplies
                if (activeTrapCount < maxTraps && !IsNetTrapOnTheGround()) {
                    setNewTrap(salamanderType, config);
                }

            } catch (Exception ex) {
                System.out.println("Salamander Script Error: " + ex.getMessage());
                ex.printStackTrace();
            }
        }, 0, 1000, TimeUnit.MILLISECONDS);
        return true;
    }

    private SalamanderHunting getSalamander(SalamanderConfig config) {
        if (config.progressiveHunting()) {
            return getBestSalamander();
        }

        return config.salamanderHunting();
    }

    private SalamanderHunting getBestSalamander() {
        var skillLevel = Microbot.getClient().getRealSkillLevel(Skill.HUNTER);
        if (skillLevel > 78) {
            return SalamanderHunting.TECU;
        } else if (skillLevel > 66) {
            return SalamanderHunting.BLACK;
        } else if (skillLevel > 58) {
            return SalamanderHunting.RED;
        } else if (skillLevel > 46) {
            return SalamanderHunting.ORANGE;
        } else if (skillLevel > 28) {
            return SalamanderHunting.GREEN;
        }
        Microbot.log("Not high enough hunter level for any salamander");
        shutdown();
        return null;
    }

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

    private void handleBanking(SalamanderConfig config) {
        Rs2Bank.walkToBank();
        if (!Rs2Bank.openBank()) return;
        if (!Rs2Bank.hasItem(NET_TRAP) && Rs2Inventory.count(NET_TRAP) < 1) {
            int ropes = Rs2Inventory.count(ROPE);
            int nets = Rs2Inventory.count(SMALL_FISHING_NET);
            int pairs = netTrapPairs(config.withdrawNumber(), ropes + Rs2Bank.count(ROPE), nets + Rs2Bank.count(SMALL_FISHING_NET));
            if (pairs < 1) {
                Rs2Bank.closeBank();
                Microbot.log(NO_NET_TRAPS_STOP_REASON);
                Microbot.showMessage(NO_NET_TRAPS_STOP_REASON);
                shutdown();
                return;
            }
            if (ropes < pairs) Rs2Bank.withdrawX(ROPE, pairs - ropes);
            if (nets < pairs) Rs2Bank.withdrawX(SMALL_FISHING_NET, pairs - nets);
            Rs2Bank.closeBank();
            hasDied = false;
            return;
        }
        Rs2Bank.withdrawX(NET_TRAP, config.withdrawNumber());
        Rs2Bank.closeBank();
        hasDied = false;
    }

    static int netTrapPairs(int wanted, int ropes, int nets) {
        return Math.max(0, Math.min(wanted, Math.min(ropes, nets)));
    }

    static boolean canCombineNetTrap(int ropes, int nets) {
        return ropes > 0 && nets > 0;
    }

    private void combineNetTrap() {
        int ropes = Rs2Inventory.count(ROPE);
        if (Rs2Inventory.combine(ROPE, SMALL_FISHING_NET)) {
            sleepUntil(() -> Rs2Inventory.count(ROPE) < ropes || Rs2Widget.isProductionWidgetOpen(), 3000);
            if (Rs2Widget.isProductionWidgetOpen()) {
                Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
                sleepUntil(() -> Rs2Inventory.count(ROPE) < ropes, 3000);
            }
        }
        failedCombines = Rs2Inventory.count(ROPE) < ropes ? 0 : failedCombines + 1;
        if (failedCombines >= MAX_FAILED_COMBINES) {
            Microbot.log(COMBINE_FAILED_STOP_REASON);
            Microbot.showMessage(COMBINE_FAILED_STOP_REASON);
            shutdown();
        }
    }

    private boolean isNearSalamanderArea(SalamanderHunting salamanderType) {
        // Check if within ~20 tiles of the hunting point
        WorldPoint currentLocation = Rs2Player.getWorldLocation();
        return currentLocation.distanceTo(salamanderType.getHuntingPoint()) <= 20;
    }

    public int getMaxTrapsForHunterLevel(SalamanderConfig config) {
        int hunterLevel = Microbot.getClient().getRealSkillLevel(Skill.HUNTER);
        int base = 0;
        // In the wilderness we get +1 trap
        if (config.salamanderHunting() != null && config.salamanderHunting().getName().equals("Black salamander")) {
            base = 1;
        }
        if (hunterLevel >= 80) return 5 + base;
        if (hunterLevel >= 60) return 4 + base;
        if (hunterLevel >= 40) return 3 + base;
        if (hunterLevel >= 20) return 2 + base;
        return 1;
    }

    private boolean handleExistingTraps(SalamanderPlugin plugin, SalamanderConfig config) {
        if (Rs2Player.isAnimating() || Rs2Player.isMoving()) return false;
        if (!handleTraps(plugin, this::findTrapObject)) return false;
        sleep(config.minSleepAfterCatch(), config.maxSleepAfterCatch());
        return true;
    }

    boolean handleTraps(SalamanderPlugin plugin, Function<Map.Entry<WorldPoint, HunterTrap>, Rs2TileObjectModel> finder) {
        for (Map.Entry<WorldPoint, HunterTrap> entry : resetOrder(plugin.getTraps())) {
            boolean failed = entry.getValue().getState() == HunterTrap.State.EMPTY;
            Rs2TileObjectModel gameObject = finder.apply(entry);
            if (gameObject == null) {
                if (failed && entry.getValue().getTrapTimeRelative() >= FAILED_TRAP_GIVE_UP_TIME && plugin.abandonTrap(entry.getKey())) {
                    Microbot.log("Could not reset the failed net trap at this spot, it no longer counts toward your traps");
                }
                continue;
            }
            gameObject.click("Reset");
            if (!failed) {
                SalamandersCaught++;
            }
            return true;
        }
        return false;
    }

    private Rs2TileObjectModel findTrapObject(Map.Entry<WorldPoint, HunterTrap> entry) {
        WorldPoint location = entry.getKey();
        if (entry.getValue().getState() == HunterTrap.State.EMPTY) {
            return Microbot.getRs2TileObjectCache().query().within(location, 1).withIds(FAILED_TRAP_RESET_IDS).withAction("Reset").nearest(location, 1);
        }
        return Microbot.getRs2TileObjectCache().query().within(location, 0).first();
    }

    static List<Map.Entry<WorldPoint, HunterTrap>> resetOrder(Map<WorldPoint, HunterTrap> traps) {
        return traps.entrySet().stream()
                .filter(entry -> needsReset(entry.getValue().getState()))
                .sorted(Comparator.comparing((Map.Entry<WorldPoint, HunterTrap> entry) -> entry.getValue().getState() != HunterTrap.State.FULL)
                        .thenComparing(entry -> -entry.getValue().getTrapTimeRelative()))
                .collect(Collectors.toList());
    }

    static boolean needsRestock(int netTrapsInInventory, int activeTrapCount) {
        return netTrapsInInventory < 1 && activeTrapCount == 0;
    }

    static boolean needsReset(HunterTrap.State state) {
        return state == HunterTrap.State.FULL || state == HunterTrap.State.EMPTY;
    }

    private void setNewTrap(SalamanderHunting salamanderType, SalamanderConfig config) {
        if (Microbot.getRs2TileObjectCache().query().withId(salamanderType.getTreeId()).count() > 0) {
            Microbot.getRs2TileObjectCache().query().interact(salamanderType.getTreeId(), "Set-trap");
            sleep(config.minSleepAfterLay(), config.maxSleepAfterLay());
        }
    }

    public boolean IsNetTrapOnTheGround() {
        return Microbot.getRs2TileItemCache().query().withId(NET_TRAP).within(7).count() > 0;
    }

    @Override
    public void shutdown() {
        super.shutdown();
        SalamandersCaught = 0;
    }
}
