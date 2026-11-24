package net.runelite.client.plugins.microbot.wildernessagility;

import java.text.NumberFormat;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.coords.WorldArea;
import net.runelite.client.plugins.microbot.*;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.*;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.player.Rs2Pvp;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.globval.WidgetIndices;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import static net.runelite.api.Skill.AGILITY;
import lombok.Getter;

/**
 * Wilderness Agility Script for RuneLite
 */
public final class WildernessAgilityScript extends Script {
    public static final String VERSION = "1.6.0";

    // --- Constants ---
    private static final int ACTION_DELAY = 3000;
    private static final int XP_TIMEOUT = 8000;
    private static final int DISPENSER_ID = 53224;
    static final String DISPENSER_ACTION = "Tag";
    private static final int TICKET_ITEM_ID = 29460;
    
    // Regex patterns for dispenser chat messages
    private static final Pattern WILDY_DISPENSER_REGEX = Pattern.compile(
        "You have been awarded <[A-Za-z0-9=\\/]+>([\\d]+) x ([ a-zA-Z(4)]+)<[A-Za-z0-9=\\/]+> and <[A-Za-z0-9=\\/]+>([\\d]+) x ([ a-zA-Z]+)<[A-Za-z0-9=\\/]+> from the Agility dispenser\\."
    );
    
    private static final Pattern WILDY_DISPENSER_EXTRA_REGEX = Pattern.compile(
        "You have been awarded <[A-Za-z0-9=\\/]+>([\\d]+) x ([ a-zA-Z(4)]+)<[A-Za-z0-9=\\/]+> and <[A-Za-z0-9=\\/]+>([\\d]+) x ([ a-zA-Z(4)]+)<[A-Za-z0-9=\\/]+>, and an extra <[A-Za-z0-9=\\/]+>([ a-zA-Z(4)]+)<[A-Za-z0-9=\\/]+> from the Agility dispenser\\."
    );
    private static final int FOOD_PRIMARY = 24592; //anglerfish
    private static final int FOOD_SECONDARY = 24595; //karambwan
    private static final int FOOD_TERTIARY = 24589; //manta ray
    private static final int FOOD_DROP = 24598;  //blighted super restore
    private static final int KNIFE_ID = 946;
    private static final int TELEPORT_ID = 24963;
    private static final int COINS_ID = 995;
    private static final int LOOTING_BAG_CLOSED_ID = 11941;
    private static final int LOOTING_BAG_OPEN_ID = 22586;
    private static final int UNDERGROUND_OBJECT_ID = 53225;
    private static final WorldPoint START_POINT = new WorldPoint(3004, 3936, 0);
    private static final WorldPoint DISPENSER_POINT = new WorldPoint(3004, 3936, 0);

    // --- Config & Plugin ---
    private WildernessAgilityConfig config;
    @Inject
    private WildernessAgilityPlugin plugin;

    // --- Obstacle Models ---
    private final List<WildernessAgilityObstacleModel> obstacles = List.of(
        new WildernessAgilityObstacleModel(23137, false),
        new WildernessAgilityObstacleModel(23132, true),
        new WildernessAgilityObstacleModel(23556, false),
        new WildernessAgilityObstacleModel(23542, true),
        new WildernessAgilityObstacleModel(23640, false)
    );

    // --- Dispenser Tracking ---
    private int dispenserLoots = 0;
    private boolean waitingForDispenserLoot = false;
    private int dispenserLootAttempts = 0;
    private int dispenserTicketsBefore = 0;
    private long dispenserPreValue = 0;
    private Rs2TileObjectModel cachedDispenserObj = null;
    private long lastObjectCheck = 0;
    
    // --- Rock Climbing Pose Detection ---
    private boolean waitingForRockClimbCompletion = false;

    // --- Lap & XP Tracking ---
    public int lapCount = 0;
    private int logStartXp = 0;
    private int pipeStartXp = 0;
    private int ropeStartXp = 0;
    private int stonesStartXp = 0;
    private long previousLapTime = 0;
    private long fastestLapTime = Long.MAX_VALUE;
    private long lastLapTimestamp = 0;
    private long startTime = 0;

    // --- State & Progress ---
    private enum ObstacleState {
        INIT,
        START,
        PIPE,
        ROPE,
        STONES,
        LOG,
        ROCKS,
        DISPENSER,
        CONFIG_CHECKS,
        WORLD_HOP_1,
        WORLD_HOP_2,
        WALK_TO_LEVER,
        INTERACT_LEVER,
        BANKING,
        POST_BANK_CONFIG,
        WALK_TO_COURSE,
        SWAP_BACK,
        PIT_RECOVERY,
        EMERGENCY_ESCAPE
    }
    private ObstacleState currentState = ObstacleState.START;
    private ObstacleState pitRecoveryTarget = null;
    private boolean isWaitingForPipe = false;
    private boolean isWaitingForRope = false;
    private boolean isWaitingForStones = false;
    private boolean isWaitingForLog = false;
    private boolean pipeJustCompleted = false;
    private boolean ropeRecoveryWalked = false;
    private boolean forceBankNextLoot = false;
    private boolean forceStartAtCourse = false;
    private int originalWorld = -1;
    private int bankWorld1 = -1;
    private int bankWorld2 = -1;
    private long lastLadderInteractTime = 0;
    private long cachedInventoryValue = 0;
    private long lastObstacleInteractTime = 0;
    private WorldPoint lastObstaclePosition = null;
    @Getter
    private volatile long lastFcJoinMessageTime = 0;
    private long pipeInteractionStartTime = 0;
    
    // World hopping retry tracking
    private int worldHopRetryCount = 0;
    private long worldHopRetryStartTime = 0;
    private static final int MAX_WORLD_HOP_RETRIES = 3;
    private static final long WORLD_HOP_RETRY_TIMEOUT = 30000; // 30 seconds
    
    // Web walking timeout tracking
    private long webWalkStartTime = 0;
    private static final long WEB_WALK_TIMEOUT = 60000; // 60 seconds
    
    // Phoenix Escape tracking
    private boolean phoenixEscapeTriggered = false;
    private long phoenixEscapeStartTime = 0;
    private static final long PHOENIX_ESCAPE_TIMEOUT = 120000; // 2 minutes
    private static final int PHOENIX_NECKLACE_ID = 11090;
    private static final Set<Integer> FOOD_SUPPLY_IDS = Set.of(FOOD_PRIMARY, FOOD_SECONDARY, FOOD_TERTIARY, FOOD_DROP);
    private String escapeStopReason = null;
    private boolean startCheckDone = false;
    private boolean escapeTimedOut = false;
    private boolean diedDuringRun = false;

    // Emergency Escape tracking
    private boolean emergencyEscapeTriggered = false;
    private long emergencyEscapeStartTime = 0;
    private static final long EMERGENCY_ESCAPE_TIMEOUT = 180000; // 3 minutes
    private boolean hasEquippedPhoenixNecklace = false;
    private boolean hasClimbedRocks = false;
    private boolean hasOpenedGate = false;
    private long escapeStep2StartTime = 0;
    private static final long ESCAPE_STEP_TIMEOUT = 10000; // 10 seconds per step
    
    // Escape route constants (from Netoxic's script)
    private static final WorldPoint GATE_AREA = new WorldPoint(2998, 3931, 0);
    private static final int GATE_OBJECT_ID = 23552;
    private static final int ROCKS_OBJECT_ID = 23640;
    private static final WorldPoint SOUTH_WEST_CORNER = new WorldPoint(2991, 3936, 0);
    private static final WorldPoint NORTH_EAST_CORNER = new WorldPoint(3001, 3945, 0);
    private static final int ROCK_AREA_WIDTH = (NORTH_EAST_CORNER.getX() - SOUTH_WEST_CORNER.getX()) + 1;
    private static final int ROCK_AREA_HEIGHT = (NORTH_EAST_CORNER.getY() - SOUTH_WEST_CORNER.getY()) + 1;
    private static final WorldArea COURSE_AREA = new WorldArea(new WorldPoint(2989, 3931, 0), 23, 36);
    
    // Location tracking for stuck detection
    private WorldPoint lastPlayerLocation = null;
    private long lastLocationChangeTime = 0;
    private static final long LOCATION_STUCK_TIMEOUT = 8000; // 8 seconds
    private ObstacleState lastStateBeforeStuck = null;
    
    // Looting bag tracking
    private boolean needsLootingBagActivation = false;

    private int bankingAttempts = 0;
    private static final int MAX_BANKING_ATTEMPTS = 3;

    // Drop location tracking for random mode
    private boolean shouldDropAfterDispenser = false;
    
    // Death tracking
    private boolean deathDetected = false;
    
    // Looting bag value tracking
    private long lootingBagValue = 0;
    private WildernessAgilityItems wildyItems;
    private boolean waitingForLootingBagSync = false;
    private boolean hasCheckedLootingBagOnStartup = false; // Only check once per script run
    private static final int LOOTING_BAG_CONTAINER_ID = 516; // Container ID for looting bag interface

    // --- Position-Based Timeout & Retry System ---
    private WorldPoint lastTrackedPosition = null;
    private long positionLastChangedTime = 0;
    private long lastPositionCheckTime = 0;
    private int currentStateRetryAttempts = 0;
    private boolean isInRetryMode = false;
    private static final long POSITION_CHECK_INTERVAL = 1000; // Check position every 1 second
    private static final int MAX_RETRY_ATTEMPTS = 1; // Only retry once before moving to next state

    /**
     * Starts the Wilderness Agility script.
     * @param config The script configuration
     * @return true if started successfully
     */
    public boolean run(WildernessAgilityConfig config) {
        this.config = config;
        forceStartAtCourse = false; // Always reset on run
        startCheckDone = false;
        escapeTimedOut = false;
        diedDuringRun = false;

        // Initialize wilderness agility items for looting bag value tracking
        wildyItems = new WildernessAgilityItems(Microbot.getItemManager());
        
        if (config.debugMode()) {
            currentState = ObstacleState.valueOf(config.debugStartState().name());
            Microbot.log("[DEBUG MODE] Starting in state: " + currentState);
            
            // Initialize emergency escape variables if starting in EMERGENCY_ESCAPE state
            if (currentState == ObstacleState.EMERGENCY_ESCAPE) {
                emergencyEscapeTriggered = true;
                emergencyEscapeStartTime = System.currentTimeMillis();
                hasEquippedPhoenixNecklace = false;
                hasClimbedRocks = false;
                hasOpenedGate = false;
                escapeStep2StartTime = 0;
                Microbot.log("[DEBUG MODE] Emergency escape variables initialized");
            }
        } else {
            currentState = ObstacleState.START;
        }
        startTime = System.currentTimeMillis();
        Microbot.log("[WildernessAgilityScript] startup called");
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) {
                    if (escapeTimedOut) {
                        stopAfterEscapeTimeout();
                    }
                    return;
                }

                // Check for death via health percentage or chat message detection
                if (Rs2Player.getHealthPercentage() <= 0 || deathDetected) {
                    if (deathDetected) {
                        Microbot.log("[WildernessAgility] Death detected - triggering death handler");
                    }
                    handlePlayerDeath();
                    deathDetected = false; // Reset flag
                    return;
                }
                
        // Rock climbing pose detection - wait for pose animation 737 to finish
        if (waitingForRockClimbCompletion) {
            int currentPoseAnimation = Rs2Player.getPoseAnimation();
            if (currentPoseAnimation != 737) {
                waitingForRockClimbCompletion = false;

                // Now interact with dispenser
                Rs2TileObjectModel dispenser = cachedDispenserObj;
                if (dispenser != null) {
                    dispenserTicketsBefore = Rs2Inventory.itemQuantity(TICKET_ITEM_ID);
                    dispenserPreValue = getInventoryValue();
                    dispenserLootAttempts = 1;
                    waitingForDispenserLoot = true;
                    dispenser.click(DISPENSER_ACTION);
                }
            }
        }
                
                // Pitfall detection logic - using game object detection only
                if (isInUndergroundPit()) {
                    if (isWaitingForRope) {
                        pitRecoveryTarget = ObstacleState.ROPE;
                        isWaitingForRope = false;
                    } else if (currentState.ordinal() <= ObstacleState.ROPE.ordinal()) {
                        pitRecoveryTarget = ObstacleState.ROPE;
                    } else if (isWaitingForLog) {
                        pitRecoveryTarget = ObstacleState.LOG;
                        isWaitingForLog = false;
                    } else if (currentState == ObstacleState.LOG) {
                        pitRecoveryTarget = ObstacleState.LOG;
                    }
                    currentState = ObstacleState.PIT_RECOVERY;
                }
                if (System.currentTimeMillis() - lastObjectCheck > 1000) {
                    cachedDispenserObj = getDispenserObj();
                    lastObjectCheck = System.currentTimeMillis();
                }
                
                // Check for Phoenix Escape trigger - Phoenix necklace missing
                if (config.phoenixEscape() && !emergencyEscapeTriggered) {
                    if (!startCheckDone && !itemContainersLoaded()) {
                        return;
                    }
                    if (!hasPhoenixNecklace()) {
                        if (!startCheckDone) {
                            stopWithReason("Stopped: Phoenix Escape is on but you have no Phoenix necklace. Wear or carry one, or turn off 'Phoenix Escape'.");
                            return;
                        }
                        if (isOutsideWilderness()) {
                            stopWithReason(diedDuringRun
                                ? "Stopped instead of running back: you died and lost your Phoenix necklace, and 'Phoenix Escape' needs one. Get a new Phoenix necklace before you start again."
                                : "Stopped: your Phoenix necklace is gone and you are not in the Wilderness, so the script stopped where you are. Wear or carry a new Phoenix necklace before you start again.");
                            return;
                        }
                        Microbot.log("[WildernessAgility] Phoenix necklace missing - triggering escape!");
                        triggerPhoenixEscape("Stopped at Mage Bank: your Phoenix necklace is gone, so the emergency escape logged you out. Wear or carry a new Phoenix necklace before you start again.");
                    }
                }
                startCheckDone = true;

                // Check for health percentage emergency escape
                if (config.leaveAtHealthPercent() > 0 && !emergencyEscapeTriggered) {
                    if (Rs2Player.getHealthPercentage() <= config.leaveAtHealthPercent()) {
                        int healthPercent = (int) Rs2Player.getHealthPercentage();
                        if (isOutsideWilderness()) {
                            stopWithReason("Stopped: your health (" + healthPercent + "%) is at or below 'Leave at Health %' (" + config.leaveAtHealthPercent() + "%) and you are not in the Wilderness, so the script stopped where you are. Heal up and restock food, then start the script again.");
                            return;
                        }
                        Microbot.log("[WildernessAgility] Health dropped to " + healthPercent + "% - triggering emergency escape!");
                        triggerPhoenixEscape("Stopped at Mage Bank: your health dropped to " + healthPercent + "%, so the emergency escape logged you out. Heal up and restock food, then start the script again.");
                    }
                }
                
                // Handle Emergency Escape if triggered
                if (emergencyEscapeTriggered) {
                    handleEmergencyEscape();
                    return; // Skip normal state handling during escape
                }
                
                // Location tracking for stuck detection
                handleLocationTracking();
                
                // Position-based timeout and retry system
                handlePositionTimeoutLogic();
                
                switch (currentState) {
                    case INIT: 
                        // DISABLED: Looting bag check corrupts inventory action data
                        // checkLootingBagOnStartup(); // Sync initial looting bag value if present
                        currentState = ObstacleState.PIPE; 
                        break;
                    case START: handleStart(); break;
                    case PIPE: handlePipe(); break;
                    case ROPE: handleRope(); break;
                    case STONES: pipeJustCompleted = false; handleStones(); break;
                    case LOG: handleLog(); break;
                    case ROCKS: handleRocks(); break;
                    case DISPENSER: handleDispenser(); break;
                    case CONFIG_CHECKS: handleConfigChecks(); break;
                    case WORLD_HOP_1: handleWorldHop1(); break;
                    case WORLD_HOP_2: handleWorldHop2(); break;
                    case WALK_TO_LEVER: handleWalkToLever(); break;
                    case INTERACT_LEVER: handleInteractLever(); break;
                    case BANKING: handleBanking(); break;
                    case POST_BANK_CONFIG: handlePostBankConfig(); break;
                    case WALK_TO_COURSE: handleWalkToCourse(); break;
                    case SWAP_BACK: handleSwapBack(); break;
                    case PIT_RECOVERY: recoverFromPit(); break;
                    case EMERGENCY_ESCAPE: handleEmergencyEscape(); break;
                }
                if (lastObstacleInteractTime > 0 && lastObstaclePosition != null && System.currentTimeMillis() - lastObstacleInteractTime > 2000) {
                    WorldPoint currentPos = Rs2Player.getWorldLocation();
                    if (currentPos != null && currentPos.equals(lastObstaclePosition)) {
                        switch (currentState) {
                            case ROPE: isWaitingForRope = false; break;
                            case LOG: isWaitingForLog = false; break;
                            case STONES: isWaitingForStones = false; break;
                            case PIPE: if (!pipeJustCompleted) { isWaitingForPipe = false; } break;
                        }
                        lastObstacleInteractTime = 0;
                        lastObstaclePosition = null;
                    }
                }
            } catch (Exception ex) {
                Microbot.logStackTrace(this.getClass().getSimpleName(), ex);
            }
        }, 0, 100, TimeUnit.MILLISECONDS);
        return true;
    }

    /**
     * Shuts down the script and resets state.
     */
    @Override
    public void shutdown() {
        if (mainScheduledFuture != null && !mainScheduledFuture.isCancelled()) {
            mainScheduledFuture.cancel(true);
        }
        lapCount = 0;
        dispenserLoots = 0;
        startTime = 0;
        currentState = ObstacleState.START;
        pitRecoveryTarget = null;
        isWaitingForPipe = false;
        isWaitingForRope = false;
        isWaitingForStones = false;
        isWaitingForLog = false;
        dispenserLootAttempts = 0;
        ropeRecoveryWalked = false;
        pipeJustCompleted = false;
        // Reset position tracking variables
        lastTrackedPosition = null;
        positionLastChangedTime = 0;
        lastPositionCheckTime = 0;
        currentStateRetryAttempts = 0;
        isInRetryMode = false;
        
        // Reset world hopping variables
        worldHopRetryCount = 0;
        worldHopRetryStartTime = 0;
        
        // Reset web walking variables
        webWalkStartTime = 0;
        
        // Reset Phoenix Escape variables
        phoenixEscapeTriggered = false;
        phoenixEscapeStartTime = 0;
        
        // Reset Emergency Escape variables
        emergencyEscapeTriggered = false;
        emergencyEscapeStartTime = 0;
        hasEquippedPhoenixNecklace = false;
        hasClimbedRocks = false;
        hasOpenedGate = false;
        escapeStep2StartTime = 0;
        escapeStopReason = null;
        startCheckDone = false;
        escapeTimedOut = false;
        diedDuringRun = false;

        // Reset location tracking variables
        lastPlayerLocation = null;
        lastLocationChangeTime = 0;
        lastStateBeforeStuck = null;
        
        // Reset looting bag variables
        needsLootingBagActivation = false;
        bankingAttempts = 0;

        // Reset drop location variables
        shouldDropAfterDispenser = false;
        
        // Reset death tracking variables
        deathDetected = false;
        
        // Reset looting bag value tracking
        lootingBagValue = 0;
        hasCheckedLootingBagOnStartup = false;
        
        Microbot.log("[WildernessAgilityScript] shutdown called");
        super.shutdown();
    }

    private void info(String msg) {
        // Only log dispenser value
        Microbot.log(msg);
        System.out.println(msg);
    }

    public boolean runeliteClientPluginsMicrobotWildernessagilityWildernessAgilityScript_run(WildernessAgilityConfig config) {
        return run(config);
    }

    private void handlePlayerDeath() {
        if (!config.runBack()) {
            if (config.logoutAfterDeath()) {
                sleep(12000);
                attemptLogoutUntilLoggedOut();
            }
            Microbot.stopPlugin(plugin);
            return;
        }
        diedDuringRun = true;
        emergencyEscapeTriggered = false;
        sleep(10000);
        Rs2Bank.walkToBank();
        bankingAttempts = 0;
        currentState = ObstacleState.BANKING;
    }

    private boolean waitForInventoryChanges(int timeoutMs) {
        List<Rs2ItemModel> before = Rs2Inventory.items().collect(Collectors.toList());
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs && isRunning()) {
            List<Rs2ItemModel> after = Rs2Inventory.items().collect(Collectors.toList());
            if (after.size() != before.size()) return true;
            sleep(50);
        }
        return false;
    }

    public long getInventoryValue() {
        long mainInventoryValue = Rs2Inventory.items().filter(Objects::nonNull).mapToLong(Rs2ItemModel::getPrice).sum();
        
        // Now we track looting bag value via chat messages - much more accurate!
        return mainInventoryValue + lootingBagValue;
    }
    
    /**
     * Gets just the looting bag value
     */
    public long getLootingBagValue() {
        return lootingBagValue;
    }
    
    /**
     * Gets the total value including looting bag contents (tracked via chat messages)
     * @deprecated Use getInventoryValue() instead - it now includes looting bag value
     */
    @Deprecated
    public long getTotalValueWithLootingBag() {
        return getInventoryValue();
    }
    

    public String getRunningTime() {
        long elapsed = System.currentTimeMillis() - startTime;
        long seconds = (elapsed / 1000) % 60;
        long minutes = (elapsed / (1000 * 60)) % 60;
        long hours = (elapsed / (1000 * 60 * 60));
        return String.format("%02d:%02d:%02d", hours, minutes, seconds);
    }

    public void setPlugin(WildernessAgilityPlugin plugin) {
        this.plugin = plugin;
    }

    private Rs2TileObjectModel getDispenserObj() {
        return Microbot.getRs2TileObjectCache().query().withId(DISPENSER_ID).nearest();
    }
    private Rs2TileObjectModel getObstacleObj(int index) {
        return Microbot.getRs2TileObjectCache().query().withId(obstacles.get(index).getObjectId()).nearest();
    }
    private boolean isInUndergroundPit() {
        return Microbot.getRs2TileObjectCache().query().withId(UNDERGROUND_OBJECT_ID).nearest() != null;
    }
    void recoverFromPit() {
        // First check if we're still in the pit using game object detection
        if (isInUndergroundPit()) {
            // Immediately refresh ladder object before attempting to interact
            List<Rs2TileObjectModel> ladders = Microbot.getRs2TileObjectCache().query().withId(17385).toList();
            Rs2TileObjectModel ladderObj = ladders.isEmpty() ? null : ladders.get(0);
            long now = System.currentTimeMillis();
            if (ladderObj != null && Rs2Player.getWorldLocation().distanceTo(ladderObj.getWorldLocation()) <= 50) {
                // Only attempt to interact with the ladder every 2 seconds
                if (now - lastLadderInteractTime > 2000) {
                    // Refresh ladder object again just before interaction
                    List<Rs2TileObjectModel> laddersNow = Microbot.getRs2TileObjectCache().query().withId(17385).toList();
                    if (!laddersNow.isEmpty()) {
                        ladderObj = laddersNow.get(0);
                    }
                    if (ladderObj.click("Climb-up")) {
                        lastLadderInteractTime = now;
                    }
                }
            }
            return; // Return here to let the next tick handle the state transition
        }

        // If we're here, we've successfully climbed out of the pit
        if (pitRecoveryTarget != null) {
            switch (pitRecoveryTarget) {
                case ROPE:
                    // Fast walk back to rope, but only once
                    WorldPoint ropePoint = new WorldPoint(3005, 3953, 0);
                    if (!ropeRecoveryWalked) {
                        Rs2Walker.walkFastCanvas(ropePoint);
                        ropeRecoveryWalked = true;
                    }
                    if (Rs2Player.getWorldLocation().distanceTo(ropePoint) > 1) {
                        // Not close enough yet? wait for main loop to walk
                        return;
                    }
                    sleep(300, 600);

                    // Now interact with rope
                    Rs2TileObjectModel rope = getObstacleObj(1);
                    if (rope != null && !Rs2Player.isMoving()) {
                        isWaitingForRope = false;
                        ropeStartXp = Microbot.getClient().getSkillExperience(AGILITY);
                        boolean interacted = rope.click();
                        if (interacted) {
                            isWaitingForRope = true;
                        }
                    }
                    break;

                case LOG:
                    // Wide range detection for log, just like ladder detection
                    Rs2TileObjectModel log = Microbot.getRs2TileObjectCache().query()
                            .withId(obstacles.get(3).getObjectId()).nearest();
                    if (log != null) {
                        isWaitingForLog = false;
                        boolean interacted = log.click();
                        if (interacted) {
                            isWaitingForLog = true;
                            sleep(300, 600);
                        }
                    }
                    break;

                default:
                    break;
            }

            currentState = pitRecoveryTarget;
            pitRecoveryTarget = null;
            ropeRecoveryWalked = false; // Reset after recovery
        } else {
            // This should never happen now that we properly set pitRecoveryTarget
            WorldPoint ropeStart = new WorldPoint(3005, 3953, 0);
            Rs2Walker.walkFastCanvas(ropeStart);
            sleepUntil(() -> !Rs2Player.isMoving(), 5000);
            currentState = ObstacleState.ROPE;
            isWaitingForRope = false;
            ropeRecoveryWalked = false; // Reset if no recovery target
        }
    }
    private void handlePipe() {
        if (isWaitingForPipe) {
            // Use XP drop to confirm pipe completion
            if (waitForXpChange(pipeStartXp, getXpTimeout())) {
                isWaitingForPipe = false;
                pipeJustCompleted = false; // Clear after XP drop
                currentState = ObstacleState.ROPE;
                return;
            }
            // Fail fast: if no animation/movement after failTimeoutMs, abort and retry
            if (hasTimedOutSince(pipeInteractionStartTime, config.failTimeoutMs()) && !Rs2Player.isAnimating() && !Rs2Player.isMoving()) {
                isWaitingForPipe = false;
                pipeJustCompleted = false;
                return;
            }
            return;
        }
        WorldPoint loc = Rs2Player.getWorldLocation();
        if (!Rs2Player.isAnimating() && !Rs2Player.isMoving()) {
            // Player must be within 4 tiles of (3004, 3937, 0) to interact with the pipe at (3004, 3938, 0)
            WorldPoint pipeTile = new WorldPoint(3004, 3938, 0);
            WorldPoint pipeFrontTile = new WorldPoint(3004, 3937, 0);
            int distanceToPipeFront = loc.distanceTo(pipeFrontTile);
            if (distanceToPipeFront > 4) {
                if (!isAt(pipeFrontTile, 4)) {
                    Rs2Walker.walkTo(pipeFrontTile, 2);
                }
                return;
            }
            // Find the pipe object at the exact tile (3004, 3938, 0)
            Rs2TileObjectModel pipe = Microbot.getRs2TileObjectCache().query()
                    .withId(obstacles.get(0).getObjectId())
                    .where(o -> o.getWorldLocation().equals(pipeTile))
                    .nearest();
            if (pipe == null) {
                return;
            }
            boolean interacted = pipe.click();
            if (interacted) {
                isWaitingForPipe = true;
                pipeJustCompleted = true; // Set immediately after interaction
                pipeStartXp = Microbot.getClient().getSkillExperience(AGILITY);
                pipeInteractionStartTime = System.currentTimeMillis();
            }
        }
    }
    private void handleRope() {
        pipeJustCompleted = false;
        WorldPoint loc = Rs2Player.getWorldLocation();
        if (isWaitingForRope) {
            // Check for pitfall while waiting using game object detection
            if (isInUndergroundPit()) {
                if (pitRecoveryTarget != ObstacleState.ROPE) {
                    pitRecoveryTarget = ObstacleState.ROPE;
                    currentState = ObstacleState.PIT_RECOVERY;
                }
                isWaitingForRope = false;
                return;
            }
            // Check for XP gain (completion) - but don't wait for XP orb, use immediate detection
            if (Microbot.getClient().getSkillExperience(AGILITY) > ropeStartXp) {
                isWaitingForRope = false;
                currentState = ObstacleState.STONES;
                return;
            }
            // Fail fast: if no animation/movement after failTimeoutMs, abort and retry
            if (hasTimedOutSince(lastObstacleInteractTime, config.failTimeoutMs()) && !Rs2Player.isAnimating() && !Rs2Player.isMoving()) {
                isWaitingForRope = false;
                return;
            }
        }
        if (!Rs2Player.isAnimating() && !Rs2Player.isMoving() && !isWaitingForRope) {
            Rs2TileObjectModel rope = getObstacleObj(1);
            if (rope != null) {
                boolean interacted = rope.click();
                if (interacted) {
                    isWaitingForRope = true;
                    ropeStartXp = Microbot.getClient().getSkillExperience(AGILITY);
                    lastObstacleInteractTime = System.currentTimeMillis();
                    lastObstaclePosition = Rs2Player.getWorldLocation();
                }
            }
        } else {
            // Check for pit fall while moving/animating using game object detection
            if (isInUndergroundPit()) {
                isWaitingForRope = false;
                pitRecoveryTarget = ObstacleState.ROPE;
                currentState = ObstacleState.PIT_RECOVERY;
            }
        }
    }
    private void handleStones() {
        if (isWaitingForStones) {
            WorldPoint loc = Rs2Player.getWorldLocation();
            int currentXp = Microbot.getClient().getSkillExperience(AGILITY);
            boolean yPassed = loc != null && loc.getY() > 3961;
            boolean xPassed = loc != null && loc.getX() == 2996;
            boolean xpPassed = currentXp > stonesStartXp;
            if (yPassed) {
                isWaitingForStones = false;
                return;
            }
            if (xPassed) {
                isWaitingForStones = false;
                currentState = ObstacleState.LOG;
                return;
            }
            if (xpPassed) {
                isWaitingForStones = false;
                currentState = ObstacleState.LOG;
                return;
            }
            // Fail fast: only if not animating, not moving, and not making progress
            if (hasTimedOutSince(lastObstacleInteractTime, config.failTimeoutMs())
                && !Rs2Player.isAnimating()
                && !Rs2Player.isMoving()
                && !yPassed && !xPassed && !xpPassed) {
                isWaitingForStones = false;
                return;
            }
            return;
        }
        
        // Only attempt interaction if not already waiting and not animating/moving
        if (!Rs2Player.isAnimating() && !Rs2Player.isMoving() && !isWaitingForStones) {
            WorldPoint loc = Rs2Player.getWorldLocation();
            Rs2TileObjectModel stones = getObstacleObj(2);
            if (stones != null) {
                boolean interacted = stones.click();
                if (interacted) {
                    isWaitingForStones = true;
                    stonesStartXp = Microbot.getClient().getSkillExperience(AGILITY);
                    lastObstacleInteractTime = System.currentTimeMillis();
                    lastObstaclePosition = Rs2Player.getWorldLocation();
                }
            }
        }
    }
    private void handleLog() {
        if (isWaitingForLog) {
            WorldPoint loc = Rs2Player.getWorldLocation();
            boolean xCoordPassed = loc != null && loc.getX() == 2994;
            boolean xpPassed = Microbot.getClient().getSkillExperience(AGILITY) > logStartXp;
            if (xCoordPassed || xpPassed) {
                isWaitingForLog = false;
                currentState = ObstacleState.ROCKS;
                return;
            }
            if (isInUndergroundPit()) {
                if (pitRecoveryTarget != ObstacleState.LOG) {
                    pitRecoveryTarget = ObstacleState.LOG;
                    currentState = ObstacleState.PIT_RECOVERY;
                }
                return;
            }
            // Fail fast: if no animation/movement after failTimeoutMs, abort and retry
            if (hasTimedOutSince(lastObstacleInteractTime, config.failTimeoutMs()) && !Rs2Player.isAnimating() && !Rs2Player.isMoving()) {
                isWaitingForLog = false;
                return;
            }
        }
        if (!Rs2Player.isAnimating() && !Rs2Player.isMoving()) {
            // Clear inventory before log obstacle if configured (not after dispenser)
            if (!shouldDropAfterDispenserNow()) {
                clearInventoryIfNeeded();
            }
            
            Rs2TileObjectModel log = getObstacleObj(3);
            if (log == null) {
                log = Microbot.getRs2TileObjectCache().query()
                        .withId(obstacles.get(3).getObjectId()).nearest();
            }
            if (log != null) {
                boolean interacted = log.click();
                if (interacted) {
                    isWaitingForLog = true;
                    logStartXp = Microbot.getClient().getSkillExperience(AGILITY);
                    lastObstacleInteractTime = System.currentTimeMillis();
                    lastObstaclePosition = Rs2Player.getWorldLocation();
                }
            }
        } else {
            // Check for pit fall while moving/animating using game object detection
            if (isInUndergroundPit()) {
                isWaitingForLog = false;
                pitRecoveryTarget = ObstacleState.LOG;  // Set recovery target for wide detection
                currentState = ObstacleState.PIT_RECOVERY;
            }
        }
    }
    void handleRocks() {
        WorldPoint loc = Rs2Player.getWorldLocation();
        if (loc != null && loc.getY() <= 3933) {
            // Get fresh dispenser object for immediate use
            Rs2TileObjectModel freshDispenser = getDispenserObj();
            cachedDispenserObj = freshDispenser;
            lastObjectCheck = System.currentTimeMillis();

            currentState = ObstacleState.DISPENSER;

            // Immediate interaction without waiting for next tick
            if (!Rs2Player.isAnimating() && freshDispenser != null) {
                dispenserTicketsBefore = Rs2Inventory.itemQuantity(TICKET_ITEM_ID);
                dispenserPreValue = getInventoryValue();
                dispenserLootAttempts = 1;
                waitingForDispenserLoot = true;
                freshDispenser.click(DISPENSER_ACTION);
            }
            return;
        }

        if (!Rs2Player.isAnimating() && !Rs2Player.isMoving()) {
            // Direct world point interaction - 50/50 chance between the two valid rocks
            WorldPoint rock1 = new WorldPoint(2995, 3936, 0); // Valid rock 1
            WorldPoint rock2 = new WorldPoint(2994, 3936, 0); // Valid rock 2
            
            WorldPoint targetRock = new Random().nextBoolean() ? rock1 : rock2;
            
            Rs2TileObjectModel targetRockObj = Microbot.getRs2TileObjectCache().query()
                    .where(o -> o.getWorldLocation().equals(targetRock)).nearest();
            if (targetRockObj != null && targetRockObj.click("Climb")) {
                // Monitor Y coordinate in real-time for immediate transition
                boolean transitioned = sleepUntil(() -> {
                    WorldPoint currentLoc = Rs2Player.getWorldLocation();
                    if (currentLoc != null && currentLoc.getY() <= 3934) {
                        return true;
                    }
                    return false;
                }, 5000); // 5 second timeout for coordinate monitoring
                
                if (transitioned) {
                    // Immediate transition to dispenser
                    Rs2TileObjectModel freshDispenser = getDispenserObj();
                    cachedDispenserObj = freshDispenser;
                    lastObjectCheck = System.currentTimeMillis();
                    currentState = ObstacleState.DISPENSER;
                    if (freshDispenser != null) {
                        dispenserTicketsBefore = Rs2Inventory.itemQuantity(TICKET_ITEM_ID);
                        dispenserPreValue = getInventoryValue();
                        dispenserLootAttempts = 1;
                        waitingForDispenserLoot = true;
                        
                        // Start monitoring rock climb pose animation
                        waitingForRockClimbCompletion = true;
                        // Don't interact with dispenser yet - wait for pose animation 737 to finish
                    }
                    return;
                } else {
                    // Fallback: use XP detection if coordinate monitoring fails
                    int startExp = Microbot.getClient().getSkillExperience(AGILITY);
                    if (waitForXpChange(startExp, 3000)) { // Shorter timeout for fallback
                        Microbot.log("[WildernessAgility] XP fallback successful, transitioning to dispenser");
                        Rs2TileObjectModel freshDispenser = getDispenserObj();
                        cachedDispenserObj = freshDispenser;
                        lastObjectCheck = System.currentTimeMillis();
                        currentState = ObstacleState.DISPENSER;
                        if (freshDispenser != null) {
                            dispenserTicketsBefore = Rs2Inventory.itemQuantity(TICKET_ITEM_ID);
                            dispenserPreValue = getInventoryValue();
                            dispenserLootAttempts = 1;
                            waitingForDispenserLoot = true;
                            
                            // Start monitoring rock climb pose animation
                            Microbot.log("[WildernessAgility] Starting rock climb pose animation monitoring...");
                            waitingForRockClimbCompletion = true;
                            // Don't interact with dispenser yet - wait for pose animation 737 to finish
                        }
                        return;
                    }
                }
            }
            // Fallback: if player Y < 3934, consider rocks completed
            loc = Rs2Player.getWorldLocation();
            if (loc != null && loc.getY() < 3934) {
                currentState = ObstacleState.DISPENSER;
            }
        }
    }
    void handleDispenser() {
        Rs2TileObjectModel dispenser = cachedDispenserObj;
        WorldPoint playerLoc = Rs2Player.getWorldLocation();
        if (dispenser == null || playerLoc == null) return;
        if (playerLoc.distanceTo(dispenser.getWorldLocation()) > 20) return;

        // Looting bag value is tracked via chat messages
        cachedInventoryValue = getInventoryValue();

        int currentTickets = Rs2Inventory.itemQuantity(TICKET_ITEM_ID);

        // If we're waiting for loot, check for ticket gain regardless of animation state
        if (waitingForDispenserLoot) {
            if (Rs2Inventory.itemQuantity(TICKET_ITEM_ID) > dispenserTicketsBefore) {
                long now = System.currentTimeMillis();
                if (lastLapTimestamp > 0) {
                    previousLapTime = now - lastLapTimestamp;
                    if (previousLapTime < fastestLapTime) {
                        fastestLapTime = previousLapTime;
                    }
                }
                lastLapTimestamp = now;
                dispenserLoots++;
                lapCount++;
                long dispenserValue = getInventoryValue() - dispenserPreValue;
                String formattedValue = NumberFormat.getIntegerInstance().format(dispenserValue);
                info("Dispenser Value: " + formattedValue);
                
                // Generate new random drop location for this lap (if in Random mode)
                generateRandomDropLocation();
                
                // Clear inventory after dispenser if configured
                if (shouldDropAfterDispenserNow()) {
                    clearInventoryIfNeeded();
                }
                
                currentState = ObstacleState.CONFIG_CHECKS;
                dispenserLootAttempts = 0;
                waitingForDispenserLoot = false;
            }
            return;
        }

        // If the player is already animating (interacting with the dispenser), do not interact again
        if (Rs2Player.isAnimating()) return;

        // Try to interact with the dispenser every tick until animation starts
        if (dispenserLootAttempts == 0) {
            dispenserPreValue = getInventoryValue();
            dispenserTicketsBefore = currentTickets;
            dispenser.click(DISPENSER_ACTION);
            waitingForDispenserLoot = true;
            dispenserLootAttempts = 1; // Only try once, now wait for loot
        } else if (dispenserLootAttempts == 1) {
            // If for some reason we didn't get loot after a while, allow retry or fallback
            // (Optional: add a timeout here if needed)
        }
    }
    private void handleConfigChecks() {
        Rs2TileObjectModel dispenser = cachedDispenserObj;
        if (dispenser == null) return;
        int ticketCount = Rs2Inventory.itemQuantity(TICKET_ITEM_ID);
        if (ticketCount >= config.useTicketsWhen()) {
            boolean didInteract = Rs2Inventory.interact(TICKET_ITEM_ID, "Use");
            if (didInteract) {
                didInteract = dispenser != null && dispenser.click("Use");
                if (didInteract) {
                    sleepUntil(() -> Rs2Inventory.itemQuantity(TICKET_ITEM_ID) < ticketCount, 2000);
                }
            }
        }
        // Force banking if config.bankAfterDispensers() > 0 and dispenserLoots >= threshold
        if (config.bankAfterDispensers() > 0 && dispenserLoots >= config.bankAfterDispensers()) {
            // Enable Player Monitor when starting banking process if configured
            if (config.enablePlayerMonitor()) {
                try {
                    Plugin playerMonitor = Microbot.getPluginManager().getPlugins().stream()
                            .filter(x -> x.getClass().getName().equals("net.runelite.client.plugins.microbot.playermonitor.PlayerMonitorPlugin"))
                            .findFirst()
                            .orElse(null);
                    if (playerMonitor != null) {
                        Microbot.startPlugin(playerMonitor);
                        Microbot.log("[WildernessAgility] Player Monitor enabled for banking safety");
                    } else {
                        Microbot.log("[WildernessAgility] Player Monitor plugin not found - continuing without it");
                    }
                } catch (Exception e) {
                    Microbot.log("[WildernessAgility] Failed to start Player Monitor: " + e.getMessage());
                }
            }
            if (config.enableWorldHop()) {
                setupWorldHop();
                currentState = ObstacleState.WORLD_HOP_1;
            } else {
                currentState = ObstacleState.WALK_TO_LEVER;
            }
            return;
        }
        // Force banking if config.bankNow() is enabled
        if (config.bankNow() || forceBankNextLoot) {
            forceBankNextLoot = false;
            // Enable Player Monitor when starting banking process if configured
            if (config.enablePlayerMonitor()) {
                try {
                    Plugin playerMonitor = Microbot.getPluginManager().getPlugins().stream()
                            .filter(x -> x.getClass().getName().equals("net.runelite.client.plugins.microbot.playermonitor.PlayerMonitorPlugin"))
                            .findFirst()
                            .orElse(null);
                    if (playerMonitor != null) {
                        Microbot.startPlugin(playerMonitor);
                        Microbot.log("[WildernessAgility] Player Monitor enabled for banking safety");
                    } else {
                        Microbot.log("[WildernessAgility] Player Monitor plugin not found - continuing without it");
                    }
                } catch (Exception e) {
                    Microbot.log("[WildernessAgility] Failed to start Player Monitor: " + e.getMessage());
                }
            }
            if (config.enableWorldHop()) {
                setupWorldHop();
                currentState = ObstacleState.WORLD_HOP_1;
            } else {
                currentState = ObstacleState.WALK_TO_LEVER;
            }
            return;
        }
        // Only check banking threshold here - use looting bag value
        if (lootingBagValue >= config.leaveAtValue()) {
            // Enable Player Monitor when starting banking process if configured
            if (config.enablePlayerMonitor()) {
                try {
                    Plugin playerMonitor = Microbot.getPluginManager().getPlugins().stream()
                            .filter(x -> x.getClass().getName().equals("net.runelite.client.plugins.microbot.playermonitor.PlayerMonitorPlugin"))
                            .findFirst()
                            .orElse(null);
                    if (playerMonitor != null) {
                        Microbot.startPlugin(playerMonitor);
                        Microbot.log("[WildernessAgility] Player Monitor enabled for banking safety");
                    } else {
                        Microbot.log("[WildernessAgility] Player Monitor plugin not found - continuing without it");
                    }
                } catch (Exception e) {
                    Microbot.log("[WildernessAgility] Failed to start Player Monitor: " + e.getMessage());
                }
            }
            if (config.enableWorldHop()) {
                setupWorldHop();
                currentState = ObstacleState.WORLD_HOP_1;
            } else {
                currentState = ObstacleState.WALK_TO_LEVER;
            }
            return;
        }
        currentState = ObstacleState.PIPE;
        dispenserLootAttempts = 0;
        // Immediately call handlePipe() if player is ready
        if (!Rs2Player.isAnimating() && !Rs2Player.isMoving()) {
            WorldPoint pipeFrontTile = new WorldPoint(3004, 3937, 0);
            WorldPoint loc = Rs2Player.getWorldLocation();
            if (loc != null && loc.distanceTo(pipeFrontTile) <= 4) {
                handlePipe();
            }
        }
    }
    private void handleStart() {
        // Check looting bag on startup if present
        // DISABLED: This corrupts inventory action data and causes Rs2Inventory.use() to crash
        // checkLootingBagOnStartup();
        
        Rs2TileObjectModel dispenserObj = getDispenserObj();
        WorldPoint playerLoc = Rs2Player.getWorldLocation();
        boolean nearDispenser = dispenserObj != null && playerLoc != null && playerLoc.distanceTo(dispenserObj.getWorldLocation()) <= 4;

        if (!(forceStartAtCourse || config.startAtCourse())) {
            if (!nearDispenser) {
                WorldPoint walkTarget = dispenserObj != null ? dispenserObj.getWorldLocation() : DISPENSER_POINT;
                if (!isAt(walkTarget, 4)) {
                    Rs2Walker.walkTo(walkTarget, 2);
                    sleep(1000);
                    return;
                }
            }
            int coinCount = Rs2Inventory.itemQuantity(COINS_ID);
            if (coinCount < 150000) {
                Microbot.log("[WildernessAgility] Not enough coins to deposit into dispenser (" + coinCount + " < 150000) - going to bank");
                
                // Enable Player Monitor when starting banking process if configured
                if (config.enablePlayerMonitor()) {
                    try {
                        Plugin playerMonitor = Microbot.getPluginManager().getPlugins().stream()
                                .filter(x -> x.getClass().getName().equals("net.runelite.client.plugins.microbot.playermonitor.PlayerMonitorPlugin"))
                                .findFirst()
                                .orElse(null);
                        if (playerMonitor != null) {
                            Microbot.startPlugin(playerMonitor);
                            Microbot.log("[WildernessAgility] Player Monitor enabled for banking safety");
                        } else {
                            Microbot.log("[WildernessAgility] Player Monitor plugin not found - continuing without it");
                        }
                    } catch (Exception e) {
                        Microbot.log("[WildernessAgility] Failed to start Player Monitor: " + e.getMessage());
                    }
                }
                currentState = ObstacleState.BANKING;
                return;
            }
            if (dispenserObj != null) {
                Microbot.log("[WildernessAgility] Attempting to deposit " + coinCount + " coins into dispenser");
                Rs2Inventory.use(COINS_ID);
                sleep(400);
                dispenserObj.click("Use");
                sleep(getActionDelay());
                sleepUntil(() -> Rs2Inventory.itemQuantity(COINS_ID) < coinCount, getXpTimeout());
            } else {
                Microbot.log("[WildernessAgility] Dispenser object not found!");
            }
            currentState = ObstacleState.PIPE;
            return;
        } else {
            if (!nearDispenser) {
                WorldPoint walkTarget = dispenserObj != null ? dispenserObj.getWorldLocation() : DISPENSER_POINT;
                if (!isAt(walkTarget, 4)) {
                    Rs2Walker.walkTo(walkTarget, 2);
                    return;
                }
            }
            sleep(300, 600);
            currentState = ObstacleState.PIPE;
        }
    }

    /**
     * Tracks player location and detects if stuck for 8 seconds
     */
    private void handleLocationTracking() {
        // Skip location tracking for states that don't need it (like banking)
        if (shouldSkipPositionTracking()) {
            return;
        }
        
        WorldPoint currentLocation = Rs2Player.getWorldLocation();
        long currentTime = System.currentTimeMillis();
        
        if (currentLocation == null) {
            return;
        }
        
        // Initialize tracking if needed
        if (lastPlayerLocation == null) {
            lastPlayerLocation = currentLocation;
            lastLocationChangeTime = currentTime;
            return;
        }
        
        // Check if location has changed
        if (!currentLocation.equals(lastPlayerLocation)) {
            lastPlayerLocation = currentLocation;
            lastLocationChangeTime = currentTime;
            lastStateBeforeStuck = null; // Reset stuck state
            return;
        }
        
        // Location hasn't changed - check if stuck for 8 seconds
        long timeSinceLastMove = currentTime - lastLocationChangeTime;
        if (timeSinceLastMove >= LOCATION_STUCK_TIMEOUT && lastStateBeforeStuck == null) {
            lastStateBeforeStuck = currentState;
            Microbot.log("[Location Tracking] Player stuck for " + (LOCATION_STUCK_TIMEOUT/1000) + " seconds in " + currentState + ", will retry previous state");
        }
        
        // If stuck for 8 seconds, retry the current state
        if (timeSinceLastMove >= LOCATION_STUCK_TIMEOUT && lastStateBeforeStuck != null) {
            Microbot.log("[Location Tracking] Retrying state " + currentState + " due to being stuck");
            retryCurrentState();
            lastLocationChangeTime = currentTime; // Reset timer
        }
    }

    /**
     * Handles position-based timeout and retry logic
     */
    private void handlePositionTimeoutLogic() {
        WorldPoint currentPosition = Rs2Player.getWorldLocation();
        long currentTime = System.currentTimeMillis();
        
        // Only check position every POSITION_CHECK_INTERVAL to avoid spam
        if (currentTime - lastPositionCheckTime < POSITION_CHECK_INTERVAL) {
            return;
        }
        lastPositionCheckTime = currentTime;
        
        // Skip position tracking for certain states that don't need it
        if (shouldSkipPositionTracking()) {
            resetPositionTracking();
            return;
        }
        
        // Initialize position tracking if needed
        if (lastTrackedPosition == null) {
            resetPositionTracking();
            lastTrackedPosition = currentPosition;
            positionLastChangedTime = currentTime;
            return;
        }
        
        // Check if position has changed
        if (currentPosition != null && !currentPosition.equals(lastTrackedPosition)) {
            lastTrackedPosition = currentPosition;
            positionLastChangedTime = currentTime;
            currentStateRetryAttempts = 0;
            isInRetryMode = false;
            return;
        }
        
        // Position hasn't changed - check for timeout
        long timeSinceLastMove = currentTime - positionLastChangedTime;
        if (timeSinceLastMove >= getPositionTimeout()) {
            handlePositionTimeout();
        }
    }
    
    /**
     * Handles what happens when position timeout is reached
     */
    private void handlePositionTimeout() {
        if (!isInRetryMode) {
            // First timeout - retry current state
            if (currentState == ObstacleState.PIT_RECOVERY) {
                Microbot.log("[Position Timeout] Player stuck in pit for " + getPositionTimeout() + "ms. Retrying ladder interaction...");
            } else {
                Microbot.log("[Position Timeout] Player stuck in " + currentState + " for " + getPositionTimeout() + "ms. Retrying...");
            }
            isInRetryMode = true;
            currentStateRetryAttempts++;
            retryCurrentState();
            resetPositionTracking();
        } else if (currentStateRetryAttempts >= MAX_RETRY_ATTEMPTS) {
            // Second timeout after retry - move to next state
            if (currentState == ObstacleState.PIT_RECOVERY) {
                Microbot.log("[Position Timeout] Still stuck in pit after retry. Forcing exit from pit recovery...");
            } else {
                Microbot.log("[Position Timeout] Retry failed for " + currentState + ". Moving to next state...");
            }
            forceProgressToNextState();
            resetPositionTracking();
        }
    }
    
    /**
     * Determines if position tracking should be skipped for the current state
     */
    private boolean shouldSkipPositionTracking() {
        return currentState == ObstacleState.BANKING || 
               currentState == ObstacleState.WORLD_HOP_1 || 
               currentState == ObstacleState.WORLD_HOP_2 ||
               currentState == ObstacleState.WALK_TO_LEVER ||
               currentState == ObstacleState.INTERACT_LEVER ||
               currentState == ObstacleState.WALK_TO_COURSE ||
               Rs2Player.isMoving() ||
               Rs2Player.isAnimating();
    }
    
    /**
     * Resets position tracking variables
     */
    private void resetPositionTracking() {
        lastTrackedPosition = Rs2Player.getWorldLocation();
        positionLastChangedTime = System.currentTimeMillis();
        currentStateRetryAttempts = 0;
        isInRetryMode = false;
    }
    
    /**
     * Retries the current obstacle state
     */
    private void retryCurrentState() {
        switch (currentState) {
            case PIPE:
                isWaitingForPipe = false;
                break;
            case ROPE:
                isWaitingForRope = false;
                break;
            case STONES:
                isWaitingForStones = false;
                break;
            case LOG:
                isWaitingForLog = false;
                break;
            case ROCKS:
                // No waiting state for rocks
                break;
            case DISPENSER:
                waitingForDispenserLoot = false;
                dispenserLootAttempts = 0;
                break;
            case PIT_RECOVERY:
                // Reset ladder interaction time to allow immediate retry
                lastLadderInteractTime = 0;
                ropeRecoveryWalked = false;
                break;
            default:
                break;
        }
    }
    
    /**
     * Forces progression to the next state in the obstacle sequence
     */
    private void forceProgressToNextState() {
        switch (currentState) {
            case PIPE:
                Microbot.log("[Force Progress] Moving from PIPE to ROPE");
                currentState = ObstacleState.ROPE;
                isWaitingForPipe = false;
                break;
            case ROPE:
                Microbot.log("[Force Progress] Moving from ROPE to STONES");
                currentState = ObstacleState.STONES;
                isWaitingForRope = false;
                break;
            case STONES:
                Microbot.log("[Force Progress] Moving from STONES to LOG");
                currentState = ObstacleState.LOG;
                isWaitingForStones = false;
                break;
            case LOG:
                Microbot.log("[Force Progress] Moving from LOG to ROCKS");
                currentState = ObstacleState.ROCKS;
                isWaitingForLog = false;
                break;
            case ROCKS:
                Microbot.log("[Force Progress] Moving from ROCKS to DISPENSER");
                currentState = ObstacleState.DISPENSER;
                break;
            case DISPENSER:
                Microbot.log("[Force Progress] Moving from DISPENSER to CONFIG_CHECKS");
                currentState = ObstacleState.CONFIG_CHECKS;
                waitingForDispenserLoot = false;
                dispenserLootAttempts = 0;
                break;
            case PIT_RECOVERY:
                Microbot.log("[Force Progress] Stuck in pit recovery, forcing exit and continuing...");
                // Force the player to move to the recovery target or default to ROPE
                if (pitRecoveryTarget != null) {
                    currentState = pitRecoveryTarget;
                    Microbot.log("[Force Progress] Returning to recovery target: " + pitRecoveryTarget);
                } else {
                    currentState = ObstacleState.ROPE;
                    Microbot.log("[Force Progress] No recovery target set, defaulting to ROPE");
                }
                // Reset pit recovery variables
                pitRecoveryTarget = null;
                ropeRecoveryWalked = false;
                lastLadderInteractTime = 0;
                break;
            case BANKING:
                Microbot.log("[Force Progress] Moving from BANKING to POST_BANK_CONFIG");
                currentState = ObstacleState.POST_BANK_CONFIG;
                break;
            case SWAP_BACK:
                Microbot.log("[Force Progress] Moving from SWAP_BACK to PIPE");
                currentState = ObstacleState.PIPE;
                break;
            case CONFIG_CHECKS:
                Microbot.log("[Force Progress] Moving from CONFIG_CHECKS to PIPE");
                currentState = ObstacleState.PIPE;
                break;
            case START:
                Microbot.log("[Force Progress] Moving from START to PIPE");
                currentState = ObstacleState.PIPE;
                break;
            case WORLD_HOP_2:
                Microbot.log("[Force Progress] Moving from WORLD_HOP_2 to WALK_TO_LEVER");
                currentState = ObstacleState.WALK_TO_LEVER;
                break;
            case INTERACT_LEVER:
                Microbot.log("[Force Progress] Moving from INTERACT_LEVER to BANKING (web walking handles lever)");
                currentState = ObstacleState.BANKING;
                break;
            case POST_BANK_CONFIG:
                Microbot.log("[Force Progress] Moving from POST_BANK_CONFIG to WALK_TO_COURSE");
                currentState = ObstacleState.WALK_TO_COURSE;
                break;
            case WALK_TO_COURSE:
                Microbot.log("[Force Progress] Moving from WALK_TO_COURSE to PIPE");
                currentState = ObstacleState.PIPE;
                break;
            case INIT:
                Microbot.log("[Force Progress] Moving from INIT to PIPE");
                currentState = ObstacleState.PIPE;
                break;
            case WALK_TO_LEVER:
                Microbot.log("[Force Progress] Moving from WALK_TO_LEVER to BANKING (web walking handles lever)");
                webWalkStartTime = 0; // Reset web walk timeout
                currentState = ObstacleState.BANKING;
                break;
            case WORLD_HOP_1:
                Microbot.log("[Force Progress] Moving from WORLD_HOP_1 to WORLD_HOP_2");
                currentState = ObstacleState.WORLD_HOP_2;
                break;
            default:
                Microbot.log("[Force Progress] No progression defined for state: " + currentState);
                break;
        }
    }

    private boolean waitForXpChange(int startXp, int timeoutMs) {
        return sleepUntil(() -> Microbot.getClient().getSkillExperience(AGILITY) > startXp, timeoutMs);
    }

    private boolean isAt(WorldPoint target, int dist) {
        WorldPoint loc = Rs2Player.getWorldLocation();
        return loc != null && target != null && loc.distanceTo(target) <= dist;
    }

    private int getActionDelay() { return ACTION_DELAY; }
    private int getXpTimeout() { return XP_TIMEOUT; }

    /**
     * Gets the position timeout value from config (same as animation fail timeout)
     * @return timeout in milliseconds from config
     */
    private int getPositionTimeout() {
        return config.failTimeoutMs();
    }

    /**
     * Triggers Phoenix Escape - enables player monitor and uses robust escape logic
     */
    private void triggerPhoenixEscape(String stopReason) {
        if (emergencyEscapeTriggered) {
            return; // Already triggered
        }

        emergencyEscapeTriggered = true;
        emergencyEscapeStartTime = System.currentTimeMillis();
        escapeStopReason = stopReason;
        
        // Reset escape step tracking
        hasEquippedPhoenixNecklace = false;
        hasClimbedRocks = false;
        hasOpenedGate = false;
        escapeStep2StartTime = 0;
        
        Microbot.log("[WildernessAgility] EMERGENCY ESCAPE TRIGGERED - Activating robust escape sequence");
        
        // Enable Player Monitor for safety
        if (config.enablePlayerMonitor()) {
            try {
                Plugin playerMonitor = Microbot.getPluginManager().getPlugins().stream()
                        .filter(x -> x.getClass().getName().equals("net.runelite.client.plugins.microbot.playermonitor.PlayerMonitorPlugin"))
                        .findFirst()
                        .orElse(null);
                if (playerMonitor != null) {
                    Microbot.startPlugin(playerMonitor);
                    Microbot.log("[WildernessAgility] Player Monitor enabled for Emergency Escape");
                } else {
                    Microbot.log("[WildernessAgility] Player Monitor plugin not found - continuing escape without it");
                }
            } catch (Exception e) {
                Microbot.log("[WildernessAgility] Failed to start Player Monitor for Emergency Escape: " + e.getMessage());
            }
        }
        
        // Set state to Emergency Escape (dedicated escape state)
        currentState = ObstacleState.EMERGENCY_ESCAPE;
    }

    /**
     * Handles Emergency Escape logic - following Netoxic's approach exactly
     */
    void handleEmergencyEscape() {
        if (!emergencyEscapeTriggered) {
            return;
        }
        
        long timeSinceStart = System.currentTimeMillis() - emergencyEscapeStartTime;
        
        // Check for timeout
        if (timeSinceStart > EMERGENCY_ESCAPE_TIMEOUT) {
            if (!escapeTimedOut) {
                escapeTimedOut = true;
                Microbot.log("[WildernessAgility] Emergency Escape timed out after " + (EMERGENCY_ESCAPE_TIMEOUT/1000) + " seconds - logging out");
            } else {
                Microbot.status = "Escape timed out: logging out as soon as you are out of combat";
            }
            Rs2Player.logout();
            sleepUntil(() -> !Microbot.isLoggedIn(), 3000);
            if (!Microbot.isLoggedIn()) {
                stopAfterEscapeTimeout();
            }
            return;
        }
        
        // Step 1: Equip necklace if found in inventory (Netoxic's approach)
        if (!hasEquippedPhoenixNecklace && Rs2Inventory.hasItem("Phoenix necklace")) {
            Microbot.log("[WildernessAgility] Emergency Escape Step 1: Equipping Phoenix necklace");
            while (!Rs2Equipment.isWearing("Phoenix necklace")) {
                Rs2Inventory.wield("Phoenix necklace");
                sleepUntil(() -> Rs2Equipment.isWearing("Phoenix necklace"), 600);
            }
            hasEquippedPhoenixNecklace = true;
            return; // Wait for next loop iteration
        }
        
        if (!hasClimbedRocks || !hasOpenedGate) {
            WorldPoint escapeLoc = Rs2Player.getWorldLocation();
            if (escapeLoc != null && !COURSE_AREA.contains(escapeLoc)) {
                Microbot.log("[WildernessAgility] Emergency Escape: not on the course - skipping rocks and gate");
                hasClimbedRocks = true;
                hasOpenedGate = true;
                escapeStep2StartTime = 0;
            }
        }

        // Step 2: Check if player is in rock area and climb if needed (Netoxic's approach)
        if (!hasClimbedRocks) {
            WorldPoint currentLoc = Rs2Player.getWorldLocation();
            if (currentLoc == null) {
                return;
            }
            WorldArea rockArea = new WorldArea(SOUTH_WEST_CORNER, ROCK_AREA_WIDTH, ROCK_AREA_HEIGHT);
            boolean isInArea = rockArea.contains(currentLoc);

            // Initialize step timer
            if (escapeStep2StartTime == 0) {
                escapeStep2StartTime = System.currentTimeMillis();
            }
            
            // Check if we've been stuck for too long (10 seconds)
            long stepElapsedTime = System.currentTimeMillis() - escapeStep2StartTime;
            if (stepElapsedTime > ESCAPE_STEP_TIMEOUT) {
                Microbot.log("[WildernessAgility] Emergency Escape Step 2: Timeout - forcing to next step");
                hasClimbedRocks = true;
                escapeStep2StartTime = 0;
                return;
            }
            
            if (isInArea) {
                Microbot.log("[WildernessAgility] Emergency Escape Step 2: Climbing rocks");
                Microbot.getRs2TileObjectCache().query().interact(ROCKS_OBJECT_ID, "Climb"); // Climb rocks
                sleep(1200);
                sleepUntil(() -> !Rs2Player.isMoving(), 5000);
                hasClimbedRocks = true;
                escapeStep2StartTime = 0; // Reset timer
                return; // Wait for next loop iteration
            } else {
                // Check if we're within 3 tiles of the gate area - consider it arrived
                if (currentLoc.distanceTo(GATE_AREA) <= 3) {
                    Microbot.log("[WildernessAgility] Emergency Escape Step 2: Arrived at gate area (within 3 tiles)");
                    hasClimbedRocks = true;
                    escapeStep2StartTime = 0; // Reset timer
                    return;
                }
                
                Microbot.log("[WildernessAgility] Emergency Escape Step 2: Walking to gate area");
                Rs2Walker.walkTo(GATE_AREA, 4); // walk to gate
                return; // Wait for next loop iteration
            }
        }
        
        // Step 3: Open gate (Netoxic's approach) - only if not already opened
        if (!hasOpenedGate) {
            Microbot.log("[WildernessAgility] Emergency Escape Step 3: Opening gate");
            sleepUntilOnClientThread(() -> Microbot.getRs2TileObjectCache().query().withId(GATE_OBJECT_ID).nearest() != null); // Wait for Gate
            Microbot.getRs2TileObjectCache().query().interact(GATE_OBJECT_ID, "Open");
            hasOpenedGate = true;
            return; // Wait for next loop iteration
        }
        
        // Step 4: Walk to Mage Bank (our approach - keep Player Monitor on)
        Microbot.log("[WildernessAgility] Emergency Escape Step 4: Walking to Mage Bank");
        Rs2Walker.walkTo(new WorldPoint(2534, 4712, 0), 20); // Mage Bank coordinates
        
        // Check if we've reached Mage Bank area
        WorldPoint currentLoc = Rs2Player.getWorldLocation();
        if (currentLoc != null && currentLoc.distanceTo(new WorldPoint(2534, 4712, 0)) <= 10) {
            Microbot.log("[WildernessAgility] Successfully reached Mage Bank - logging out");
            // Logout until successful (Netoxic's approach)
            while (Microbot.isLoggedIn()) {
                Rs2Player.logout();
                sleepUntil(() -> !Microbot.isLoggedIn(), 300);
            }
            // Reset escape state
            emergencyEscapeTriggered = false;
            emergencyEscapeStartTime = 0;
            hasEquippedPhoenixNecklace = false;
            hasClimbedRocks = false;
            hasOpenedGate = false;
            escapeStep2StartTime = 0;
            stopWithReason(escapeStopReason != null ? escapeStopReason : "Stopped at Mage Bank: the emergency escape logged you out.");
        }
    }

    private void stopAfterEscapeTimeout() {
        escapeTimedOut = false;
        emergencyEscapeTriggered = false;
        stopWithReason("Stopped: the emergency escape could not reach Mage Bank within 3 minutes, so it logged you out where you were. Check your character before you start again.");
    }

    private void stopWithReason(String reason) {
        Microbot.status = reason;
        Microbot.log("[WildernessAgility] " + reason);
        Microbot.stopPlugin(plugin);
    }

    private boolean isOutsideWilderness() {
        WorldPoint loc = Rs2Player.getWorldLocation();
        return loc != null && Rs2Pvp.getWildernessLevelFrom(loc) == 0;
    }

    private boolean itemContainersLoaded() {
        return Microbot.getClientThread().runOnClientThreadOptional(() ->
            Microbot.getClient().getItemContainer(net.runelite.api.gameval.InventoryID.WORN) != null
                && Microbot.getClient().getItemContainer(net.runelite.api.gameval.InventoryID.INV) != null
        ).orElse(false);
    }


    /**
     * Attempts to hop to a world with retry logic and proper error handling
     * @param targetWorld The world number to hop to
     * @param context Context string for logging (e.g., "banking", "returning")
     * @return true if hop was successful, false if failed after retries
     */
    private boolean attemptWorldHop(int targetWorld, String context) {
        // Check if we're already on the target world
        if (Rs2Player.getWorld() == targetWorld) {
            return true;
        }
        
        // Initialize retry tracking if this is a new attempt
        if (worldHopRetryCount == 0) {
            worldHopRetryStartTime = System.currentTimeMillis();
        }
        
        // Check if we've exceeded max retries or timeout
        long timeSinceStart = System.currentTimeMillis() - worldHopRetryStartTime;
        if (worldHopRetryCount >= MAX_WORLD_HOP_RETRIES || timeSinceStart > WORLD_HOP_RETRY_TIMEOUT) {
            Microbot.log("World hop to " + targetWorld + " failed after " + worldHopRetryCount + " attempts in " + context);
            worldHopRetryCount = 0; // Reset for next attempt
            return false;
        }
        
        worldHopRetryCount++;
        
        // Reset cantHopWorld flag before attempting hop
        Microbot.cantHopWorld = false;
        
        Microbot.log("Attempting world hop to " + targetWorld + " (attempt " + worldHopRetryCount + "/" + MAX_WORLD_HOP_RETRIES + ") in " + context);
        
        boolean hopSuccess = Microbot.hopToWorld(targetWorld);
        if (!hopSuccess) {
            Microbot.log("Failed to initiate world hop to " + targetWorld + " in " + context);
            return false; // Will retry on next call
        }
        
        boolean hopConfirmed = sleepUntil(() -> Rs2Player.getWorld() == targetWorld, 8000);
        if (!hopConfirmed) {
            Microbot.log("World hop to " + targetWorld + " not confirmed in " + context + ", current world: " + Rs2Player.getWorld());
            return false; // Will retry on next call
        }
        
        // Success! Reset retry counter
        Microbot.log("Successfully hopped to world " + targetWorld + " in " + context);
        worldHopRetryCount = 0;
        return true;
    }

    public String getPreviousLapTime() {
        if (previousLapTime == 0) return "-";
        return String.format("%.2f s", previousLapTime / 1000.0);
    }

    public String getFastestLapTime() {
        if (fastestLapTime == Long.MAX_VALUE) return "-";
        return String.format("%.2f s", fastestLapTime / 1000.0);
    }

    private void setupWorldHop() {
        originalWorld = Rs2Player.getWorld();
        bankWorld1 = getConfigWorld(config.bankWorld1());
        bankWorld2 = getConfigWorld(config.bankWorld2());
    }

    private int getConfigWorld(WildernessAgilityConfig.BankWorldOption option) {
        if (option == WildernessAgilityConfig.BankWorldOption.Random) {
            // Pick a random world from the enum list, skipping the current world
            List<WildernessAgilityConfig.BankWorldOption> all = Arrays.asList(WildernessAgilityConfig.BankWorldOption.values());
            List<Integer> worldNums = new ArrayList<>();
            for (WildernessAgilityConfig.BankWorldOption o : all) {
                if (o != WildernessAgilityConfig.BankWorldOption.Random) {
                    int num = Integer.parseInt(o.name().substring(1));
                    if (num != Rs2Player.getWorld()) worldNums.add(num);
                }
            }
            if (worldNums.isEmpty()) return Rs2Player.getWorld();
            return worldNums.get(new Random().nextInt(worldNums.size()));
        } else {
            return Integer.parseInt(option.name().substring(1));
        }
    }

    private void handleWorldHop1() {
        if (!attemptWorldHop(bankWorld1, "banking hop 1")) {
            return; // Stay in this state to retry
        }
        sleep(4000); // Wait 4 seconds after hop
        if (config.leaveFcOnWorldHop()) {
            leaveFriendChat();
        }
        currentState = ObstacleState.WORLD_HOP_2;
    }

    private void handleWorldHop2() {
        if (!attemptWorldHop(bankWorld2, "banking hop 2")) {
            return; // Stay in this state to retry
        }
        currentState = ObstacleState.WALK_TO_LEVER;
    }

    private void handleSwapBack() {
        if (Rs2Player.getWorld() == originalWorld) {
            if (config.joinFc()) {
                joinFriendChat();
            }
            currentState = ObstacleState.PIPE;
            return;
        }
        
        if (!attemptWorldHop(originalWorld, "returning to original world")) {
            return; // Stay in this state to retry
        }
        
        if (config.joinFc()) {
            joinFriendChat();
        }
        currentState = ObstacleState.PIPE;
    }

    private void leaveFriendChat() {
        // Leave via chat-channel using new widget method
        Rs2Tab.switchTo(InterfaceTab.CHAT);
        Rs2Widget.sleepUntilHasWidgetText("Leave", WidgetIndices.ChatChannel.GROUP_INDEX,
                WidgetIndices.ChatChannel.JOIN_LABEL, false, 300);
        Rs2Widget.clickWidget(WidgetIndices.ChatChannel.GROUP_INDEX,
                WidgetIndices.ChatChannel.JOIN_DYNAMIC_CONTAINER);
    }

    private void joinFriendChat() {
        joinChatChannel(config.fcChannel());
    }

    private void joinChatChannel(String channelName) {
        // Join via chat-channel using new widget method
        Rs2Tab.switchTo(InterfaceTab.CHAT);
        Rs2Widget.sleepUntilHasWidgetText("Join", WidgetIndices.ChatChannel.GROUP_INDEX,
                WidgetIndices.ChatChannel.JOIN_LABEL, false, 300);
        Rs2Widget.clickWidget(WidgetIndices.ChatChannel.GROUP_INDEX,
                WidgetIndices.ChatChannel.JOIN_DYNAMIC_CONTAINER);
        sleep(600);
        Rs2Keyboard.typeString(channelName);
        Rs2Keyboard.enter();
    }

    private void handleWalkToLever() {
        // Enable Player Monitor when starting banking process if configured
        if (config.enablePlayerMonitor()) {
            try {
                Plugin playerMonitor = Microbot.getPluginManager().getPlugins().stream()
                        .filter(x -> x.getClass().getName().equals("net.runelite.client.plugins.microbot.playermonitor.PlayerMonitorPlugin"))
                        .findFirst()
                        .orElse(null);
                if (playerMonitor != null) {
                    Microbot.startPlugin(playerMonitor);
                    Microbot.log("[WildernessAgility] Player Monitor enabled for banking safety");
                } else {
                    Microbot.log("[WildernessAgility] Player Monitor plugin not found - continuing without it");
                }
            } catch (Exception e) {
                Microbot.log("[WildernessAgility] Failed to start Player Monitor: " + e.getMessage());
            }
        }
        
        // Initialize web walk timeout tracking
        if (webWalkStartTime == 0) {
            webWalkStartTime = System.currentTimeMillis();
            Microbot.log("[WildernessAgility] Starting web walk to Mage Bank");
        }
        
        // Check for timeout
        long timeSinceStart = System.currentTimeMillis() - webWalkStartTime;
        if (timeSinceStart > WEB_WALK_TIMEOUT) {
            Microbot.log("[WildernessAgility] Web walk to Mage Bank timed out after " + (WEB_WALK_TIMEOUT/1000) + " seconds, forcing to banking state");
            webWalkStartTime = 0; // Reset for next attempt
            currentState = ObstacleState.BANKING;
            return;
        }
        
        // Use web walking directly to Mage Bank instead of manual lever interaction
        WorldPoint mageBankTile = new WorldPoint(2534, 4712, 0);
        
        // Use web walking which will handle the lever interaction automatically
        boolean walkSuccess = Rs2Walker.walkTo(mageBankTile, 5); // Allow 5 tile distance for arrival
        if (walkSuccess) {
            Microbot.log("[WildernessAgility] Successfully reached Mage Bank area");
            webWalkStartTime = 0; // Reset for next attempt
            currentState = ObstacleState.BANKING;
        } else {
            // Check if we're close enough to Mage Bank to consider it successful
            WorldPoint currentLoc = Rs2Player.getWorldLocation();
            if (currentLoc != null && currentLoc.distanceTo(mageBankTile) <= 10) {
                Microbot.log("[WildernessAgility] Close enough to Mage Bank, proceeding to banking");
                webWalkStartTime = 0; // Reset for next attempt
                currentState = ObstacleState.BANKING;
            } else {
                // Stay in this state to retry, but log progress
                if (timeSinceStart % 10000 < 100) { // Log every 10 seconds
                    Microbot.log("[WildernessAgility] Still walking to Mage Bank... (" + (timeSinceStart/1000) + "s elapsed)");
                }
            }
        }
    }

    private void handleInteractLever() {
        // This method is no longer used since we're using web walking directly to Mage Bank
        // The web walker handles the lever interaction automatically
        Microbot.log("[WildernessAgility] handleInteractLever called but using web walking instead");
        currentState = ObstacleState.BANKING;
    }


    private void handlePostBankConfig() {
        forceBankNextLoot = false;
        if (config.swapBack() && Rs2Player.getWorld() != originalWorld) {
            if (!attemptWorldHop(originalWorld, "post-bank config")) {
                return; // Stay in this state to retry
            }
        }
        if (config.joinFc()) {
            joinFriendChat();
        }
        // Force disable startAtCourse after banking
        forceStartAtCourse = false;
        currentState = ObstacleState.WALK_TO_COURSE;
    }

    private void handleWalkToCourse() {
        // Check looting bag on startup if present (for when returning from bank)
        // DISABLED: This corrupts inventory action data and causes Rs2Inventory.use() to crash
        // checkLootingBagOnStartup();
        
        if (!isAt(START_POINT, 2)) {
            Rs2Walker.walkTo(START_POINT, 2);
            sleepUntil(() -> isAt(START_POINT, 2), 20000);
            return;
        }
        Rs2TileObjectModel dispenserObj = getDispenserObj();
        if (dispenserObj != null) {
            int coinCount = Rs2Inventory.itemQuantity(COINS_ID);
            if (coinCount >= 150000) {
                Microbot.log("[WildernessAgility] [WALK_TO_COURSE] Attempting to deposit " + coinCount + " coins into dispenser");
                Rs2Inventory.use(COINS_ID);
                sleep(400);
                dispenserObj.click("Use");
                sleep(getActionDelay());
                sleepUntil(() -> Rs2Inventory.itemQuantity(COINS_ID) < coinCount, getXpTimeout());
            } else {
                Microbot.log("[WildernessAgility] [WALK_TO_COURSE] Not enough coins (" + coinCount + " < 150000)");
            }
        } else {
            Microbot.log("[WildernessAgility] [WALK_TO_COURSE] Dispenser object not found!");
        }
        currentState = ObstacleState.PIPE;
    }

    void handleBanking() {
        // Single-step banking logic
        if (!Rs2Bank.isOpen()) {
            Rs2Bank.openBank();
            sleepUntil(Rs2Bank::isOpen, 20000);
            if (!Rs2Bank.isOpen()) return;
        }
        
        // Disable Player Monitor once we successfully reach the bank
        if (config.enablePlayerMonitor()) {
            try {
                Plugin playerMonitor = Microbot.getPluginManager().getPlugins().stream()
                        .filter(x -> x.getClass().getName().equals("net.runelite.client.plugins.microbot.playermonitor.PlayerMonitorPlugin"))
                        .findFirst()
                        .orElse(null);
                if (playerMonitor != null) {
                    Microbot.stopPlugin(playerMonitor);
                    Microbot.log("[WildernessAgility] Player Monitor disabled - safely reached bank");
                } else {
                    Microbot.log("[WildernessAgility] Player Monitor plugin not found - nothing to disable");
                }
            } catch (Exception e) {
                Microbot.log("[WildernessAgility] Failed to stop Player Monitor: " + e.getMessage());
            }
        }
        
        // Check if we have an open looting bag and deposit its contents first
        if (Rs2Inventory.hasItem(LOOTING_BAG_OPEN_ID)) {
            Microbot.log("[WildernessAgility] Depositing looting bag contents (value: " + NumberFormat.getIntegerInstance().format(lootingBagValue) + "gp)");
            Rs2Bank.depositLootingBag();
            sleep(getActionDelay());
            
            // Reset looting bag value after deposit
            lootingBagValue = 0;
            Microbot.log("[WildernessAgility] Looting bag value reset after deposit");
        }
        
        // Deposit all
        Set<Integer> supplyIds = new HashSet<>();
        if (config.withdrawKnife()) {
            supplyIds.add(KNIFE_ID);
        }
        if (config.withdrawCoins() && Rs2Inventory.itemQuantity(COINS_ID) <= 150000) {
            supplyIds.add(COINS_ID);
        }
        if (config.useIcePlateauTp()) {
            supplyIds.add(TELEPORT_ID);
        }
        if (config.withdrawLootingBag()) {
            supplyIds.add(LOOTING_BAG_CLOSED_ID);
            supplyIds.add(LOOTING_BAG_OPEN_ID);
        }
        if (config.withdrawVenomProtection().getItemId() != -1) {
            supplyIds.add(config.withdrawVenomProtection().getItemId());
        }
        supplyIds.add(PHOENIX_NECKLACE_ID);
        if (!Rs2Inventory.items().allMatch(item -> supplyIds.contains(item.getId()))) {
            Rs2Bank.depositAllExcept(item -> supplyIds.contains(item.getId()));
            sleep(getActionDelay());
        }

        // Withdraw Looting Bag (if enabled) - ORDER 1
        if (config.withdrawLootingBag() && !Rs2Inventory.hasItem(LOOTING_BAG_CLOSED_ID) && !Rs2Inventory.hasItem(LOOTING_BAG_OPEN_ID)) {
            // Try to withdraw closed bag first
            Rs2Bank.withdrawOne(LOOTING_BAG_CLOSED_ID);
            boolean closedSuccess = sleepUntil(() -> Rs2Inventory.hasItem(LOOTING_BAG_CLOSED_ID), 3000);
            
            if (closedSuccess) {
                needsLootingBagActivation = true; // Mark that we need to activate it after bank closes
                Microbot.log("[WildernessAgility] Successfully withdrew closed looting bag");
            } else {
                // If closed bag withdrawal failed, try open bag
                Rs2Bank.withdrawOne(LOOTING_BAG_OPEN_ID);
                boolean openSuccess = sleepUntil(() -> Rs2Inventory.hasItem(LOOTING_BAG_OPEN_ID), 3000);

                if (openSuccess) {
                    Microbot.log("[WildernessAgility] Successfully withdrew open looting bag");
                    needsLootingBagActivation = false; // No need to activate, already open
                } else if (bankingAttempts == 0) {
                    Microbot.log("[WildernessAgility] No looting bag in your bank or inventory, so continuing without one (loot will go to your inventory). Looting bags are lost when you die in the Wilderness. Get a new one from Wilderness monsters, or turn off 'Withdraw Looting Bag' under Banking Settings to hide this message.");
                }
            }
        }
        
        // Withdraw Knife (if enabled) - ORDER 2
        if (config.withdrawKnife() && !Rs2Inventory.hasItem(KNIFE_ID)) {
            Rs2Bank.withdrawOne(KNIFE_ID);
            sleepUntil(() -> Rs2Inventory.hasItem(KNIFE_ID), 3000);
        }
        
        // Withdraw Venom Protection (if enabled) - ORDER 3
        if (config.withdrawVenomProtection() != WildernessAgilityConfig.VenomProtectionOption.None) {
            int venomItemId = config.withdrawVenomProtection().getItemId();
            if (venomItemId != -1 && !Rs2Inventory.hasItem(venomItemId)) {
                Rs2Bank.withdrawOne(venomItemId);
                sleepUntil(() -> Rs2Inventory.hasItem(venomItemId), 3000);
            }
        }
        
        // Withdraw Coins (if enabled) - ORDER 4
        if (config.withdrawCoins() && (!Rs2Inventory.hasItem(COINS_ID) || Rs2Inventory.itemQuantity(COINS_ID) < 150000)) {
            Rs2Bank.withdrawX(COINS_ID, 150000 - Rs2Inventory.itemQuantity(COINS_ID));
            sleepUntil(() -> Rs2Inventory.hasItem(COINS_ID) && Rs2Inventory.itemQuantity(COINS_ID) >= 150000, 3000);
        }
        
        // Withdraw Ice Plateau TP (if enabled) - ORDER 5
        if (config.useIcePlateauTp() && !Rs2Inventory.hasItem(TELEPORT_ID)) {
            Rs2Bank.withdrawOne(TELEPORT_ID);
            sleepUntil(() -> Rs2Inventory.hasItem(TELEPORT_ID), 3000);
        }
        
        // Confirm all items are present
        boolean venomPresent = config.withdrawVenomProtection() == WildernessAgilityConfig.VenomProtectionOption.None || 
            (config.withdrawVenomProtection().getItemId() != -1 && Rs2Inventory.hasItem(config.withdrawVenomProtection().getItemId()));
        
        List<String> missing = new ArrayList<>();
        List<String> settings = new ArrayList<>();
        if (config.withdrawKnife() && !Rs2Inventory.hasItem(KNIFE_ID)) {
            missing.add("Knife");
            settings.add("'Withdraw Knife'");
        }
        if (config.withdrawCoins() && !Rs2Inventory.hasItem(COINS_ID)) {
            missing.add("Coins");
            settings.add("'Withdraw Coins'");
        }
        if (config.useIcePlateauTp() && !Rs2Inventory.hasItem(TELEPORT_ID)) {
            missing.add("Ice Plateau teleport");
            settings.add("'Withdraw Ice Plateau TP'");
        }
        if (!venomPresent) {
            WildernessAgilityConfig.VenomProtectionOption venom = config.withdrawVenomProtection();
            missing.add(venom == WildernessAgilityConfig.VenomProtectionOption.AraxyteVenomSack ? venom.toString() : venom + " (4 dose)");
            settings.add("'Withdraw Venom Protection'");
        }
        if (!missing.isEmpty()) {
            bankingAttempts++;
            if (bankingAttempts >= MAX_BANKING_ATTEMPTS) {
                String reason = "Stopped: could not withdraw " + String.join(", ", missing) + " from the bank after " + bankingAttempts + " tries. Put " + (missing.size() == 1 ? "it" : "them") + " in your bank, or turn off " + String.join(" / ", settings) + " under Banking Settings.";
                Microbot.status = reason;
                Microbot.log("[WildernessAgility] " + reason);
                Microbot.stopPlugin(plugin);
            }
            return;
        }
        bankingAttempts = 0;

        Rs2Bank.closeBank();
        sleep(getActionDelay());

        // Activate looting bag if needed (closed -> open)
        if (needsLootingBagActivation && Rs2Inventory.hasItem(LOOTING_BAG_CLOSED_ID)) {
            Microbot.log("[WildernessAgility] Activating looting bag");
            Rs2Inventory.interact(LOOTING_BAG_CLOSED_ID, "Open");
            sleep(getActionDelay());
            needsLootingBagActivation = false;
        }

        // Continue to next state
        currentState = ObstacleState.POST_BANK_CONFIG;
    }

    private void attemptLogoutUntilLoggedOut() {
        int maxAttempts = 30; // Try for up to 30 seconds
        int attempts = 0;
        while (!"LOGIN_SCREEN".equals(Microbot.getClient().getGameState().toString()) && attempts < maxAttempts) {
            Rs2Player.logout();
            sleep(1000); // Wait 1 second before trying again
            attempts++;
        }
    }

    private boolean hasTimedOutSince(long startTime, int threshold) {
        return System.currentTimeMillis() - startTime > threshold;
    }

    /**
     * Determines if we should drop items after dispenser based on config
     */
    private boolean shouldDropAfterDispenserNow() {
        WildernessAgilityConfig.DropLocationOption dropLocation = config.dropLocation();
        
        switch (dropLocation) {
            case AfterDispenser:
                return true;
            case BeforeLog:
                return false;
            case Random:
                // Use the pre-determined random choice for this lap
                return shouldDropAfterDispenser;
            default:
                return false; // Default to before log (current behavior)
        }
    }
    
    /**
     * Generates a new random choice for drop location (called at start of each lap)
     */
    private void generateRandomDropLocation() {
        if (config.dropLocation() == WildernessAgilityConfig.DropLocationOption.Random) {
            shouldDropAfterDispenser = new Random().nextBoolean();
        }
    }

    private void clearInventoryIfNeeded() {
        int attempts = 0;
        int maxAttempts = 10; // Prevent infinite loops
        
        while (Rs2Inventory.items().count() >= config.maxInventorySize() && isRunning() && attempts < maxAttempts) {
            attempts++;
            boolean itemHandled = false;
            
            // Get current counts of each food type
            int anglerfishCount = Rs2Inventory.itemQuantity(FOOD_PRIMARY);
            int karambwanCount = Rs2Inventory.itemQuantity(FOOD_SECONDARY);
            int mantaRayCount = Rs2Inventory.itemQuantity(FOOD_TERTIARY);
            int restorePotCount = Rs2Inventory.itemQuantity(FOOD_DROP);
            
            // Check if we can eat/drop items while respecting maximum configurations
            // Priority order: Prayer potion (above max) → Food primary (above max) → Food secondary (above max) → Food tertiary (above max)
            if (restorePotCount > config.minimumRestorePot()) {
                Rs2Inventory.interact(FOOD_DROP, "Drop");
                waitForInventoryChanges(800);
                itemHandled = true;
            } else if (anglerfishCount > config.minimumAnglerfish()) {
                Rs2Inventory.interact(FOOD_PRIMARY, "Eat");
                waitForInventoryChanges(getActionDelay());
                itemHandled = true;
            } else if (karambwanCount > config.minimumKarambwan()) {
                Rs2Inventory.interact(FOOD_SECONDARY, "Eat");
                waitForInventoryChanges(getActionDelay());
                itemHandled = true;
            } else if (mantaRayCount > config.minimumMantaRay()) {
                Rs2Inventory.interact(FOOD_TERTIARY, "Eat");
                waitForInventoryChanges(getActionDelay());
                itemHandled = true;
            }
            
            if (!itemHandled) {
                // If no known food items can be eaten/dropped, try to drop any non-essential items
                if (Rs2Inventory.count() >= config.maxInventorySize()) {
                    Rs2Inventory.items().filter(item -> isDroppableLoot(item.getId(), item.getUnNotedId())).findFirst().ifPresent(item -> {
                        Rs2Inventory.interact(item, "Drop");
                        waitForInventoryChanges(800);
                    });
                }
                break;
            }
        }
        
        if (attempts >= maxAttempts) {
            Microbot.log("clearInventoryIfNeeded() reached max attempts, breaking to prevent infinite loop");
        }
    }
    static boolean isDroppableLoot(int itemId, int unnotedId) {
        if (FOOD_SUPPLY_IDS.contains(itemId) || FOOD_SUPPLY_IDS.contains(unnotedId)) {
            return false;
        }
        return WildernessAgilityItems.ITEM_IDS.contains(itemId) || WildernessAgilityItems.ITEM_IDS.contains(unnotedId);
    }

    public int getDispenserLoots() {
        return dispenserLoots;
    }

    public void setLastFcJoinMessageTime(long time) {
        this.lastFcJoinMessageTime = time;
    }

    /**
     * Triggers death handling from external sources (like chat message detection)
     */
    public void triggerDeathHandling() {
        deathDetected = true;
    }
    
    /**
     * Handles dispenser chat messages to track looting bag value
     * Called from WildernessAgilityPlugin.onChatMessage()
     */
    public void handleDispenserChatMessage(String message) {
        Matcher matcher = WILDY_DISPENSER_REGEX.matcher(message);
        Matcher extraMatcher = WILDY_DISPENSER_EXTRA_REGEX.matcher(message);
        
        if (extraMatcher.matches()) {
            // Handle message with bonus item first (3 items total)
            wildyItems.setupWildernessItemsIfEmpty();
            int quantity1 = Integer.parseInt(extraMatcher.group(1));
            String itemName1 = extraMatcher.group(2);
            int quantity2 = Integer.parseInt(extraMatcher.group(3));
            String itemName2 = extraMatcher.group(4);
            String bonusItemName = extraMatcher.group(5);
            
            addLootingBagValue(quantity1, itemName1, quantity2, itemName2, 1, bonusItemName);
        } else if (matcher.matches()) {
            // Handle standard message (2 items)
            wildyItems.setupWildernessItemsIfEmpty();
            int quantity1 = Integer.parseInt(matcher.group(1));
            String itemName1 = matcher.group(2);
            int quantity2 = Integer.parseInt(matcher.group(3));
            String itemName2 = matcher.group(4);
            
            addLootingBagValue(quantity1, itemName1, quantity2, itemName2);
        }
    }
    
    /**
     * Adds items to looting bag value tracker (2 items)
     */
    private void addLootingBagValue(int qty1, String item1, int qty2, String item2) {
        int itemId1 = wildyItems.nameToItemId(item1);
        int itemId2 = wildyItems.nameToItemId(item2);
        
        long value1 = Microbot.getItemManager().getItemPrice(itemId1) * qty1;
        long value2 = Microbot.getItemManager().getItemPrice(itemId2) * qty2;
        
        lootingBagValue += value1 + value2;
    }
    
    /**
     * Adds items to looting bag value tracker (3 items - with bonus)
     */
    private void addLootingBagValue(int qty1, String item1, int qty2, String item2, int qty3, String item3) {
        int itemId1 = wildyItems.nameToItemId(item1);
        int itemId2 = wildyItems.nameToItemId(item2);
        int itemId3 = wildyItems.nameToItemId(item3);
        
        long value1 = Microbot.getItemManager().getItemPrice(itemId1) * qty1;
        long value2 = Microbot.getItemManager().getItemPrice(itemId2) * qty2;
        long value3 = Microbot.getItemManager().getItemPrice(itemId3) * qty3;
        
        lootingBagValue += value1 + value2 + value3;
    }

    /**
     * Checks if player has Phoenix necklace in inventory or equipped
     */
    private boolean hasPhoenixNecklace() {
        // Check if wearing Phoenix necklace
        if (Rs2Equipment.isWearing("Phoenix necklace")) {
            return true;
        }
        
        // Check if Phoenix necklace is in inventory
        return Rs2Inventory.hasItem(PHOENIX_NECKLACE_ID);
    }

    /**
     * Public method to trigger Phoenix Escape from external sources
     */
    public void triggerPhoenixEscapeExternal() {
        if (config.phoenixEscape()) {
            triggerPhoenixEscape(null);
        }
    }
    
    /**
     * Handles ItemContainerChanged events to sync looting bag value
     * Called from WildernessAgilityPlugin
     */
    public void handleItemContainerChanged(net.runelite.api.events.ItemContainerChanged event) {
        // Check if this is the looting bag container
        if (event.getContainerId() == LOOTING_BAG_CONTAINER_ID && waitingForLootingBagSync) {
            syncLootingBagFromContainer(event.getItemContainer());
        }
    }
    
    /**
     * Syncs looting bag value from the ItemContainer when "Check" is used
     */
    private void syncLootingBagFromContainer(net.runelite.api.ItemContainer container) {
        if (container == null) {
            Microbot.log("[WildernessAgility] Looting bag is empty (container null)");
            lootingBagValue = 0;
            waitingForLootingBagSync = false;
            return;
        }
        
        wildyItems.setupWildernessItemsIfEmpty();
        
        // Calculate value from container items
        long totalValue = 0;
        for (net.runelite.api.Item item : container.getItems()) {
            if (item.getId() > 0) { // Valid item
                long itemValue = Microbot.getItemManager().getItemPrice(item.getId()) * item.getQuantity();
                totalValue += itemValue;
            }
        }
        
        lootingBagValue = totalValue;
        waitingForLootingBagSync = false;
        
        Microbot.log("[WildernessAgility] Synced looting bag from container: " + 
            java.text.NumberFormat.getIntegerInstance().format(lootingBagValue) + "gp");
    }
    
    /**
     * Checks the looting bag to sync initial value on startup
     * Should be called from INIT, START, or WALK_TO_COURSE states
     */
    public void checkLootingBagOnStartup() {
        // Only check once per script run
        if (hasCheckedLootingBagOnStartup) {
            return;
        }
        
        if (!Rs2Inventory.hasItem(LOOTING_BAG_OPEN_ID)) {
            hasCheckedLootingBagOnStartup = true; // Mark as checked even if no bag
            return; // No open looting bag to check
        }
        
        Microbot.log("[WildernessAgility] Checking looting bag for initial sync...");
        waitingForLootingBagSync = true;
        hasCheckedLootingBagOnStartup = true;
        
        try {
            // Right-click looting bag and select "Check"
            Rs2Inventory.interact(LOOTING_BAG_OPEN_ID, "Check");
            
            // Wait for container to load
            sleepUntil(() -> !waitingForLootingBagSync, 3000);
            
            // Close the looting bag interface
            Rs2Keyboard.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
            sleep(300); // Wait for interface to close
            
            // Ensure we're on the inventory tab
            Rs2Tab.switchTo(InterfaceTab.INVENTORY);
            sleep(200);
            
            Microbot.log("[WildernessAgility] Looting bag interface closed, inventory refreshed");
        } catch (NullPointerException e) {
            // Known issue: Items with null action data in inventory can cause Rs2Inventory operations to crash
            Microbot.log("[WildernessAgility] Inventory error during looting bag check - will retry next cycle");
            waitingForLootingBagSync = false;
            hasCheckedLootingBagOnStartup = false; // Allow retry
            
            // Try to close any open interface just in case
            try {
                Rs2Keyboard.keyPress(java.awt.event.KeyEvent.VK_ESCAPE);
                sleep(300);
            } catch (Exception ignored) {}
        }
    }
}
