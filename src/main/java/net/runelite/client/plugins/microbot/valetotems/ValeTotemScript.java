package net.runelite.client.plugins.microbot.valetotems;

import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.valetotems.enums.GameObjectId;
import net.runelite.client.plugins.microbot.valetotems.enums.GameState;
import net.runelite.client.plugins.microbot.valetotems.enums.TotemLocation;
import net.runelite.client.plugins.microbot.valetotems.enums.TotemLocation.RouteType;
import net.runelite.client.plugins.microbot.valetotems.handlers.*;
import net.runelite.client.plugins.microbot.valetotems.models.GameSession;
import net.runelite.client.plugins.microbot.valetotems.models.TotemProgress;
import net.runelite.client.plugins.microbot.valetotems.utils.CoordinateUtils;
import net.runelite.client.plugins.microbot.valetotems.utils.InventoryUtils;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;

import java.util.concurrent.TimeUnit;

import org.apache.commons.lang3.RandomUtils;

public class ValeTotemScript extends Script {

    private ValeTotemConfig config;
    private GameSession gameSession;
    private boolean isRunning = false;
    private long lastStateLogTime = 0;
    private ValeTotemConfig.LogType checkedLogType;
    private ValeTotemConfig.BowType checkedBowType;

    public boolean run(ValeTotemConfig config) {
        this.config = config;
        checkedLogType = null;
        checkedBowType = null;
        Microbot.enableAutoRunOn = false;
        
        // Initialize configuration for all handlers and utilities
        InventoryUtils.setConfig(config);
        FletchingHandler.setConfig(config);
        BankingHandler.setConfig(config);
        
        // Initialize game session
        gameSession = new GameSession();
        isRunning = true;
        
        String logType = config.logType().getDisplayName();
        String bowType = config.bowType().getDisplayName();
        System.out.println("Vale Totems bot started!");
        System.out.println("Configuration: Using " + logType + " to make " + bowType + "s");
        
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;
                if (!isRunning) return;
                if (CoordinateUtils.getPlayerLocation() == null) return;
                if (!fletchingLevelFits(config.logType(), config.bowType())) return;

                // Main bot logic
                executeMainLoop();

                long endTime = System.currentTimeMillis();
                
                // Update status every few iterations
                if ((endTime / 1000) % 10 == 0) { // Every 10 seconds
                    updateStatus();
                }

            } catch (Exception ex) {
                System.err.println("Error in main loop: " + ex.getMessage());
                gameSession.addError(ex.getMessage());
                ex.printStackTrace();
            }
        }, 0, 100, TimeUnit.MILLISECONDS);
        return true;
    }

    boolean fletchingLevelFits(ValeTotemConfig.LogType logType, ValeTotemConfig.BowType bowType) {
        if (logType == checkedLogType && bowType == checkedBowType) {
            return true;
        }
        return checkFletchingLevel(fletchingLevel(), logType, bowType);
    }

    int fletchingLevel() {
        return Rs2Player.getRealSkillLevel(Skill.FLETCHING);
    }

    boolean checkFletchingLevel(int fletchingLevel, ValeTotemConfig.LogType logType, ValeTotemConfig.BowType bowType) {
        if (fletchingLevel <= 0) {
            return false;
        }
        String reason = fletchingLevelStopReason(fletchingLevel, logType, bowType);
        if (reason != null) {
            stopWithReason(reason);
            return false;
        }
        checkedLogType = logType;
        checkedBowType = bowType;
        return true;
    }

    static String fletchingLevelStopReason(int fletchingLevel, ValeTotemConfig.LogType logType, ValeTotemConfig.BowType bowType) {
        int required = logType.getRequiredLevel(bowType);
        if (fletchingLevel >= required) {
            return null;
        }
        String bow = logType.getDisplayName().replace(" Logs", "") + " " + bowType.getDisplayName().toLowerCase();
        boolean shortbowFits = bowType != ValeTotemConfig.BowType.SHORTBOW
                && fletchingLevel >= logType.getRequiredLevel(ValeTotemConfig.BowType.SHORTBOW);
        ValeTotemConfig.LogType lowerLog = highestLogFor(fletchingLevel, bowType);
        ValeTotemConfig.LogType lowerShortbowLog = highestLogFor(fletchingLevel, ValeTotemConfig.BowType.SHORTBOW);
        String fix;
        if (shortbowFits && lowerLog != null) {
            fix = "Set Bow Type to Shortbow or pick " + logChoice(lowerLog) + " as Log Type";
        } else if (shortbowFits) {
            fix = "Set Bow Type to Shortbow";
        } else if (lowerLog != null) {
            fix = "Pick " + logChoice(lowerLog) + " as Log Type";
        } else if (lowerShortbowLog != null) {
            fix = "Set Bow Type to Shortbow and pick " + logChoice(lowerShortbowLog) + " as Log Type";
        } else {
            fix = "Train Fletching to " + required;
        }
        return "Vale Totems stopped: " + bow + "s need Fletching " + required + ", you have " + fletchingLevel + ". "
                + fix + ", then start again.";
    }

    private static ValeTotemConfig.LogType highestLogFor(int fletchingLevel, ValeTotemConfig.BowType bowType) {
        ValeTotemConfig.LogType highest = null;
        for (ValeTotemConfig.LogType log : ValeTotemConfig.LogType.values()) {
            if (fletchingLevel >= log.getRequiredLevel(bowType)) {
                highest = log;
            }
        }
        return highest;
    }

    private static String logChoice(ValeTotemConfig.LogType logType) {
        return logType.ordinal() > 0 ? logType.getDisplayName() + " or lower" : logType.getDisplayName();
    }

    void stopWithReason(String reason) {
        Microbot.log(reason);
        Microbot.showMessage(reason);
        shutdown();
    }

    /**
     * Main bot execution logic - state machine approach
     */
    private void executeMainLoop() {
        GameState currentState = gameSession.getCurrentState();
        long now = System.currentTimeMillis();
        if (now - lastStateLogTime > 5000) {
            lastStateLogTime = now;
            Microbot.log("[ValeTotem] State: " + currentState.name() + " | Player: " + net.runelite.client.plugins.microbot.valetotems.utils.CoordinateUtils.getPlayerLocation());
        }

        switch (currentState) {
            case IDLE:
                handleIdleState();
                break;
            case BANKING:
                handleBankingState();
                break;
            case NAVIGATING_TO_TOTEM:
                handleNavigationState();
                break;
            case BUILDING_TOTEM:
                handleBuildingState();
                break;
            case IDENTIFYING_ANIMALS:
                handleIdentifyingState();
                break;
            case CARVING_TOTEM:
                handleCarvingState();
                break;
            case FLETCHING:
                handleFletchingState();
                break;
            case DECORATING_TOTEM:
                handleDecoratingState();
                break;
            case COLLECTING_REWARDS:
                handleRewardCollectionState();
                break;
            case RETURNING_TO_BANK:
                handleReturningToBankState();
                break;
            case ERROR:
                handleErrorState();
                break;
            case STOPPING:
                handleStoppingState();
                break;
            case COMPLETED:
                handleCompletedState();
                break;
        }
    }

    /**
     * Handle idle state - always go to banking
     */
    private void handleIdleState() {
        System.out.println("Idle state - going to bank for restocking");
        gameSession.setState(GameState.BANKING);
    }

    /**
     * Handle banking operations
     */
    private void handleBankingState() {
        Microbot.log("[ValeTotem] handleBankingState: starting unified banking cycle");
        boolean bankingSuccess = BankingHandler.performUnifiedBankingCycle(gameSession);
        Microbot.log("[ValeTotem] handleBankingState: result=" + bankingSuccess);

        if (bankingSuccess) {
            gameSession.startNewRound();
            gameSession.setState(GameState.NAVIGATING_TO_TOTEM);
            
            // Set current totem to first totem of the detected route
            TotemLocation.RouteType currentRouteType = gameSession.getCurrentRouteType();
            gameSession.setCurrentTotem(TotemLocation.getFirst(currentRouteType));

            // Calculate reward collection frequency
            RewardHandler.COLLECTION_FREQUENCY = Math.max(1, config.collectOfferingsFrequency() - 2 + RandomUtils.nextInt(1, 4));
            Microbot.log("Reward collection frequency set to: " + RewardHandler.COLLECTION_FREQUENCY);
            
            // Log the route being used
            Microbot.log("Using " + currentRouteType.getDescription() + " with " + currentRouteType.getMaxTotems() + " totems");
        } else {
            gameSession.addError("Banking failed");
        }
    }

    /**
     * Handle navigation to totem locations
     */
    private void handleNavigationState() {
        TotemLocation currentTotem = gameSession.getCurrentTotem();
        if (currentTotem == null) {
            gameSession.addError("No current totem set");
            return;
        }

        // Check if navigation is complete
        if (NavigationHandler.navigateToTotem(currentTotem, gameSession)) {
            gameSession.setState(GameState.BUILDING_TOTEM);
            gameSession.setNavigationInProgress(false);
            FletchingHandler.stopFletchingWhileWalking(); // Stop fletching when we arrive
        }
    }

    /**
     * Handle totem building
     */
    private void handleBuildingState() {
        TotemLocation currentTotem = gameSession.getCurrentTotem();
        TotemProgress progress = gameSession.getCurrentTotemProgress();

        // Sync progress with the actual in-game totem state first.
        GameObjectId currentState = TotemHandler.checkTotemState(currentTotem);
        System.out.println("Initial totem state at " + currentTotem.getDescription() + ": " + (currentState != null ? currentState.name() : "UNKNOWN"));

        if (currentState == GameObjectId.EMPTY_TOTEM) {
            if (!progress.isBaseBuilt()) {
                System.out.println("Detected existing totem base. Updating progress.");
                progress.setBaseBuilt(true);
            }
        }
        
        if (TotemHandler.buildTotemBase(currentTotem, progress)) {
            gameSession.setState(GameState.IDENTIFYING_ANIMALS);
        } else {
            gameSession.addError("Failed to build totem base");
        }
    }

    /**
     * Handle spirit animal identification
     */
    private void handleIdentifyingState() {
        TotemLocation currentTotem = gameSession.getCurrentTotem();
        TotemProgress progress = gameSession.getCurrentTotemProgress();
        
        if (TotemHandler.identifySpiritAnimals(currentTotem, progress)) {
            gameSession.setState(GameState.CARVING_TOTEM);
        } else {
            gameSession.addError("Failed to identify spirit animals");
        }
    }

    /**
     * Handle animal carving
     */
    private void handleCarvingState() {
        TotemLocation currentTotem = gameSession.getCurrentTotem();
        TotemProgress progress = gameSession.getCurrentTotemProgress();
        
        if (TotemHandler.carveAnimalsIntoTotem(currentTotem, progress)) {
            gameSession.setState(GameState.FLETCHING);
        } else {
            gameSession.addError("Failed to carve animals");
        }
    }

    /**
     * Handle fletching operations
     */
    private void handleFletchingState() {
        TotemProgress progress = gameSession.getCurrentTotemProgress();
        
        // Check if we need to fletch more bows
        if (!progress.areEnoughBowsFletched()) {
            if (FletchingHandler.fletchBowsForOneTotem(gameSession)) {
                Microbot.log("Fletched bows");
            } else {
                gameSession.addError("Failed to fletch bows");
                return;
            }
        }
        
        gameSession.setState(GameState.DECORATING_TOTEM);
    }

    /**
     * Handle totem decoration
     */
    private void handleDecoratingState() {
        TotemLocation currentTotem = gameSession.getCurrentTotem();
        TotemProgress progress = gameSession.getCurrentTotemProgress();
        
        if (TotemHandler.decorateTotem(currentTotem, progress)) {
            gameSession.setState(GameState.COLLECTING_REWARDS);
        } else {
            gameSession.addError("Failed to decorate totem");
        }
    }

    /**
     * Handle reward collection
     */
    private void handleRewardCollectionState() {
        System.out.println("Collecting rewards");
        TotemLocation currentTotem = gameSession.getCurrentTotem();
        TotemProgress progress = gameSession.getCurrentTotemProgress();
        
        // Try to collect offerings
        if (RewardHandler.collectOfferings(currentTotem, progress, gameSession)) {
            gameSession.incrementOfferingsCollected();
        }
        
        // Move to next totem or return to bank
        if (currentTotem.isLast()) {
            gameSession.setNavigationInProgress(false); // Reset navigation tracking
            gameSession.setState(GameState.RETURNING_TO_BANK);
        } else {
            gameSession.setNavigationInProgress(false); // Reset navigation tracking
            gameSession.moveToNextTotem();
            gameSession.setState(GameState.NAVIGATING_TO_TOTEM);
        }
    }

    /**
     * Handle returning to bank after completing all totems
     */
    private void handleReturningToBankState() {
        // Initialize bank return navigation (only on first attempt)
        if (!gameSession.isNavigationInProgress()) {
            gameSession.setNavigationInProgress(true);
        }

        // Check if navigation to bank is complete
        if (NavigationHandler.navigateToBank()) {
            gameSession.setNavigationInProgress(false);
            gameSession.completeRound();
            
            // Check if we should continue or stop
            if (InventoryUtils.shouldReturnToBank()) {
                gameSession.setState(GameState.BANKING);
            } else {
                gameSession.setState(GameState.COMPLETED);
            }
        }
    }

    /**
     * Handle error states
     */
    private void handleErrorState() {
        Microbot.log("[ValeTotem] ERROR state. Errors so far: " + gameSession.getErrorMessages().size() + ". Attempting recovery...");

        FletchingHandler.emergencyStopFletching();
        NavigationHandler.emergencyReturnToBank();

        //Reset all totem progress
        gameSession.resetTotemProgressForAllLocations();
        
        // Reset to banking state to try recovery
        gameSession.setState(GameState.BANKING);
        
        // If too many errors, stop the bot
        if (gameSession.getErrorMessages().size() > 10) {
            System.err.println("Too many errors. Stopping bot.");
            shutdown();
        }
    }

    /**
     * Handle stopping state - gracefully shutdown on critical errors
     */
    private void handleStoppingState() {
        System.out.println("Critical error detected - initiating graceful shutdown...");
        
        try {
            // Close bank if open
            if (Rs2Bank.isOpen()) {
                System.out.println("Closing bank before shutdown...");
                Rs2Bank.closeBank();
                sleep(1000); // Wait for bank to close
            }
            
            // Stop any fletching operations
            FletchingHandler.emergencyStopFletching();

        } catch (Exception e) {
            System.err.println("Error during graceful shutdown: " + e.getMessage());
        } finally {
            // Ensure bot stops regardless of errors
            isRunning = false;
            if (gameSession != null) {
                gameSession.setActive(false);
            }
            shutdown();
        }
    }

    /**
     * Handle completed state
     */
    private void handleCompletedState() {
        RouteType currentRoute = gameSession.getCurrentRouteType();
        System.out.println("Round completed using " + currentRoute.getDescription() + "! Starting new round...");
        gameSession.resetTotemProgressForAllLocations();
        gameSession.setState(GameState.IDLE);
    }

    /**
     * Update status display
     */
    private void updateStatus() {
        RouteType currentRoute = gameSession.getCurrentRouteType();
        System.out.println("=== Vale Totems Bot Status ===");
        System.out.println("Route: " + currentRoute.getDescription() + " (" + currentRoute.getMaxTotems() + " totems)");
        System.out.println("Log Basket: " + (InventoryUtils.hasLogBasket() ? "Present" : "Not Present"));
        System.out.println(gameSession.toString());
        System.out.println(InventoryUtils.getInventorySummary());
        System.out.println(FletchingHandler.getFletchingStatus());
        System.out.println(NavigationHandler.getNavigationStatus());
        System.out.println(RewardHandler.getRewardStatistics(gameSession));
        System.out.println("==============================");
    }

    @Override
    public void shutdown() {
        System.out.println("Vale Totems bot shutting down...");
        
        // Clean up
        if (gameSession != null) {
            gameSession.setActive(false);
        }
        
        FletchingHandler.emergencyStopFletching();
        isRunning = false;
        
        super.shutdown();
        Microbot.log("Vale Totems bot stopped.");
    }

    /**
     * Get the current game session for external access
     * @return current game session
     */
    public GameSession getGameSession() {
        return gameSession;
    }

    /**
     * Check if the bot is currently running
     * @return true if running
     */
    public boolean isRunning() {
        return isRunning && gameSession != null && gameSession.isActive();
    }
}