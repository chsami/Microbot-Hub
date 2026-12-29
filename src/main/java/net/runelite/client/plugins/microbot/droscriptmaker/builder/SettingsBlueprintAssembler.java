package net.runelite.client.plugins.microbot.droscriptmaker.builder;

import java.util.ArrayList;
import java.util.List;
import net.runelite.client.plugins.microbot.droscriptmaker.catalog.LocationCatalog;
import net.runelite.client.plugins.microbot.droscriptmaker.catalog.PresetBlockLibrary;
import net.runelite.client.plugins.microbot.droscriptmaker.model.HumanizationLevel;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptArchetype;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;

/**
 * Pure, UI-free assembler that applies the user's native plugin Settings directly onto an
 * analyzed [Dro] Recorder blueprint — wiring Inventory Setup vs. worn gear, bank selection,
 * automatic Rs2Walker / Efficient Walker routing, looting, and bank-when-full fallback.
 */
public final class SettingsBlueprintAssembler
{
    public static final class UserOptions
    {
        public String scriptName = "";
        public String author = "droplugins";
        public boolean useInventorySetup = false; // false = use currently worn gear
        public String inventorySetupName = "";
        public boolean useNearestBank = true;
        public BankLocation bankLocation = BankLocation.GRAND_EXCHANGE;
        public boolean useEfficientWalker = true;
        public boolean humanLikeBehavior = true;
        public boolean enableAutoEat = false;
        public String foodName = "Lobster";
        public int eatAtHpPercent = 55;
        public String lootItemNames = "";
        public int minLootGeValue = 0;
        public boolean autoBankWhenFull = true;
        public boolean enableAutoPotions = false;
        public boolean enableAutoPrayer = false;
        public int loopLimit = 0;
    }

    private SettingsBlueprintAssembler()
    {
    }

    public static ScriptBlueprint apply(ScriptBlueprint analyzed, UserOptions opt)
    {
        if (analyzed == null)
        {
            return new ScriptBlueprint();
        }
        UserOptions o = opt == null ? new UserOptions() : opt;

        if (o.scriptName != null && !o.scriptName.trim().isEmpty())
        {
            analyzed.pluginName = o.scriptName.trim();
        }
        if (o.author != null && !o.author.trim().isEmpty())
        {
            analyzed.author = o.author.trim();
        }

        // 1. Gear mode: Inventory Setup vs. currently worn gear
        analyzed.defaults.useInventorySetup = o.useInventorySetup;
        analyzed.defaults.inventorySetupName = o.inventorySetupName == null ? "" : o.inventorySetupName.trim();

        // 2. Bank choice
        analyzed.defaults.useNearestBank = o.useNearestBank;
        String bankEnum = o.useNearestBank
                ? "NEAREST"
                : (o.bankLocation == null ? "GRAND_EXCHANGE" : o.bankLocation.name());
        analyzed.defaults.bankLocationName = bankEnum;

        // 3. Walking & humanization (walking always uses built-in Rs2Walker or Efficient Walker)
        analyzed.defaults.useEfficientWalker = o.useEfficientWalker;
        analyzed.defaults.humanizationLevel = o.humanLikeBehavior ? HumanizationLevel.NATURAL : HumanizationLevel.OFF;
        analyzed.defaults.loopLimit = Math.max(0, o.loopLimit);

        // 4. Food, potions, prayer & loot
        analyzed.defaults.enableAutoEat = o.enableAutoEat;
        analyzed.defaults.foodName = o.foodName == null ? "" : o.foodName.trim();
        analyzed.defaults.eatAtHpPercent = Math.max(10, Math.min(95, o.eatAtHpPercent));
        analyzed.defaults.enableAutoPotions = o.enableAutoPotions;
        analyzed.defaults.enableAutoPrayer = o.enableAutoPrayer;
        analyzed.defaults.lootItemNames = o.lootItemNames == null ? "" : o.lootItemNames.trim();
        analyzed.defaults.minLootGeValue = Math.max(0, o.minLootGeValue);

        // 5. Auto-wire Start-phase Gear Up ONLY when user checked 'Use Inventory Setup'
        if (o.useInventorySetup && !hasStepType(analyzed, StepActionType.GEAR_UP_INVENTORY_SETUP))
        {
            PresetBlockLibrary.PresetBlock gearUp = PresetBlockLibrary.findById("gear_up_setup");
            if (gearUp != null)
            {
                ScriptStep s = gearUp.createStep();
                s.inventorySetupName = analyzed.defaults.inventorySetupName;
                s.bankLocationName = bankEnum;
                s.label = analyzed.defaults.inventorySetupName.isEmpty()
                        ? "Gear Up (Inventory Setup)"
                        : "Gear Up (" + analyzed.defaults.inventorySetupName + ")";
                analyzed.onStartSteps.add(0, s);
            }
        }

        // 6. Enable live LOOT state if user configured loot items or GP value
        boolean wantsLoot = !analyzed.defaults.lootItemNames.isEmpty() || analyzed.defaults.minLootGeValue > 0;
        if (wantsLoot)
        {
            analyzed.stateMachine.hasLooting = true;
        }

        // 7. Auto-enable BANK_AND_RESUPPLY state when full if user checked autoBankWhenFull and recording didn't already bank
        //    (power-drop recordings keep dropping; multi-stage / quest progressions must never abort to bank)
        if (o.autoBankWhenFull && !analyzed.stateMachine.hasBanking && !hasAnyBankingStep(analyzed) && hasGatherOrCombatStep(analyzed)
                && analyzed.stateMachine.archetype != ScriptArchetype.GATHER_DROP
                && analyzed.stateMachine.archetype != ScriptArchetype.STAGE_PROGRESSION)
        {
            analyzed.stateMachine.hasBanking = true;
            PresetBlockLibrary.PresetBlock bankPreset = PresetBlockLibrary.findById("bank_and_deposit");
            if (bankPreset != null)
            {
                ScriptStep s = bankPreset.createStep();
                s.bankLocationName = bankEnum;
                s.inventorySetupName = analyzed.defaults.inventorySetupName;
                s.reloadInventorySetupAtBank = o.useInventorySetup;
                s.label = "Bank At " + LocationCatalog.formatBankName(bankEnum);
                s.keepItemNames.addAll(itemsToKeepWhenBanking(analyzed));
                analyzed.whenFullSteps.add(s);
            }
        }

        // Keep any existing Bank At Location steps aligned with the user's Inventory Setup toggle & bank
        for (ScriptStep s : analyzed.whenFullSteps)
        {
            if (s.type == StepActionType.BANK_AT_LOCATION)
            {
                s.bankLocationName = bankEnum;
                s.inventorySetupName = analyzed.defaults.inventorySetupName;
                s.reloadInventorySetupAtBank = o.useInventorySetup;
            }
        }

        return analyzed;
    }

    /** Tools seen in the recording plus the enabled food and prayer potion, so an added bank trip never deposits them. */
    private static List<String> itemsToKeepWhenBanking(ScriptBlueprint bp)
    {
        List<String> keep = new ArrayList<>(bp.stateMachine.keepToolItems);
        if (bp.defaults.enableAutoEat && !bp.defaults.foodName.isEmpty())
        {
            keep.add(bp.defaults.foodName);
        }
        if (bp.defaults.enableAutoPrayer && bp.defaults.prayerPotionName != null && !bp.defaults.prayerPotionName.trim().isEmpty())
        {
            keep.add(bp.defaults.prayerPotionName.trim());
        }
        return keep;
    }

    private static boolean hasStepType(ScriptBlueprint bp, StepActionType type)
    {
        for (ScriptStep s : bp.onStartSteps) if (s.type == type) return true;
        for (ScriptStep s : bp.steps) if (s.type == type) return true;
        for (ScriptStep s : bp.whenFullSteps) if (s.type == type) return true;
        return false;
    }

    private static boolean hasAnyLootStep(ScriptBlueprint bp)
    {
        return hasStepType(bp, StepActionType.LOOT_AREA) || hasStepType(bp, StepActionType.LOOT_GROUND_ITEM);
    }

    private static boolean hasAnyBankingStep(ScriptBlueprint bp)
    {
        return hasStepType(bp, StepActionType.BANK_OPEN)
                || hasStepType(bp, StepActionType.BANK_AT_LOCATION)
                || hasStepType(bp, StepActionType.DEPOSIT_BOX_OPEN);
    }

    private static boolean hasGatherOrCombatStep(ScriptBlueprint bp)
    {
        for (ScriptStep s : bp.steps)
        {
            if (s.type == StepActionType.INTERACT_NPC
                    || s.type == StepActionType.INTERACT_OBJECT
                    || s.type == StepActionType.LOOT_AREA
                    || s.type == StepActionType.LOOT_GROUND_ITEM)
            {
                return true;
            }
        }
        return false;
    }
}
