package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.depositbox.Rs2DepositBox;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Condition-driven Microbot State Machine bundled into every generated standalone plugin JAR.
 * Evaluates live OSRS game state every tick (gear/Inventory Setup, food/inputs/inventory full,
 * distance from bank/work zone, ground loot, and break handler safety) so scripts resume cleanly
 * from anywhere — start at bank, start at spot, or recover after disconnects and breaks.
 */
public class GeneratedScriptTemplate extends Script
{
    private static final Logger log = LoggerFactory.getLogger(GeneratedScriptTemplate.class);
    private static final int MAX_RETRIES = 4;

    public enum State
    {
        WAITING_FOR_LOGIN("Waiting for login"),
        PAUSED("Paused"),
        START_ONCE("Starting Up"),
        GEAR_UP("Gearing Up"),
        RETURN_TO_BANK("Returning to Bank"),
        BANK_AND_RESUPPLY("Banking & Resupply"),
        TRAVEL_TO_WORK("Traveling to Spot"),
        LOOT("Looting"),
        DROP_INVENTORY("Dropping Items"),
        WORK("Working");

        private final String displayName;

        State(String displayName)
        {
            this.displayName = displayName;
        }

        public String getDisplayName()
        {
            return displayName;
        }
    }

    private volatile GeneratedBlueprintModels.Blueprint blueprint;
    private volatile GeneratedBlueprintModels.StateMachine sm;
    private volatile List<GeneratedBlueprintModels.Step> onStartSteps = new ArrayList<>();
    private volatile List<GeneratedBlueprintModels.Step> travelToWorkSteps = new ArrayList<>();
    private volatile List<GeneratedBlueprintModels.Step> workSteps = new ArrayList<>();
    private volatile List<GeneratedBlueprintModels.Step> returnToBankSteps = new ArrayList<>();
    private volatile List<GeneratedBlueprintModels.Step> bankSteps = new ArrayList<>();

    private volatile GeneratedWalkerCoordinator walker;
    private volatile GeneratedHumanizer humanizer;
    private volatile GeneratedStepExecutor executor;
    private volatile GeneratedConfigTemplate config;

    private volatile State activeState = State.WORK;
    private volatile boolean startOnceCompleted;
    private volatile boolean initialGearChecked;
    private volatile boolean bankingInProgress;
    private volatile boolean sequentialAligned;

    private volatile long startedAtMs;
    private volatile int stateStepIndex;
    private volatile int completedLoops;
    private volatile int consecutiveRetries;
    private volatile String status = "Idle";
    private volatile String currentStepLabel = "-";
    private volatile String nextStepLabel = "-";
    private volatile WorldPoint activeTargetTile;
    private volatile String activeTargetLabel = "";

    private final Map<Skill, Integer> startSkillXp = new LinkedHashMap<>();
    private final Set<String> runtimeGatheredItems = new LinkedHashSet<>();
    private Map<String, Integer> lastWorkInventoryCounts;
    private int consecutiveEmptyPowerDrops;
    private volatile boolean preserveTerminalStatus;

    public boolean run(GeneratedBlueprintModels.Blueprint bp, GeneratedConfigTemplate cfg)
    {
        this.blueprint = bp;
        this.config = cfg;
        this.sm = (bp != null && bp.stateMachine != null) ? bp.stateMachine : new GeneratedBlueprintModels.StateMachine();
        this.walker = new GeneratedWalkerCoordinator(this, cfg);
        this.humanizer = new GeneratedHumanizer(cfg);
        this.executor = new GeneratedStepExecutor(this, cfg, walker, humanizer);

        this.onStartSteps = collectEnabledSteps(bp == null ? null : bp.onStartSteps);
        this.travelToWorkSteps = collectEnabledSteps(sm.travelToWorkSteps);
        this.workSteps = collectEnabledSteps(bp == null ? null : bp.steps);
        this.returnToBankSteps = collectEnabledSteps(sm.returnToBankSteps);
        this.bankSteps = collectEnabledSteps(sm.bankSteps);

        // Backwards compatibility if a legacy v2 blueprint populated whenFullSteps only
        if (this.bankSteps.isEmpty() && bp != null && bp.whenFullSteps != null && !bp.whenFullSteps.isEmpty())
        {
            this.bankSteps = collectEnabledSteps(bp.whenFullSteps);
            this.sm.hasBanking = !this.bankSteps.isEmpty();
        }

        if (onStartSteps.isEmpty() && travelToWorkSteps.isEmpty() && workSteps.isEmpty() && bankSteps.isEmpty())
        {
            log.warn("Generated script has no enabled steps to execute.");
            return false;
        }

        this.activeState = State.WORK;
        this.startOnceCompleted = onStartSteps.isEmpty();
        this.initialGearChecked = false;
        this.bankingInProgress = false;
        this.sequentialAligned = false;
        this.startedAtMs = System.currentTimeMillis();
        this.stateStepIndex = 0;
        this.completedLoops = 0;
        this.consecutiveRetries = 0;
        this.status = "Starting";
        this.activeTargetTile = null;
        this.activeTargetLabel = "";
        this.startSkillXp.clear();
        this.runtimeGatheredItems.clear();
        this.lastWorkInventoryCounts = null;
        this.consecutiveEmptyPowerDrops = 0;
        this.preserveTerminalStatus = false;

        humanizer.start(bp);
        captureStartingXp(bp);
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(this::tickLoop, 0, 250, TimeUnit.MILLISECONDS);
        return true;
    }

    ScheduledFuture<?> getMainFuture()
    {
        return mainScheduledFuture;
    }

    boolean hasWhenFullLane()
    {
        return sm != null && (sm.hasBanking || !bankSteps.isEmpty() || !returnToBankSteps.isEmpty());
    }

    boolean isBankSuppliedProcessingMode()
    {
        return sm != null && "PROCESS_BANK".equals(sm.archetype);
    }

    boolean isRepeatingGatherOrCombatMode()
    {
        if (sm == null || sm.archetype == null) return false;
        return "COMBAT_LOOT_BANK".equals(sm.archetype)
                || "GATHER_BANK".equals(sm.archetype)
                || "GATHER_DROP".equals(sm.archetype);
    }

    boolean isRequiredInputItem(String itemName)
    {
        return sm != null && GeneratedDropSafety.matchesAnyItemName(itemName, sm.requiredInputItems);
    }

    boolean shouldStopWhenInventoryFull()
    {
        if (sm == null || sm.hasBanking || "GATHER_DROP".equals(sm.archetype))
        {
            return false;
        }
        return sm.stopWhenInventoryFull || "GATHER_BANK".equals(sm.archetype);
    }

    boolean isBuryingBones()
    {
        if (workSteps == null) return false;
        for (GeneratedBlueprintModels.Step s : workSteps)
        {
            if (s == null || !s.enabled) continue;
            if ("LOOT_AREA".equals(s.type) && s.buryLootedBones)
            {
                return true;
            }
            if ("INVENTORY_INTERACT".equals(s.type)
                    && s.action != null && "Bury".equalsIgnoreCase(s.action.trim())
                    && GeneratedDropSafety.isBoneItem(s.targetName))
            {
                return true;
            }
        }
        return false;
    }

    private boolean hasGatheringWorkStep()
    {
        if (workSteps == null) return false;
        for (GeneratedBlueprintModels.Step s : workSteps)
        {
            if (s != null && s.enabled && GeneratedDropSafety.isGatheringStep(s.type, s.action, s.targetName))
            {
                return true;
            }
        }
        return false;
    }

    private String configuredProtectedFoodName()
    {
        return (config != null && config.enableAutoEat() && config.foodName() != null)
                ? config.foodName().trim() : "";
    }

    private String configuredProtectedPrayerPotName()
    {
        return (config != null && config.enableAutoPrayer() && config.prayerPotionName() != null)
                ? config.prayerPotionName().trim() : "";
    }

    List<String> bankWithdrawnItemNames()
    {
        return GeneratedDropSafety.collectBankWithdrawnItems(
                bankSteps,
                blueprint == null ? null : blueprint.whenFullSteps,
                sm == null ? null : sm.bankWithdrawnItems);
    }

    List<String> effectiveDropItemNames()
    {
        if (sm == null || sm.dropItemNames == null || sm.dropItemNames.isEmpty())
        {
            return new ArrayList<>();
        }
        return GeneratedDropSafety.filterDropItemNames(
                sm.dropItemNames,
                configuredProtectedFoodName(),
                configuredProtectedPrayerPotName(),
                sm.keepToolItems,
                sm.requiredInputItems,
                bankWithdrawnItemNames(),
                isBuryingBones());
    }

    List<String> excludedLootItemNames()
    {
        List<String> excluded = new ArrayList<>(effectiveDropItemNames());
        if (sm != null && sm.excludeLootItemNames != null)
        {
            for (String item : sm.excludeLootItemNames)
            {
                if (item != null && !item.trim().isEmpty()
                        && !GeneratedDropSafety.matchesAnyItemName(item, excluded))
                {
                    excluded.add(item.trim());
                }
            }
        }
        return excluded;
    }

    boolean isProtectedInventoryItem(Rs2ItemModel item)
    {
        return GeneratedDropSafety.isProtectedInventoryItem(
                item,
                configuredProtectedFoodName(),
                configuredProtectedPrayerPotName(),
                sm == null ? null : sm.keepToolItems,
                sm == null ? null : sm.requiredInputItems,
                bankWithdrawnItemNames(),
                isBuryingBones());
    }

    boolean isEligiblePowerDropItem(Rs2ItemModel item)
    {
        return GeneratedDropSafety.isEligiblePowerDropItem(
                item,
                effectiveDropItemNames(),
                sm == null ? null : sm.gatheredItemNames,
                runtimeGatheredItems,
                workSteps,
                configuredProtectedFoodName(),
                configuredProtectedPrayerPotName(),
                sm == null ? null : sm.keepToolItems,
                sm == null ? null : sm.requiredInputItems,
                bankWithdrawnItemNames(),
                isBuryingBones());
    }

    /** Package-private test hook for initializing script state without starting a scheduler thread. */
    void initStateForTest(GeneratedBlueprintModels.Blueprint bp, GeneratedConfigTemplate cfg)
    {
        this.blueprint = bp;
        this.config = cfg;
        this.sm = (bp != null && bp.stateMachine != null) ? bp.stateMachine : new GeneratedBlueprintModels.StateMachine();
        this.onStartSteps = collectEnabledSteps(bp == null ? null : bp.onStartSteps);
        this.travelToWorkSteps = collectEnabledSteps(sm.travelToWorkSteps);
        this.workSteps = collectEnabledSteps(bp == null ? null : bp.steps);
        this.returnToBankSteps = collectEnabledSteps(sm.returnToBankSteps);
        this.bankSteps = collectEnabledSteps(sm.bankSteps);
        if (this.bankSteps.isEmpty() && bp != null && bp.whenFullSteps != null && !bp.whenFullSteps.isEmpty())
        {
            this.bankSteps = collectEnabledSteps(bp.whenFullSteps);
        }
        this.runtimeGatheredItems.clear();
        this.lastWorkInventoryCounts = null;
        this.consecutiveEmptyPowerDrops = 0;
        this.preserveTerminalStatus = false;
    }

    void recordRuntimeGatheredItem(String itemName)
    {
        if (itemName != null && !itemName.trim().isEmpty()
                && !GeneratedDropSafety.matchesAnyItemName(itemName, runtimeGatheredItems))
        {
            runtimeGatheredItems.add(itemName.trim());
        }
    }

    /** True when the work loop itself cooks or processes gathered/looted items into food. */
    private boolean hasInLoopFoodProduction()
    {
        if (!isRepeatingGatherOrCombatMode()) return false;
        for (GeneratedBlueprintModels.Step s : workSteps)
        {
            if (s == null || !s.enabled) continue;
            if ("MAKE_ALL_DIALOG".equals(s.type) || "USE_ITEM_ON_OBJECT".equals(s.type))
            {
                String target = (s.targetName == null ? "" : s.targetName.toLowerCase(Locale.ROOT));
                String secondary = (s.secondaryItemName == null ? "" : s.secondaryItemName.toLowerCase(Locale.ROOT));
                String cond = (s.conditionItemName == null ? "" : s.conditionItemName.toLowerCase(Locale.ROOT));
                if (target.contains("range") || target.contains("fire") || target.contains("cooking")
                        || target.contains("raw ") || secondary.contains("raw ") || cond.contains("raw "))
                {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasRecordedBankWithdraw()
    {
        for (GeneratedBlueprintModels.Step s : bankSteps)
        {
            if (s != null && s.enabled && ("BANK_WITHDRAW".equals(s.type) || "BANK_WITHDRAW_LIST".equals(s.type)))
            {
                return true;
            }
        }
        return false;
    }

    private boolean canDeferMissingFoodForInLoopCooking()
    {
        if (config.useInventorySetup() || hasRecordedBankWithdraw() || !hasInLoopFoodProduction())
        {
            return false;
        }
        double hpPct = Rs2Player.getHealthPercentage();
        return hpPct <= 0 || hpPct > (config.eatAtHpPercent() + 10);
    }

    /**
     * Live OSRS state resolver evaluated on every tick.
     */
    private State resolveState()
    {
        String archetype = sm.archetype == null ? "SEQUENTIAL_ROUTE" : sm.archetype;
        boolean multiStage = "STAGE_PROGRESSION".equals(archetype);
        boolean sequential = multiStage || ("SEQUENTIAL_ROUTE".equals(archetype) && !sm.hasBanking);

        // 1. Continue an open bank/deposit-box transaction until finished
        if (bankingInProgress || Rs2Bank.isOpen() || Rs2DepositBox.isOpen())
        {
            return State.BANK_AND_RESUPPLY;
        }

        // 2. Optional Inventory Setup gear check on startup (only when checkbox is ON!)
        if (!initialGearChecked && config.useInventorySetup() && !Rs2Player.isInCombat())
        {
            if (executor.needsInventorySetupGear())
            {
                return State.GEAR_UP;
            }
            initialGearChecked = true;
        }

        // 3. One-time startup prefix (skip automatically if player is ALREADY at the work zone!)
        if (!startOnceCompleted && !onStartSteps.isEmpty())
        {
            if (sm.hasWorkAnchor() && isAtWorkZone())
            {
                startOnceCompleted = true;
            }
            else
            {
                return State.START_ONCE;
            }
        }

        // 4. Drop junk items (e.g. Burnt chicken, Bones recorded as dropped) before banking or when clutter builds up.
        //    Excludes food, potions, tools, required inputs, bank withdrawals, and bones when burying.
        if (!"GATHER_DROP".equals(archetype) && !multiStage && !Rs2Player.isInCombat())
        {
            List<String> effectiveDrops = effectiveDropItemNames();
            if (!effectiveDrops.isEmpty())
            {
                int dropCount = executor.countDropItems(effectiveDrops);
                if (dropCount >= 2 || (Rs2Inventory.isFull() && dropCount > 0))
                {
                    return State.DROP_INVENTORY;
                }
            }
        }

        // 5. Banking / Resupply trigger (live inventory, food, prayer, and input item evaluation)
        if (sm.hasBanking && needsBanking(archetype))
        {
            if (!returnToBankSteps.isEmpty() && isFarFromBank())
            {
                return State.RETURN_TO_BANK;
            }
            return State.BANK_AND_RESUPPLY;
        }

        // 6. Power-drop trigger (GATHER_DROP archetype)
        if ("GATHER_DROP".equals(archetype) && Rs2Inventory.isFull())
        {
            return State.DROP_INVENTORY;
        }

        // 7. Travel to activity zone when far away or on a different plane
        if (!sequential && sm.hasWorkAnchor() && !isAtWorkZone())
        {
            return State.TRAVEL_TO_WORK;
        }

        // 8. Live ground looting around the player's current position when not full or locked in combat
        if (!Rs2Inventory.isFull() && !Rs2Player.isInCombat() && shouldCheckLoot()
                && executor.hasGroundLootNearby(lootSearchCenter(), sm.lootRadius, excludedLootItemNames()))
        {
            return State.LOOT;
        }

        // 9. Core repeating activity
        return State.WORK;
    }

    private boolean needsBanking(String archetype)
    {
        String missing = missingSupply();
        if (missing != null)
        {
            if (!"food".equals(missing) || !canDeferMissingFoodForInLoopCooking())
            {
                return true;
            }
        }
        if ("PROCESS_BANK".equals(archetype))
        {
            if (sm.requiredInputItems != null && !sm.requiredInputItems.isEmpty())
            {
                return !executor.hasAllRequiredInputs(sm.requiredInputItems);
            }
            return Rs2Inventory.isEmpty();
        }
        // COMBAT_LOOT_BANK & GATHER_BANK -> bank when inventory is full!
        return Rs2Inventory.isFull();
    }

    private boolean shouldCheckLoot()
    {
        if (sm.hasLooting) return true;
        if (config.lootItemNames() != null && !config.lootItemNames().trim().isEmpty()) return true;
        return config.minLootGeValue() > 0;
    }

    private WorldPoint lootSearchCenter()
    {
        WorldPoint here = Rs2Player.getWorldLocation();
        return here != null ? here : workAnchorPoint();
    }

    private boolean isAtWorkZone()
    {
        WorldPoint anchor = workAnchorPoint();
        if (anchor == null) return true;
        WorldPoint here = Rs2Player.getWorldLocation();
        if (here == null) return true;
        if (here.getPlane() == anchor.getPlane() && here.distanceTo(anchor) <= Math.max(15, sm.workRadius))
        {
            return true;
        }
        for (GeneratedBlueprintModels.Step s : workSteps)
        {
            if (s != null && s.enabled && s.hasWorldAnchor() && s.worldPlane == here.getPlane())
            {
                WorldPoint stepPt = new WorldPoint(s.worldX, s.worldY, s.worldPlane);
                if (here.distanceTo(stepPt) <= 20)
                {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isFarFromBank()
    {
        WorldPoint here = Rs2Player.getWorldLocation();
        if (here == null) return false;
        WorldPoint bankPt = bankAnchorPoint();
        if (bankPt == null)
        {
            return isAtWorkZone();
        }
        return here.getPlane() != bankPt.getPlane() || here.distanceTo(bankPt) > 22;
    }

    private WorldPoint workAnchorPoint()
    {
        return sm != null && sm.hasWorkAnchor()
                ? new WorldPoint(sm.workAnchorX, sm.workAnchorY, sm.workAnchorPlane)
                : null;
    }

    private WorldPoint bankAnchorPoint()
    {
        if (!config.useNearestBank() && config.bankLocation() != null && config.bankLocation().getWorldPoint() != null)
        {
            return config.bankLocation().getWorldPoint();
        }
        if (sm != null && sm.hasBankAnchor())
        {
            return new WorldPoint(sm.bankAnchorX, sm.bankAnchorY, sm.bankAnchorPlane);
        }
        return null;
    }

    private void tickLoop()
    {
        try
        {
            if (!super.run() || !Microbot.isLoggedIn())
            {
                activeState = State.WAITING_FOR_LOGIN;
                status = activeState.getDisplayName();
                return;
            }
            if (Microbot.pauseAllScripts.get())
            {
                activeState = State.PAUSED;
                status = activeState.getDisplayName();
                return;
            }

            int limit = config.loopLimit();
            if (limit > 0 && completedLoops >= limit)
            {
                status = "Done (" + completedLoops + " loops)";
                Microbot.log("[" + getPluginTitle() + "] Reached loop limit (" + limit + "). Stopping cleanly.");
                shutdown();
                return;
            }

            // Reactive survival supervisor runs every tick (auto-eat, prayer pots, antifire/boosts, run energy)
            GeneratedStepExecutor.StepResult safety = executor.runSafetyChecks(sm.hasBanking);
            if (!isRunning()) return;
            if (safety.outcome == GeneratedStepExecutor.Outcome.STOP_SAFETY
                    || safety.outcome == GeneratedStepExecutor.Outcome.STOP_MISSING_SUPPLIES)
            {
                stopWithMessage(safety.message, safety.message);
                return;
            }
            if (safety.outcome == GeneratedStepExecutor.Outcome.TRIGGER_WHEN_FULL && sm.hasBanking)
            {
                bankingInProgress = false;
            }

            State resolved = resolveState();
            if (resolved != activeState)
            {
                activeState = resolved;
                stateStepIndex = 0;
                consecutiveRetries = 0;
                if (resolved != State.WORK)
                {
                    lastWorkInventoryCounts = null;
                }
                if (resolved != State.DROP_INVENTORY)
                {
                    consecutiveEmptyPowerDrops = 0;
                }
                if (resolved == State.WORK && "SEQUENTIAL_ROUTE".equals(sm.archetype) && !sequentialAligned)
                {
                    stateStepIndex = findNearestStepIndex(workSteps);
                    sequentialAligned = true;
                }
            }
            if (resolved != State.DROP_INVENTORY && resolved != State.BANK_AND_RESUPPLY
                    && resolved != State.RETURN_TO_BANK
                    && Rs2Inventory.isFull() && shouldStopWhenInventoryFull()
                    && executor.countDropItems(effectiveDropItemNames()) <= 0)
            {
                stopWithMessage("Inventory full (banking disabled)",
                        "inventory is full and banking is disabled.");
                return;
            }
            if (activeState == State.WORK && hasGatheringWorkStep())
            {
                observeWorkGatheredItems();
            }
            status = activeState.getDisplayName();

            switch (activeState)
            {
                case GEAR_UP:
                    runGearUpState();
                    break;
                case START_ONCE:
                    runStepListState(onStartSteps, false, () -> startOnceCompleted = true);
                    break;
                case RETURN_TO_BANK:
                    runStepListState(returnToBankSteps, false, () -> bankingInProgress = true);
                    break;
                case BANK_AND_RESUPPLY:
                    runBankState();
                    break;
                case TRAVEL_TO_WORK:
                    runTravelToWorkState();
                    break;
                case LOOT:
                    runLootState();
                    break;
                case DROP_INVENTORY:
                    runDropState();
                    break;
                case WORK:
                default:
                    runWorkState();
                    break;
            }
        }
        catch (Exception ex)
        {
            log.warn("Error in generated state machine tick: {}", ex.getMessage());
            status = "Recovering";
        }
    }

    private void runGearUpState()
    {
        currentStepLabel = "Gear Up (Inventory Setup)";
        nextStepLabel = sm.hasWorkAnchor() ? "Travel to Spot" : "Work";
        activeTargetTile = bankAnchorPoint();
        GeneratedStepExecutor.StepResult res = executor.executeGearUpSetup();
        handleNonStepResult(res, () -> initialGearChecked = true);
    }

    private void runBankState()
    {
        bankingInProgress = true;
        humanizer.setCombatBreakLock(false);

        if (config.useInventorySetup())
        {
            currentStepLabel = "Bank & Reload Setup";
            nextStepLabel = "Travel to Spot";
            activeTargetTile = bankAnchorPoint();
            GeneratedStepExecutor.StepResult res = executor.executeInventorySetupBankTrip();
            handleNonStepResult(res, () ->
            {
                initialGearChecked = true;
                finishBankTrip();
            });
            return;
        }

        // Unchecked 'Use Inventory Setup' -> keep worn gear and run recorded bank steps (or auto-deposit keeping tools)
        if (!bankSteps.isEmpty())
        {
            runStepListState(bankSteps, false, () ->
            {
                executor.closeBankIfOpenPublic();
                finishBankTrip();
            });
            return;
        }

        currentStepLabel = "Bank Loot (Keep Worn Gear)";
        nextStepLabel = "Travel to Spot";
        activeTargetTile = bankAnchorPoint();
        GeneratedStepExecutor.StepResult res = executor.executeAutoBankDepositKeepTools(sm.keepToolItems);
        handleNonStepResult(res, this::finishBankTrip);
    }

    /** Stops instead of banking forever when the trip did not bring the food or prayer potions that sent us here. */
    private void finishBankTrip()
    {
        bankingInProgress = false;
        completedLoops++;
        if (!Global.sleepUntil(() -> missingSupply() == null, 2000))
        {
            String missing = missingSupply();
            if (missing != null && (!"food".equals(missing) || !canDeferMissingFoodForInLoopCooking()))
            {
                status = "Out of " + missing;
                Microbot.log("[" + getPluginTitle() + "] Stopping: no " + missing + " in your inventory after banking."
                        + " Bring some, or turn off the option that uses it, then start again.");
                shutdown();
                return;
            }
        }
        humanizer.waitIfMicrobotBreakActive(this);
    }

    private String missingSupply()
    {
        if (config.enableAutoEat() && !executor.hasAnyConfiguredFood())
        {
            return "food";
        }
        if (config.enableAutoPrayer() && !executor.hasAnyConfiguredPrayerPotion())
        {
            return "prayer potions";
        }
        return null;
    }

    private void runTravelToWorkState()
    {
        if (!travelToWorkSteps.isEmpty())
        {
            runStepListState(travelToWorkSteps, false, () ->
            {
                if (sm.hasWorkAnchor() && !isAtWorkZone())
                {
                    walker.walkTo(humanizer.jitterWalkableTile(workAnchorPoint()), 4);
                }
            });
            return;
        }

        WorldPoint anchor = workAnchorPoint();
        if (anchor != null)
        {
            currentStepLabel = "Walk to Activity Spot";
            nextStepLabel = workSteps.isEmpty() ? "Work" : workSteps.get(0).displayLabel();
            activeTargetTile = anchor;
            activeTargetLabel = currentStepLabel;
            boolean arrived = walker.walkTo(humanizer.jitterWalkableTile(anchor), 4);
            if (!arrived)
            {
                consecutiveRetries++;
            }
            else
            {
                consecutiveRetries = 0;
            }
        }
    }

    void observeWorkGatheredItems()
    {
        Map<String, Integer> current = new LinkedHashMap<>();
        try
        {
            Rs2Inventory.items().forEach(item ->
            {
                if (item != null && item.getName() != null && !item.getName().trim().isEmpty()
                        && !isProtectedInventoryItem(item))
                {
                    String name = item.getName().trim();
                    current.merge(name, Math.max(1, item.getQuantity()), Integer::sum);
                }
            });
        }
        catch (Throwable ignored)
        {
            return;
        }
        if (lastWorkInventoryCounts != null)
        {
            for (Map.Entry<String, Integer> e : current.entrySet())
            {
                int prev = lastWorkInventoryCounts.getOrDefault(e.getKey(), 0);
                if (e.getValue() > prev)
                {
                    recordRuntimeGatheredItem(e.getKey());
                }
            }
        }
        lastWorkInventoryCounts = current;
    }

    private void stopWithMessage(String statusText, String logDetail)
    {
        this.preserveTerminalStatus = true;
        this.status = statusText;
        Microbot.log("[" + getPluginTitle() + "] Stopping: " + logDetail);
        shutdown();
    }

    private void runLootState()
    {
        WorldPoint center = lootSearchCenter();
        currentStepLabel = "Loot Ground Drops";
        nextStepLabel = workSteps.isEmpty() ? "Work" : workSteps.get(0).displayLabel();
        activeTargetTile = center;
        executor.executeLiveLoot(center, sm.lootRadius, excludedLootItemNames(), isBuryingBones());
    }

    private void runDropState()
    {
        currentStepLabel = "Drop Items";
        nextStepLabel = workSteps.isEmpty() ? "Work" : workSteps.get(0).displayLabel();
        if ("GATHER_DROP".equals(sm.archetype))
        {
            GeneratedStepExecutor.StepResult dropRes = executor.executePowerDropInventory();
            if (dropRes.outcome == GeneratedStepExecutor.Outcome.STOP_SAFETY
                    || dropRes.outcome == GeneratedStepExecutor.Outcome.STOP_MISSING_SUPPLIES)
            {
                stopWithMessage(dropRes.message, dropRes.message);
                return;
            }
            if (Rs2Inventory.isFull())
            {
                consecutiveEmptyPowerDrops++;
                if (consecutiveEmptyPowerDrops >= 2)
                {
                    stopWithMessage("Inventory full (nothing to drop)",
                            "inventory is full and no gathered or configured drop items could be dropped.");
                    return;
                }
            }
            else
            {
                consecutiveEmptyPowerDrops = 0;
                completedLoops++;
            }
        }
        else
        {
            executor.executeDropNamedItems(effectiveDropItemNames());
        }
    }

    private void runWorkState()
    {
        if (workSteps.isEmpty())
        {
            status = "Idle (no work steps)";
            return;
        }
        boolean multiStage = "STAGE_PROGRESSION".equals(sm.archetype);
        if (multiStage)
        {
            while (stateStepIndex < workSteps.size() && executor.isStageAlreadySatisfied(workSteps.get(stateStepIndex)))
            {
                stateStepIndex++;
            }
            if (stateStepIndex >= workSteps.size())
            {
                completedLoops++;
                status = "Completed all stages!";
                Microbot.log("[" + getPluginTitle() + "] Completed all " + workSteps.size() + " stages. Stopping cleanly.");
                shutdown();
                return;
            }
        }
        runStepListState(workSteps, true, () ->
        {
            if (sm.stopOnCompletion || multiStage)
            {
                completedLoops++;
                status = "Completed all stages!";
                Microbot.log("[" + getPluginTitle() + "] Completed all " + workSteps.size() + " stages. Stopping cleanly.");
                shutdown();
            }
            else if (!sm.hasBanking && !"GATHER_DROP".equals(sm.archetype))
            {
                completedLoops++;
            }
        });
    }

    private void runStepListState(
            List<GeneratedBlueprintModels.Step> list,
            boolean inWorkState,
            Runnable onSequenceCompleted)
    {
        if (list == null || list.isEmpty())
        {
            onSequenceCompleted.run();
            return;
        }
        if (stateStepIndex >= list.size())
        {
            stateStepIndex = 0;
        }

        GeneratedBlueprintModels.Step step = list.get(stateStepIndex);
        currentStepLabel = step.displayLabel();
        nextStepLabel = list.get((stateStepIndex + 1) % list.size()).displayLabel();
        updateTargetTile(step);

        GeneratedStepExecutor.StepResult res = executor.execute(step, inWorkState);
        if (!isRunning()) return;

        switch (res.outcome)
        {
            case SUCCESS:
                consecutiveRetries = 0;
                stateStepIndex++;
                if (stateStepIndex >= list.size())
                {
                    stateStepIndex = 0;
                    onSequenceCompleted.run();
                }
                break;

            case TRIGGER_WHEN_FULL:
                consecutiveRetries = 0;
                stateStepIndex = 0;
                // Next tick resolveState() immediately transitions to RETURN_TO_BANK / BANK_AND_RESUPPLY!
                break;

            case RETRY:
                consecutiveRetries++;
                status = activeState.getDisplayName() + " (retry " + consecutiveRetries + "/" + MAX_RETRIES + ")";
                if (consecutiveRetries >= MAX_RETRIES)
                {
                    log.warn("[{}] Step '{}' exceeded retries ({}); re-evaluating state.",
                            getPluginTitle(), step.displayLabel(), res.message);
                    consecutiveRetries = 0;
                    if (inWorkState && "SEQUENTIAL_ROUTE".equals(sm.archetype))
                    {
                        stateStepIndex = findNearestStepIndex(workSteps);
                    }
                    else
                    {
                        stateStepIndex = 0;
                        bankingInProgress = false;
                    }
                }
                break;

            case STOP_MISSING_SUPPLIES:
            case STOP_SAFETY:
                stopWithMessage(res.message, res.message);
                break;
        }
    }

    private void handleNonStepResult(GeneratedStepExecutor.StepResult res, Runnable onSuccess)
    {
        if (!isRunning()) return;
        switch (res.outcome)
        {
            case SUCCESS:
                consecutiveRetries = 0;
                onSuccess.run();
                break;
            case RETRY:
                consecutiveRetries++;
                if (consecutiveRetries >= MAX_RETRIES)
                {
                    consecutiveRetries = 0;
                    bankingInProgress = false;
                }
                break;
            case STOP_MISSING_SUPPLIES:
            case STOP_SAFETY:
                stopWithMessage(res.message, res.message);
                break;
            default:
                break;
        }
    }

    private int findNearestStepIndex(List<GeneratedBlueprintModels.Step> steps)
    {
        if (steps == null || steps.size() <= 1) return 0;
        WorldPoint here = Rs2Player.getWorldLocation();
        if (here == null) return 0;
        int bestIdx = 0;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < steps.size(); i++)
        {
            GeneratedBlueprintModels.Step s = steps.get(i);
            if (!s.hasWorldAnchor() || s.worldPlane != here.getPlane()) continue;
            int d = here.distanceTo(new WorldPoint(s.worldX, s.worldY, s.worldPlane));
            if (d < bestDist)
            {
                bestDist = d;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    @Override
    public void shutdown()
    {
        activeTargetTile = null;
        activeTargetLabel = "";
        bankingInProgress = false;
        if (walker != null) walker.cancelActiveRoute();
        if (humanizer != null) humanizer.shutdown();
        if (!preserveTerminalStatus && status != null && !status.startsWith("Done") && !status.startsWith("Out of"))
        {
            status = "Stopped";
        }
        super.shutdown();
    }

    private static List<GeneratedBlueprintModels.Step> collectEnabledSteps(List<GeneratedBlueprintModels.Step> source)
    {
        List<GeneratedBlueprintModels.Step> enabled = new ArrayList<>();
        if (source != null)
        {
            for (GeneratedBlueprintModels.Step s : source)
            {
                if (s != null && s.enabled) enabled.add(s);
            }
        }
        return enabled;
    }

    private void captureStartingXp(GeneratedBlueprintModels.Blueprint bp)
    {
        if (bp == null || bp.trackedSkills == null || Microbot.getClient() == null) return;
        Microbot.getClientThread().invokeLater(() ->
        {
            if (Microbot.getClient() == null) return;
            for (String skillName : bp.trackedSkills)
            {
                try
                {
                    Skill skill = Skill.valueOf(skillName.trim().toUpperCase(Locale.ROOT));
                    startSkillXp.put(skill, Microbot.getClient().getSkillExperience(skill));
                }
                catch (IllegalArgumentException ignored)
                {
                }
            }
        });
    }

    private void updateTargetTile(GeneratedBlueprintModels.Step step)
    {
        if (step != null && step.hasWorldAnchor())
        {
            activeTargetTile = new WorldPoint(step.worldX, step.worldY, step.worldPlane);
            activeTargetLabel = step.displayLabel();
        }
        else
        {
            activeTargetTile = null;
            activeTargetLabel = "";
        }
    }

    private List<GeneratedBlueprintModels.Step> currentDisplayList()
    {
        if (activeState == State.START_ONCE) return onStartSteps;
        if (activeState == State.TRAVEL_TO_WORK) return travelToWorkSteps;
        if (activeState == State.RETURN_TO_BANK) return returnToBankSteps;
        if (activeState == State.BANK_AND_RESUPPLY) return bankSteps;
        return workSteps;
    }

    public String getPluginTitle() { return blueprint == null ? "Recorded Script" : blueprint.displayTitle(); }
    public String getStatus() { return status; }
    public String getPhaseName() { return activeState == null ? "Working" : activeState.getDisplayName(); }
    public String getWalkerLabel() { return walker == null ? "Rs2Walker" : walker.getWalkerModeLabel(); }
    public String getHumanizerLabel() { return humanizer == null ? "Natural" : humanizer.getStatusLabel(); }
    public int getCurrentStepNumber()
    {
        List<GeneratedBlueprintModels.Step> list = currentDisplayList();
        return list.isEmpty() ? 1 : Math.min(stateStepIndex + 1, list.size());
    }
    public int getTotalSteps()
    {
        List<GeneratedBlueprintModels.Step> list = currentDisplayList();
        return Math.max(1, list.size());
    }
    public String getCurrentStepLabel() { return currentStepLabel; }
    public String getNextStepLabel() { return nextStepLabel; }
    public int getCompletedLoops() { return completedLoops; }
    public long getElapsedMs() { return startedAtMs <= 0 ? 0L : Math.max(0L, System.currentTimeMillis() - startedAtMs); }

    public String getRuntimeDisplay()
    {
        long secs = getElapsedMs() / 1000L;
        return String.format("%02d:%02d:%02d", secs / 3600L, (secs % 3600L) / 60L, secs % 60L);
    }

    public int getLoopsPerHour()
    {
        long ms = getElapsedMs();
        if (ms < 5000L || completedLoops <= 0) return 0;
        return (int) Math.round(completedLoops * 3_600_000.0 / ms);
    }

    public Skill getPrimarySkill()
    {
        for (Skill skill : startSkillXp.keySet()) return skill;
        return null;
    }

    public int getPrimarySkillXpGained()
    {
        Skill skill = getPrimarySkill();
        if (skill == null || Microbot.getClient() == null) return 0;
        return Math.max(0, Microbot.getClient().getSkillExperience(skill) - startSkillXp.getOrDefault(skill, 0));
    }

    public int getPrimarySkillXpPerHour()
    {
        long ms = getElapsedMs();
        int gained = getPrimarySkillXpGained();
        if (ms < 5000L || gained <= 0) return 0;
        return (int) Math.round(gained * 3_600_000.0 / ms);
    }

    public WorldPoint getActiveTargetTile() { return activeTargetTile; }
    public String getActiveTargetLabel() { return activeTargetLabel; }
}
