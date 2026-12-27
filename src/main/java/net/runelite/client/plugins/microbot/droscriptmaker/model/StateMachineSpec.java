package net.runelite.client.plugins.microbot.droscriptmaker.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Condition-driven State Machine compiled from one or more [Dro] Recorder sessions.
 * Drives live tick-by-tick state resolution (GEAR_UP / RETURN_TO_BANK / BANK_AND_RESUPPLY /
 * TRAVEL_TO_WORK / LOOT / DROP_INVENTORY / START_ONCE / WORK) inside generated plugin JARs.
 */
public class StateMachineSpec
{
    public boolean enabled = true;
    public ScriptArchetype archetype = ScriptArchetype.SEQUENTIAL_ROUTE;

    public int workAnchorX = -1;
    public int workAnchorY = -1;
    public int workAnchorPlane = 0;
    public int workRadius = 15;

    public int bankAnchorX = -1;
    public int bankAnchorY = -1;
    public int bankAnchorPlane = 0;

    public boolean hasBanking = false;
    public boolean hasLooting = false;
    public boolean stopOnCompletion = false;
    public int lootRadius = 12;

    /** Input items consumed by WORK steps (missing any triggers BANK_AND_RESUPPLY in PROCESS_BANK). */
    public List<String> requiredInputItems = new ArrayList<>();

    /** Tools/equipment/items kept during auto-deposit in worn-gear mode. */
    public List<String> keepToolItems = new ArrayList<>();

    /** Gathered items dropped when inventory fills in GATHER_DROP mode. */
    public List<String> dropItemNames = new ArrayList<>();

    /** Diagnostics: reactive survival clicks automatically moved from steps into the supervisor. */
    public int strippedReactiveEatClicks = 0;
    public int strippedReactivePotionClicks = 0;

    /** Steps executed when transitioning from bank/elsewhere to the work zone. */
    public List<ScriptStep> travelToWorkSteps = new ArrayList<>();

    /** Steps executed when leaving the work zone to reach the bank (e.g. teleport jewellery/tab). */
    public List<ScriptStep> returnToBankSteps = new ArrayList<>();

    /** Recorded banking steps executed inside BANK_AND_RESUPPLY (when not using Inventory Setup). */
    public List<ScriptStep> bankSteps = new ArrayList<>();

    public boolean hasWorkAnchor()
    {
        return workAnchorX > 0 && workAnchorY > 0;
    }

    public boolean hasBankAnchor()
    {
        return bankAnchorX > 0 && bankAnchorY > 0;
    }
}
