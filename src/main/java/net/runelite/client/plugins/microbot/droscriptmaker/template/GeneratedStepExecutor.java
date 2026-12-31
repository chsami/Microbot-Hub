package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.inventorysetups.MInventorySetupsPlugin;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.depositbox.Rs2DepositBox;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Rs2Spells;
import net.runelite.client.plugins.microbot.util.misc.Rs2Potion;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import net.runelite.client.plugins.microbot.util.security.Login;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Full-featured Microbot 2.6.80 execution engine bundled inside every generated JAR.
 * Executes all recorded actions + all 12 everyday presets with Efficient Walker routing,
 * native InventorySetups, smart area looting, potion maintenance, and 4-layer humanization.
 */
public final class GeneratedStepExecutor
{
    private static final Logger log = LoggerFactory.getLogger(GeneratedStepExecutor.class);

    public enum Outcome
    {
        SUCCESS,
        RETRY,
        TRIGGER_WHEN_FULL,
        STOP_MISSING_SUPPLIES,
        STOP_SAFETY
    }

    public static final class StepResult
    {
        public final Outcome outcome;
        public final String message;

        private StepResult(Outcome outcome, String message)
        {
            this.outcome = outcome;
            this.message = message;
        }

        public static StepResult ok() { return new StepResult(Outcome.SUCCESS, ""); }
        public static StepResult retry(String reason) { return new StepResult(Outcome.RETRY, reason); }
        public static StepResult triggerWhenFull(String reason) { return new StepResult(Outcome.TRIGGER_WHEN_FULL, reason); }
        public static StepResult missingSupplies(String reason) { return new StepResult(Outcome.STOP_MISSING_SUPPLIES, reason); }
        public static StepResult safetyStop(String reason) { return new StepResult(Outcome.STOP_SAFETY, reason); }
    }

    private final GeneratedScriptTemplate script;
    private final GeneratedConfigTemplate config;
    private final GeneratedWalkerCoordinator walker;
    private final GeneratedHumanizer humanizer;

    public GeneratedStepExecutor(
            GeneratedScriptTemplate script,
            GeneratedConfigTemplate config,
            GeneratedWalkerCoordinator walker,
            GeneratedHumanizer humanizer)
    {
        this.script = script;
        this.config = config;
        this.walker = walker;
        this.humanizer = humanizer;
    }

    public StepResult runSafetyChecks(boolean allowBankTrigger)
    {
        if (!script.isRunning() || Microbot.pauseAllScripts.get())
        {
            return StepResult.ok();
        }

        if (Rs2Player.getRunEnergy() >= 30)
        {
            Rs2Player.toggleRunEnergy(true);
        }

        // Auto-eat food
        if (config.enableAutoEat())
        {
            double hpPct = Rs2Player.getHealthPercentage();
            if (hpPct > 0 && hpPct <= config.eatAtHpPercent())
            {
                String food = config.foodName() == null ? "" : config.foodName().trim();
                boolean ate = false;
                if (!food.isEmpty() && Rs2Inventory.contains(food))
                {
                    ate = Rs2Inventory.interact(food, "Eat");
                }
                if (!ate)
                {
                    ate = Rs2Player.eatAt(config.eatAtHpPercent());
                }
                if (ate)
                {
                    Global.sleep(550, 850);
                }
                else
                {
                    if (allowBankTrigger && script.hasWhenFullLane())
                    {
                        return StepResult.triggerWhenFull("Out of food — returning to bank");
                    }
                    if (hpPct <= 28.0)
                    {
                        return StepResult.safetyStop("Low HP (" + Math.round(hpPct) + "%) and no food found.");
                    }
                }
            }
        }

        // Auto-prayer potions
        if (config.enableAutoPrayer())
        {
            int maxPrayer = Microbot.getClient().getRealSkillLevel(Skill.PRAYER);
            int curPrayer = Microbot.getClient().getBoostedSkillLevel(Skill.PRAYER);
            if (maxPrayer > 0 && (curPrayer * 100.0 / maxPrayer) <= config.drinkPrayerAtPercent())
            {
                String potPrefix = config.prayerPotionName() == null ? "" : config.prayerPotionName().trim().toLowerCase(Locale.ROOT);
                Rs2ItemModel pot = findInventoryByPrefix(potPrefix.isEmpty() ? "prayer potion" : potPrefix);
                if (pot == null)
                {
                    pot = findInventoryFromList(Rs2Potion.getPrayerPotionsVariants());
                }
                if (pot != null)
                {
                    Rs2Inventory.interact(pot, "Drink");
                    Global.sleep(550, 850);
                }
                else if (allowBankTrigger && script.hasWhenFullLane())
                {
                    return StepResult.triggerWhenFull("Out of prayer potions — returning to bank");
                }
            }
        }

        // Auto-potions (stamina / combat / antifire when enabled globally)
        if (config.enableAutoPotions() && !Rs2Bank.isOpen())
        {
            drinkNeededBoostsIfInInventory();
        }

        return StepResult.ok();
    }

    public StepResult execute(GeneratedBlueprintModels.Step step, boolean inMainLoop)
    {
        if (step == null || !step.enabled)
        {
            return StepResult.ok();
        }

        StepResult safety = runSafetyChecks(inMainLoop);
        if (safety.outcome != Outcome.SUCCESS)
        {
            return safety;
        }

        boolean isCombatStep = "INTERACT_NPC".equals(step.type) && "Attack".equalsIgnoreCase(step.action);
        if (isCombatStep)
        {
            humanizer.setCombatBreakLock(true);
        }

        humanizer.onActiveInput();
        String waitCond = step.waitCondition == null ? "NONE" : step.waitCondition;

        if ("REPEAT_UNTIL_INVENTORY_FULL".equals(waitCond))
        {
            return executeRepeatUntilInventoryFull(step, inMainLoop);
        }
        if ("REPEAT_UNTIL_ITEM_DEPLETED".equals(waitCond))
        {
            return executeRepeatUntilDepleted(step, inMainLoop);
        }

        int reps = Math.max(1, step.repeatCount);
        for (int rep = 0; rep < reps && script.isRunning(); rep++)
        {
            int invCountBefore = Rs2Inventory.count();
            WorldPoint posBefore = Rs2Player.getWorldLocation();

            StepResult actionResult = dispatchOnce(step);
            if (actionResult.outcome != Outcome.SUCCESS)
            {
                return actionResult;
            }

            awaitPostCondition(step, invCountBefore, posBefore, inMainLoop);

            if (step.drainsDialogue || (step.dialogueOptions != null && !step.dialogueOptions.isEmpty()))
            {
                drainDialogue(step.dialogueOptions);
            }
            dismissQuestCompleteIfOpen();

            boolean isBankStep = step.type != null && step.type.startsWith("BANK_");
            humanizer.sleepAfterStep(step.delayAfterMs, isBankStep);
        }

        // If in Main Loop and user defined a Lane 3 (When Full / Need Supplies), trigger it automatically when full!
        if (inMainLoop && script.hasWhenFullLane() && Rs2Inventory.isFull()
                && ("LOOT_AREA".equals(step.type) || "LOOT_GROUND_ITEM".equals(step.type) || isCombatStep))
        {
            return StepResult.triggerWhenFull("Inventory full — running Bank / Resupply lane");
        }
        return StepResult.ok();
    }

    private StepResult executeRepeatUntilInventoryFull(GeneratedBlueprintModels.Step step, boolean inMainLoop)
    {
        long deadline = System.currentTimeMillis() + Math.max(step.timeoutMs, 180_000);
        int emptyAttempts = 0;

        while (script.isRunning() && !Microbot.pauseAllScripts.get())
        {
            if (Rs2Inventory.isFull())
            {
                if (step.powerDrop)
                {
                    script.observeWorkGatheredItems();
                    StepResult dropRes = powerDropGatheredItems(step);
                    if (dropRes.outcome == Outcome.STOP_SAFETY || dropRes.outcome == Outcome.STOP_MISSING_SUPPLIES)
                    {
                        return dropRes;
                    }
                    Global.sleep(300, 600);
                    if (Rs2Inventory.isFull())
                    {
                        return StepResult.safetyStop("Inventory full — no gathered or configured drop items to drop.");
                    }
                    continue;
                }
                return handleFullInventoryWithoutPowerDrop(
                        inMainLoop,
                        countDropItems(script.effectiveDropItemNames()) > 0);
            }
            if (System.currentTimeMillis() > deadline)
            {
                return StepResult.ok();
            }
            StepResult safety = runSafetyChecks(inMainLoop);
            if (safety.outcome != Outcome.SUCCESS)
            {
                return safety;
            }
            if (Rs2Dialogue.hasContinue())
            {
                Rs2Dialogue.clickContinue();
                Global.sleep(300, 550);
                continue;
            }
            if (Rs2Player.isMoving() || Rs2Player.isAnimating(1800))
            {
                humanizer.onIdleWaitTick();
                Global.sleep(350, 650);
                emptyAttempts = 0;
                continue;
            }

            humanizer.onActiveInput();
            StepResult res = dispatchOnce(step);
            if (res.outcome == Outcome.STOP_MISSING_SUPPLIES || res.outcome == Outcome.STOP_SAFETY
                    || res.outcome == Outcome.TRIGGER_WHEN_FULL)
            {
                return res;
            }
            if (res.outcome == Outcome.RETRY)
            {
                emptyAttempts++;
                if (emptyAttempts >= 8)
                {
                    return StepResult.retry(res.message);
                }
                Global.sleep(600, 1000);
            }
            else
            {
                emptyAttempts = 0;
                Global.sleepUntil(() -> !script.isRunning() || Rs2Inventory.isFull()
                        || Rs2Player.isAnimating() || Rs2Player.isMoving(), 3500);
                Global.sleep(250, 500);
            }
        }
        return StepResult.ok();
    }

    private StepResult executeRepeatUntilDepleted(GeneratedBlueprintModels.Step step, boolean inMainLoop)
    {
        long deadline = System.currentTimeMillis() + Math.max(step.timeoutMs, 180_000);
        int failures = 0;

        while (script.isRunning() && !Microbot.pauseAllScripts.get() && hasConditionItem(step))
        {
            if (System.currentTimeMillis() > deadline)
            {
                return StepResult.ok();
            }
            StepResult safety = runSafetyChecks(inMainLoop);
            if (safety.outcome != Outcome.SUCCESS)
            {
                return safety;
            }
            if (Rs2Dialogue.hasContinue())
            {
                Rs2Dialogue.clickContinue();
                Global.sleep(300, 550);
                continue;
            }
            if (Rs2Player.isAnimating(1600))
            {
                humanizer.onIdleWaitTick();
                Global.sleep(300, 550);
                continue;
            }

            humanizer.onActiveInput();
            StepResult res = dispatchOnce(step);
            if (res.outcome != Outcome.SUCCESS && res.outcome != Outcome.RETRY)
            {
                return res;
            }
            if (res.outcome == Outcome.RETRY)
            {
                failures++;
                if (failures >= 4)
                {
                    return StepResult.retry(res.message);
                }
                Global.sleep(500, 850);
            }
            else
            {
                failures = 0;
                humanizer.sleepAfterStep(Math.max(260, step.delayAfterMs), false);
            }
        }
        return StepResult.ok();
    }

    private StepResult dispatchOnce(GeneratedBlueprintModels.Step step)
    {
        String type = step.type == null ? "WAIT" : step.type;
        switch (type)
        {
            case "GEAR_UP_INVENTORY_SETUP":
                return doGearUpInventorySetup(step);
            case "BANK_AT_LOCATION":
                return doBankAtLocation(step);
            case "BANK_WITHDRAW_LIST":
                return doBankWithdrawList(step);
            case "LOOT_AREA":
                return doLootArea(step);
            case "DRINK_POTION":
                return doDrinkPotionStep(step);
            case "SMART_TELEPORT":
                return doSmartTeleport(step);
            case "HOP_WORLD_IF_CROWDED":
                return doHopIfCrowded(step);
            case "SAFE_BREAK_CHECKPOINT":
                humanizer.waitIfMicrobotBreakActive(script);
                return StepResult.ok();

            case "WALK_TO":
                return doWalk(step);
            case "BANK_OPEN":
                return doBankOpen(step);
            case "BANK_DEPOSIT_ALL":
                return doBankDepositAll();
            case "BANK_DEPOSIT_ALL_EXCEPT":
                return doBankDepositAllExcept(step);
            case "BANK_DEPOSIT_EQUIPMENT":
                if (!ensureBankOpen(step.bankLocationName)) return StepResult.retry("Bank not open");
                Rs2Bank.depositEquipment();
                return StepResult.ok();
            case "BANK_DEPOSIT_ITEM":
                return doBankDepositItem(step);
            case "BANK_WITHDRAW":
                return doBankWithdraw(step);
            case "BANK_CLOSE":
                closeBankIfOpen();
                return StepResult.ok();
            case "DEPOSIT_BOX_OPEN":
                if (Rs2DepositBox.isOpen()) return StepResult.ok();
                walkNearAnchorIfFar(step, 14);
                return Rs2DepositBox.openDepositBox() ? StepResult.ok() : StepResult.retry("Deposit box not found");
            case "DEPOSIT_BOX_DEPOSIT_ALL":
                if (!Rs2DepositBox.isOpen() && !Rs2DepositBox.openDepositBox()) return StepResult.retry("Could not open deposit box");
                Rs2DepositBox.depositAll();
                return StepResult.ok();
            case "DEPOSIT_BOX_CLOSE":
                if (Rs2DepositBox.isOpen()) Rs2DepositBox.closeDepositBox();
                return StepResult.ok();
            case "INTERACT_OBJECT":
                return doInteractObject(step);
            case "USE_ITEM_ON_OBJECT":
                return doUseItemOnObject(step);
            case "INTERACT_NPC":
                return doInteractNpc(step);
            case "USE_ITEM_ON_NPC":
                return doUseItemOnNpc(step);
            case "LOOT_GROUND_ITEM":
                return doLootGroundItem(step);
            case "INVENTORY_INTERACT":
                return doInventoryInteract(step);
            case "INVENTORY_DROP":
                closeBankIfOpen();
                if (!step.targetName.isEmpty())
                {
                    String target = step.targetName;
                    Rs2Inventory.drop(i -> i != null && i.getName() != null
                            && !script.isProtectedInventoryItem(i)
                            && GeneratedDropSafety.sameItemName(i.getName(), target));
                }
                else if (step.targetId > 0)
                {
                    int tid = step.targetId;
                    Rs2Inventory.drop(i -> i != null && i.getId() == tid
                            && !script.isProtectedInventoryItem(i));
                }
                return StepResult.ok();
            case "INVENTORY_DROP_ALL":
                closeBankIfOpen();
                if (!step.targetName.isEmpty())
                {
                    String target = step.targetName;
                    Rs2Inventory.dropAll(i -> i != null && i.getName() != null
                            && !script.isProtectedInventoryItem(i)
                            && GeneratedDropSafety.sameItemName(i.getName(), target),
                            humanizer.sessionInteractOrder());
                }
                else if (step.targetId > 0)
                {
                    int tid = step.targetId;
                    Rs2Inventory.dropAll(i -> i != null && i.getId() == tid
                            && !script.isProtectedInventoryItem(i), humanizer.sessionInteractOrder());
                }
                return StepResult.ok();
            case "COMBINE_ITEMS":
                return doCombineItems(step);
            case "MAKE_ALL_DIALOG":
                return doMakeAllDialog(step);
            case "DIALOGUE_CONTINUE":
                if (Rs2Dialogue.hasContinue()) Rs2Dialogue.clickContinue();
                return StepResult.ok();
            case "DIALOGUE_OPTION":
                if (step.dialogueText != null && !step.dialogueText.isEmpty() && Rs2Dialogue.hasDialogueOption(step.dialogueText))
                {
                    Rs2Dialogue.clickOption(step.dialogueText);
                    return StepResult.ok();
                }
                if (step.widgetIndex > 0 && Rs2Dialogue.hasSelectAnOption())
                {
                    Rs2Dialogue.keyPressForDialogueOption(step.widgetIndex);
                }
                return StepResult.ok();
            case "ALCH_ITEM":
                return doAlchItem(step);
            case "CAST_SPELL":
                return doCastSpell(step);
            case "CAST_SPELL_ON_ITEM":
                return doCastSpellOnItem(step);
            case "CAST_SPELL_ON_NPC":
                return doCastSpellOnNpc(step);
            case "TOGGLE_PRAYER":
                return doTogglePrayer(step);
            case "TOGGLE_QUICK_PRAYER":
                Rs2Prayer.toggleQuickPrayer(step.toggleOn);
                return StepResult.ok();
            case "EQUIPMENT_INTERACT":
                closeBankIfOpen();
                if (!step.targetName.isEmpty())
                {
                    String baseName = stripChargeSuffix(step.targetName);
                    if (Rs2Equipment.interact(step.targetName, step.action))
                    {
                        return StepResult.ok();
                    }
                    if (!baseName.equalsIgnoreCase(step.targetName))
                    {
                        String lowerBase = baseName.toLowerCase(Locale.ROOT);
                        if (Rs2Equipment.interact(
                                i -> i != null && i.getName() != null && i.getName().toLowerCase(Locale.ROOT).startsWith(lowerBase),
                                step.action))
                        {
                            return StepResult.ok();
                        }
                    }
                    return StepResult.retry("Equipment interact failed: " + step.targetName);
                }
                return StepResult.ok();
            case "WIDGET_CLICK":
                if (step.widgetGroup > 0 && step.widgetChild >= 0)
                {
                    return Rs2Widget.clickWidget(step.widgetGroup, step.widgetChild)
                            ? StepResult.ok()
                            : StepResult.retry("Widget not visible: " + step.widgetGroup + ":" + step.widgetChild);
                }
                return StepResult.ok();
            case "WAIT":
            default:
                humanizer.sleepAfterStep(Math.max(300, step.delayAfterMs), false);
                return StepResult.ok();
        }
    }

    // ---- New Everyday Preset Executors ----

    private StepResult doGearUpInventorySetup(GeneratedBlueprintModels.Step step)
    {
        if (!config.useInventorySetup())
        {
            return StepResult.ok();
        }
        InventorySetup setup = resolveInventorySetup(step.inventorySetupName);
        if (setup == null)
        {
            log.warn("Inventory Setup not selected or not found ('{}'). Using currently worn gear.",
                    nonEmpty(step.inventorySetupName, config.inventorySetupFallback()));
            return StepResult.ok();
        }

        Rs2InventorySetup helper = new Rs2InventorySetup(setup, script.getMainFuture());
        if (helper.doesEquipmentMatch() && helper.doesInventoryMatch())
        {
            return StepResult.ok();
        }

        String bankName = resolveBankChoice(step.bankLocationName);
        if (!walker.walkToBankAndOpen(bankName))
        {
            return StepResult.retry("Could not reach/open bank for Inventory Setup " + setup.getName());
        }

        if (!helper.doesEquipmentMatch())
        {
            helper.loadEquipment();
            Global.sleep(300, 600);
        }
        if (!helper.doesInventoryMatch())
        {
            helper.loadInventory();
            Global.sleep(300, 600);
        }
        closeBankIfOpen();
        return StepResult.ok();
    }

    private StepResult doBankAtLocation(GeneratedBlueprintModels.Step step)
    {
        humanizer.setCombatBreakLock(false);
        String bankName = resolveBankChoice(step.bankLocationName);
        if (!walker.walkToBankAndOpen(bankName))
        {
            return StepResult.retry("Could not reach/open bank (" + bankName + ")");
        }

        if (config.useInventorySetup() && step.reloadInventorySetupAtBank)
        {
            InventorySetup setup = resolveInventorySetup(step.inventorySetupName);
            if (setup != null)
            {
                Rs2InventorySetup helper = new Rs2InventorySetup(setup, script.getMainFuture());
                helper.bankAllItemsNotInSetup(true);
                Global.sleep(250, 450);
                if (!helper.doesEquipmentMatch())
                {
                    helper.loadEquipment();
                    Global.sleep(250, 450);
                }
                if (!helper.doesInventoryMatch())
                {
                    helper.loadInventory();
                    Global.sleep(250, 450);
                }
                closeBankIfOpen();
                humanizer.waitIfMicrobotBreakActive(script);
                return StepResult.ok();
            }
        }

        // Unchecked 'Use Inventory Setup': keep currently worn gear, tools, and configured food/prayer potions,
        // deposit loot, and restock food/prayer potions from bank when auto-eat/auto-prayer is enabled.
        List<String> keep = new ArrayList<>();
        if (step.keepItemNames != null)
        {
            for (String item : step.keepItemNames)
            {
                if (item != null && !item.trim().isEmpty()) keep.add(item.trim());
            }
        }
        if (config.enableAutoEat() && config.foodName() != null && !config.foodName().trim().isEmpty())
        {
            keep.add(config.foodName().trim());
        }
        if (config.enableAutoPrayer() && config.prayerPotionName() != null && !config.prayerPotionName().trim().isEmpty())
        {
            keep.add(config.prayerPotionName().trim());
        }
        if (!keep.isEmpty())
        {
            Rs2Bank.depositAllExcept(keep.toArray(new String[0]));
        }
        else
        {
            Rs2Bank.depositAll();
        }
        Global.sleep(350, 650);

        restockConsumablesFromOpenBank();

        closeBankIfOpen();
        humanizer.waitIfMicrobotBreakActive(script);
        return StepResult.ok();
    }

    private void restockConsumablesFromOpenBank()
    {
        if (!Rs2Bank.isOpen()) return;
        if (config.enableAutoEat() && !hasAnyConfiguredFood())
        {
            String food = config.foodName() == null ? "" : config.foodName().trim();
            int empty = Math.max(0, Rs2Inventory.emptySlotCount());
            int qty = Math.min(12, Math.max(4, empty / 2));
            if (qty > 0 && !food.isEmpty() && Rs2Bank.hasItem(food))
            {
                Rs2Bank.withdrawX(food, qty);
                Global.sleep(300, 550);
            }
        }
        if (config.enableAutoPrayer() && !hasAnyConfiguredPrayerPotion())
        {
            String pot = config.prayerPotionName() == null ? "" : config.prayerPotionName().trim();
            if (!pot.isEmpty() && Rs2Bank.hasItem(pot))
            {
                Rs2Bank.withdrawX(pot, 4);
                Global.sleep(300, 550);
            }
            else
            {
                for (String variant : Rs2Potion.getPrayerPotionsVariants())
                {
                    if (variant != null && Rs2Bank.hasItem(variant))
                    {
                        Rs2Bank.withdrawX(variant, 4);
                        Global.sleep(300, 550);
                        break;
                    }
                }
            }
        }
    }

    private StepResult doBankWithdrawList(GeneratedBlueprintModels.Step step)
    {
        String bankName = resolveBankChoice(step.bankLocationName);
        if (!walker.walkToBankAndOpen(bankName))
        {
            return StepResult.retry("Could not open bank for Withdraw Supplies");
        }
        String recipe = step.withdrawRecipe == null ? "" : step.withdrawRecipe.trim();
        if (recipe.isEmpty())
        {
            return StepResult.ok();
        }
        String[] entries = recipe.split(",");
        for (String raw : entries)
        {
            String entry = raw.trim();
            if (entry.isEmpty()) continue;
            String itemName = entry;
            int qty = 1;
            int sep = entry.lastIndexOf(':');
            if (sep < 0)
            {
                // Also support plain-English "Lobster x12" or "Oak logs xAll"
                int xIdx = entry.toLowerCase(Locale.ROOT).lastIndexOf(" x");
                if (xIdx > 0)
                {
                    itemName = entry.substring(0, xIdx).trim();
                    String qStr = entry.substring(xIdx + 2).trim();
                    if ("all".equalsIgnoreCase(qStr)) qty = -1;
                    else
                    {
                        try { qty = Integer.parseInt(qStr); } catch (NumberFormatException ignored) { qty = 1; }
                    }
                }
            }
            else if (sep > 0)
            {
                itemName = entry.substring(0, sep).trim();
                String qStr = entry.substring(sep + 1).trim();
                if ("all".equalsIgnoreCase(qStr)) qty = -1;
                else
                {
                    try { qty = Integer.parseInt(qStr); } catch (NumberFormatException ignored) { qty = 1; }
                }
            }
            if (itemName.isEmpty()) continue;

            if (qty > 0 && Rs2Inventory.count(itemName) >= qty)
            {
                continue;
            }
            if (!Rs2Bank.hasItem(itemName))
            {
                if (config.stopOnMissingSupplies())
                {
                    return StepResult.missingSupplies("Out of supplies in bank: " + itemName);
                }
                continue;
            }
            if (qty == -1) Rs2Bank.withdrawAll(itemName);
            else if (qty == 1) Rs2Bank.withdrawOne(itemName);
            else Rs2Bank.withdrawX(itemName, qty);
            humanizer.sleepAfterStep(260, true);
        }
        closeBankIfOpen();
        return StepResult.ok();
    }

    private StepResult doLootArea(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        String combinedNames = nonEmpty(config.lootItemNames(), step.lootItemNames);
        List<String> wantNames = parseCommaList(combinedNames);
        List<String> excludedNames = script.excludedLootItemNames();
        int minGp = config.minLootGeValue() > 0 ? config.minLootGeValue() : step.minLootGeValue;
        int radius = Math.max(8, step.searchRadius);
        WorldPoint anchor = step.hasWorldAnchor()
                ? new WorldPoint(step.worldX, step.worldY, step.worldPlane)
                : Rs2Player.getWorldLocation();

        for (int picks = 0; picks < 6 && script.isRunning(); picks++)
        {
            if (Rs2Inventory.isFull())
            {
                break;
            }
            var query = Microbot.getRs2TileItemCache().query();
            if (anchor != null) query = query.within(anchor, radius);
            Rs2TileItemModel match = query.where(item ->
                    item != null && shouldLootGroundItem(item.getName(), item.getTotalGeValue(), wantNames, minGp, excludedNames)
            ).nearest();

            if (match == null)
            {
                break;
            }
            int before = Rs2Inventory.count();
            match.pickup();
            Global.sleepUntil(() -> !script.isRunning() || Rs2Inventory.count() != before, 3000);
            Global.sleep(160, 320);
        }

        if (step.buryLootedBones || script.isBuryingBones())
        {
            Rs2ItemModel bone = Rs2Inventory.get(i -> i != null && GeneratedDropSafety.isBoneItem(i.getName()));
            while (bone != null && script.isRunning())
            {
                Rs2Inventory.interact(bone, "Bury");
                Global.sleep(550, 800);
                bone = Rs2Inventory.get(i -> i != null && GeneratedDropSafety.isBoneItem(i.getName()));
            }
        }
        return StepResult.ok();
    }

    private StepResult doDrinkPotionStep(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        String kind = step.potionType == null ? "ANTIFIRE" : step.potionType.trim().toUpperCase(Locale.ROOT);
        Rs2ItemModel pot = null;
        switch (kind)
        {
            case "ANTIFIRE":
                pot = findInventoryFromList(Rs2Potion.getAntifirePotionsVariants());
                break;
            case "COMBAT":
                if (Microbot.getClient().getBoostedSkillLevel(Skill.STRENGTH)
                        <= Microbot.getClient().getRealSkillLevel(Skill.STRENGTH) + 4)
                {
                    pot = findInventoryFromList(Rs2Potion.getCombatPotionsVariants());
                }
                break;
            case "RANGING":
                if (Microbot.getClient().getBoostedSkillLevel(Skill.RANGED)
                        <= Microbot.getClient().getRealSkillLevel(Skill.RANGED) + 4)
                {
                    pot = findInventoryFromList(Rs2Potion.getRangePotionsVariants());
                }
                break;
            case "MAGIC":
                if (Microbot.getClient().getBoostedSkillLevel(Skill.MAGIC)
                        <= Microbot.getClient().getRealSkillLevel(Skill.MAGIC) + 3)
                {
                    pot = findInventoryFromList(Rs2Potion.getMagicPotionsVariants());
                }
                break;
            case "STAMINA":
                if (Rs2Player.getRunEnergy() < 65)
                {
                    pot = findInventoryByPrefix(Rs2Potion.getStaminaPotion().toLowerCase(Locale.ROOT));
                }
                break;
            case "ANTIVENOM":
                pot = findInventoryFromList(Rs2Potion.getAntiVenomVariants());
                if (pot == null) pot = findInventoryFromList(Rs2Potion.getAntiPoisonVariants());
                break;
            case "PRAYER":
                int maxP = Microbot.getClient().getRealSkillLevel(Skill.PRAYER);
                int curP = Microbot.getClient().getBoostedSkillLevel(Skill.PRAYER);
                if (maxP > 0 && (curP * 100.0 / maxP) <= config.drinkPrayerAtPercent())
                {
                    pot = findInventoryFromList(Rs2Potion.getPrayerPotionsVariants());
                }
                break;
            default:
                pot = findInventoryByPrefix(kind.toLowerCase(Locale.ROOT));
                break;
        }
        if (pot != null)
        {
            Rs2Inventory.interact(pot, "Drink");
            Global.sleep(550, 850);
        }
        return StepResult.ok();
    }

    private StepResult doSmartTeleport(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        String target = nonEmpty(step.teleportTarget, step.targetName);
        String action = nonEmpty(step.teleportAction, step.action);
        if (target.isEmpty())
        {
            return StepResult.ok();
        }
        // 1. Try spell enum
        Rs2Spells spell = parseSpell(target);
        if (spell != null && Rs2Magic.canCast(spell))
        {
            Rs2Magic.cast(spell);
            return StepResult.ok();
        }
        // 2. Try worn jewellery / cape (matches Ring of dueling(8) by prefix!)
        String lower = target.toLowerCase(Locale.ROOT);
        if (Rs2Equipment.isWearing(i -> i != null && i.getName() != null && i.getName().toLowerCase(Locale.ROOT).contains(lower)))
        {
            boolean ok = Rs2Equipment.interact(
                    i -> i != null && i.getName() != null && i.getName().toLowerCase(Locale.ROOT).contains(lower),
                    action.isEmpty() ? "Rub" : action);
            if (ok) return StepResult.ok();
        }
        // 3. Try inventory tablet / jewellery / cape
        Rs2ItemModel invItem = findInventoryByPrefix(lower);
        if (invItem != null)
        {
            String opt = action.isEmpty() ? (lower.contains("teleport") ? "Break" : "Rub") : action;
            Rs2Inventory.interact(invItem, opt);
            Global.sleep(500, 850);
            if (!action.isEmpty() && Rs2Dialogue.hasDialogueOption(action))
            {
                Rs2Dialogue.clickOption(action);
            }
            return StepResult.ok();
        }
        return StepResult.retry("Teleport item/spell not available: " + target);
    }

    private StepResult doHopIfCrowded(GeneratedBlueprintModels.Step step)
    {
        if (Rs2Player.isInCombat())
        {
            return StepResult.ok();
        }
        int maxPlayers = Math.max(1, step.maxPlayersNearby);
        int radius = Math.max(6, step.searchRadius);
        WorldPoint here = Rs2Player.getWorldLocation();
        if (here == null)
        {
            return StepResult.ok();
        }
        String localName = Microbot.getClient().getLocalPlayer() == null ? "" : Microbot.getClient().getLocalPlayer().getName();
        long others = Microbot.getRs2PlayerCache().query()
                .within(here, radius)
                .where(p -> p != null && p.getName() != null && !p.getName().equals(localName))
                .count();
        if (others >= maxPlayers)
        {
            int nextWorld = Login.getRandomWorld(Rs2Player.isMember());
            if (nextWorld > 0)
            {
                Microbot.hopToWorld(nextWorld);
                Global.sleep(2500, 4000);
            }
        }
        return StepResult.ok();
    }

    // ---- Core Microbot API Executors ----

    private StepResult doWalk(GeneratedBlueprintModels.Step step)
    {
        if (!step.hasWorldAnchor())
        {
            return StepResult.ok();
        }
        closeBankIfOpen();
        WorldPoint base = new WorldPoint(step.worldX, step.worldY, step.worldPlane);
        WorldPoint dest = humanizer.jitterWalkableTile(base);
        int tol = Math.max(2, step.walkTolerance);
        boolean ok = walker.walkTo(dest, tol);
        return ok ? StepResult.ok() : StepResult.retry("Still walking toward " + base);
    }

    private StepResult doBankOpen(GeneratedBlueprintModels.Step step)
    {
        if (Rs2Bank.isOpen())
        {
            return StepResult.ok();
        }
        humanizer.setCombatBreakLock(false);
        walkNearAnchorIfFar(step, 18);
        if (Rs2Bank.openBank())
        {
            Global.sleepUntil(Rs2Bank::isOpen, 5000);
            if (Rs2Bank.isOpen()) return StepResult.ok();
        }
        if (step.targetId > 0)
        {
            Rs2TileObjectModel obj = Microbot.getRs2TileObjectCache().query().withId(step.targetId).nearest();
            if (obj != null && obj.click(nonEmpty(step.action, "Bank")))
            {
                Global.sleepUntil(Rs2Bank::isOpen, 5000);
                if (Rs2Bank.isOpen()) return StepResult.ok();
            }
        }
        return walker.walkToBankAndOpen(resolveBankChoice(step.bankLocationName))
                ? StepResult.ok()
                : StepResult.retry("Could not open bank");
    }

    private StepResult doBankDepositAll()
    {
        if (!ensureBankOpen("NEAREST")) return StepResult.retry("Bank not open");
        if (Rs2Inventory.isEmpty()) return StepResult.ok();
        Rs2Bank.depositAll();
        Global.sleepUntil(Rs2Inventory::isEmpty, 2500);
        return StepResult.ok();
    }

    private StepResult doBankDepositAllExcept(GeneratedBlueprintModels.Step step)
    {
        if (!ensureBankOpen("NEAREST")) return StepResult.retry("Bank not open");
        List<String> keep = step.keepItemNames;
        if (keep == null || keep.isEmpty()) Rs2Bank.depositAll();
        else Rs2Bank.depositAllExcept(keep.toArray(new String[0]));
        Global.sleep(350, 650);
        return StepResult.ok();
    }

    private StepResult doBankDepositItem(GeneratedBlueprintModels.Step step)
    {
        if (!ensureBankOpen("NEAREST")) return StepResult.retry("Bank not open");
        boolean hasItem = !step.targetName.isEmpty()
                ? Rs2Inventory.contains(step.targetName)
                : (step.targetId > 0 && Rs2Inventory.contains(step.targetId));
        if (!hasItem) return StepResult.ok();
        if (step.quantity == -1)
        {
            if (!step.targetName.isEmpty()) Rs2Bank.depositAll(step.targetName);
            else Rs2Bank.depositAll(step.targetId);
        }
        else if (step.quantity == 1)
        {
            if (!step.targetName.isEmpty()) Rs2Bank.depositOne(step.targetName);
            else Rs2Bank.depositOne(step.targetId);
        }
        else
        {
            if (!step.targetName.isEmpty()) Rs2Bank.depositX(step.targetName, step.quantity);
            else Rs2Bank.depositX(step.targetId, step.quantity);
        }
        return StepResult.ok();
    }

    private StepResult doBankWithdraw(GeneratedBlueprintModels.Step step)
    {
        if (!ensureBankOpen("NEAREST")) return StepResult.retry("Bank not open");
        String name = step.targetName == null ? "" : step.targetName.trim();
        int id = step.targetId;

        if (step.quantity > 0)
        {
            int have = !name.isEmpty() ? Rs2Inventory.count(name) : (id > 0 ? Rs2Inventory.count(id) : 0);
            if (have >= step.quantity) return StepResult.ok();
        }
        else if (step.quantity == -1 && Rs2Inventory.isFull())
        {
            return StepResult.ok();
        }

        boolean inBank = !name.isEmpty() ? Rs2Bank.hasItem(name) : (id > 0 && Rs2Bank.hasItem(id));
        if (!inBank)
        {
            return config.stopOnMissingSupplies()
                    ? StepResult.missingSupplies("Out of supplies in bank: " + nonEmpty(name, "item #" + id))
                    : StepResult.retry("Item not in bank: " + name);
        }

        boolean ok;
        if (step.quantity == -1) ok = !name.isEmpty() ? Rs2Bank.withdrawAll(name) : Rs2Bank.withdrawAll(id);
        else if (step.quantity == -2) ok = !name.isEmpty() ? Rs2Bank.withdrawAllButOne(name) : Rs2Bank.withdrawAllButOne(id);
        else if (step.quantity == 1) ok = !name.isEmpty() ? Rs2Bank.withdrawOne(name) : Rs2Bank.withdrawOne(id);
        else ok = !name.isEmpty() ? Rs2Bank.withdrawX(name, step.quantity) : Rs2Bank.withdrawX(id, step.quantity);
        return ok ? StepResult.ok() : StepResult.retry("Withdraw failed: " + name);
    }

    private StepResult doInteractObject(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        walkNearAnchorIfFar(step, Math.max(10, step.searchRadius));
        Rs2TileObjectModel obj = findObject(step);
        if (obj == null)
        {
            if (isDoorOrGateOpenAction(step))
            {
                // Door/gate at this tile is already open -> treat as satisfied!
                return StepResult.ok();
            }
            return StepResult.retry("Object not found: " + nonEmpty(step.targetName, "#" + step.targetId));
        }
        boolean clicked = (step.action == null || step.action.trim().isEmpty())
                ? obj.click()
                : obj.click(step.action.trim());
        if (!clicked && isDoorOrGateOpenAction(step))
        {
            // Object exists at tile without "Open" action (already opened)
            return StepResult.ok();
        }
        return clicked ? StepResult.ok() : StepResult.retry("Object click failed");
    }

    private StepResult doUseItemOnObject(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        String itemName = step.secondaryItemName == null ? "" : step.secondaryItemName.trim();
        boolean hasItem = !itemName.isEmpty()
                ? Rs2Inventory.contains(itemName)
                : (step.secondaryItemId > 0 && Rs2Inventory.contains(step.secondaryItemId));
        if (!hasItem)
        {
            return handleMissingUseItem(itemName, step.secondaryItemId);
        }
        walkNearAnchorIfFar(step, Math.max(12, step.searchRadius));
        Rs2TileObjectModel obj = findObject(step);
        if (obj == null) return StepResult.retry("Object not found: " + step.targetName);
        boolean used = !itemName.isEmpty() ? Rs2Inventory.use(itemName) : Rs2Inventory.use(step.secondaryItemId);
        if (!used) return StepResult.retry("Could not select item");
        Global.sleep(150, 300);
        return obj.click() ? StepResult.ok() : StepResult.retry("Object click failed");
    }

    private StepResult doInteractNpc(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        walkNearAnchorIfFar(step, Math.max(14, step.searchRadius));
        Rs2NpcModel npc = findNpc(step, "Attack".equalsIgnoreCase(step.action));
        if (npc == null) return StepResult.retry("NPC not found: " + nonEmpty(step.targetName, "#" + step.targetId));
        boolean clicked = (step.action == null || step.action.trim().isEmpty())
                ? npc.click()
                : npc.click(step.action.trim());
        return clicked ? StepResult.ok() : StepResult.retry("NPC click failed");
    }

    private StepResult doUseItemOnNpc(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        String itemName = step.secondaryItemName == null ? "" : step.secondaryItemName.trim();
        if (!itemName.isEmpty() && !Rs2Inventory.contains(itemName))
        {
            if (script.isRepeatingGatherOrCombatMode())
            {
                return StepResult.ok();
            }
            return config.stopOnMissingSupplies()
                    ? StepResult.missingSupplies("Missing item: " + itemName)
                    : StepResult.retry("Missing item");
        }
        walkNearAnchorIfFar(step, Math.max(14, step.searchRadius));
        Rs2NpcModel npc = findNpc(step, false);
        if (npc == null) return StepResult.retry("NPC not found: " + step.targetName);
        boolean used = !itemName.isEmpty() ? Rs2Inventory.use(itemName) : Rs2Inventory.use(step.secondaryItemId);
        if (!used) return StepResult.retry("Could not select item");
        Global.sleep(150, 300);
        return npc.click() ? StepResult.ok() : StepResult.retry("NPC click failed");
    }

    private StepResult doLootGroundItem(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        if (Rs2Inventory.isFull()) return StepResult.ok();
        if (!step.targetName.isEmpty()
                && GeneratedDropSafety.matchesAnyItemName(step.targetName, script.excludedLootItemNames()))
        {
            return StepResult.ok();
        }
        Rs2TileItemModel item = null;
        int radius = Math.max(8, step.searchRadius);
        WorldPoint anchor = step.hasWorldAnchor() ? new WorldPoint(step.worldX, step.worldY, step.worldPlane) : null;
        if (!step.targetName.isEmpty())
        {
            var q = Microbot.getRs2TileItemCache().query().withName(step.targetName);
            if (anchor != null) q = q.within(anchor, radius);
            item = q.nearest();
        }
        if (item == null && step.targetId > 0)
        {
            var q = Microbot.getRs2TileItemCache().query().withId(step.targetId);
            if (anchor != null) q = q.within(anchor, radius);
            item = q.nearest();
        }
        if (item != null) item.pickup();
        return StepResult.ok();
    }

    private StepResult doInventoryInteract(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        String name = step.targetName == null ? "" : step.targetName.trim();
        String act = step.action == null ? "" : step.action.trim();
        if ((act.equalsIgnoreCase("Wear") || act.equalsIgnoreCase("Wield") || act.equalsIgnoreCase("Equip"))
                && !name.isEmpty() && Rs2Equipment.isWearing(name))
        {
            return StepResult.ok();
        }
        boolean has = !name.isEmpty() ? Rs2Inventory.contains(name) : (step.targetId > 0 && Rs2Inventory.contains(step.targetId));
        String baseName = stripChargeSuffix(name);
        if (!has && !baseName.isEmpty() && !baseName.equalsIgnoreCase(name))
        {
            Rs2ItemModel charged = findInventoryByPrefix(baseName.toLowerCase(Locale.ROOT));
            if (charged != null)
            {
                boolean ok = act.isEmpty() ? Rs2Inventory.interact(charged) : Rs2Inventory.interact(charged, act);
                return ok ? StepResult.ok() : StepResult.retry("Inventory interact failed: " + baseName);
            }
        }
        if (!has) return StepResult.ok();
        boolean ok;
        if (act.isEmpty())
        {
            ok = !name.isEmpty() ? Rs2Inventory.interact(name) : Rs2Inventory.interact(step.targetId);
        }
        else
        {
            ok = !name.isEmpty() ? Rs2Inventory.interact(name, act) : Rs2Inventory.interact(step.targetId, act);
        }
        return ok ? StepResult.ok() : StepResult.retry("Inventory interact failed: " + name);
    }

    private StepResult doCombineItems(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        String a = step.targetName == null ? "" : step.targetName.trim();
        String b = step.secondaryItemName == null ? "" : step.secondaryItemName.trim();
        boolean hasA = !a.isEmpty() ? Rs2Inventory.contains(a) : (step.targetId > 0 && Rs2Inventory.contains(step.targetId));
        boolean hasB = !b.isEmpty() ? Rs2Inventory.contains(b) : (step.secondaryItemId > 0 && Rs2Inventory.contains(step.secondaryItemId));
        if (!hasA || !hasB)
        {
            return handleMissingCombineItems(
                    nonEmpty(a, "#" + step.targetId), hasA,
                    nonEmpty(b, "#" + step.secondaryItemId), hasB);
        }
        boolean ok = (!a.isEmpty() && !b.isEmpty())
                ? Rs2Inventory.combine(a, b)
                : Rs2Inventory.combine(step.targetId, step.secondaryItemId);
        return ok ? StepResult.ok() : StepResult.retry("Combine failed");
    }

    private StepResult doMakeAllDialog(GeneratedBlueprintModels.Step step)
    {
        boolean visible = Global.sleepUntil(() -> Rs2Dialogue.hasCombinationDialogue()
                || Rs2Widget.isWidgetVisible(270, 0), 3000);
        if (!visible) return StepResult.ok();
        if (step.widgetGroup == 270 && step.widgetChild > 0 && Rs2Widget.isWidgetVisible(270, step.widgetChild))
        {
            Rs2Widget.clickWidget(270, step.widgetChild);
        }
        else
        {
            Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
        }
        Global.sleep(550, 850);
        return StepResult.ok();
    }

    private StepResult doAlchItem(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        String name = step.targetName == null ? "" : step.targetName.trim();
        boolean has = !name.isEmpty() ? Rs2Inventory.contains(name) : (step.targetId > 0 && Rs2Inventory.contains(step.targetId));
        if (!has)
        {
            return config.stopOnMissingSupplies()
                    ? StepResult.missingSupplies("Out of alch items: " + name)
                    : StepResult.ok();
        }
        if (!name.isEmpty()) Rs2Magic.alch(name);
        else
        {
            Rs2ItemModel item = Rs2Inventory.get(step.targetId);
            if (item != null) Rs2Magic.alch(item);
        }
        return StepResult.ok();
    }

    private StepResult doCastSpell(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        Rs2Spells spell = parseSpell(step.spellName);
        if (spell != null)
        {
            return Rs2Magic.cast(spell) ? StepResult.ok() : StepResult.retry("Failed casting " + spell.name());
        }
        Rs2CombatSpells combatSpell = parseCombatSpell(step.spellName);
        if (combatSpell != null)
        {
            return Rs2Magic.cast(combatSpell) ? StepResult.ok() : StepResult.retry("Failed casting " + combatSpell.name());
        }
        if (step.widgetGroup > 0 && step.widgetChild >= 0)
        {
            return Rs2Widget.clickWidget(step.widgetGroup, step.widgetChild)
                    ? StepResult.ok()
                    : StepResult.retry("Spell widget unavailable");
        }
        return StepResult.retry("Unknown spell: " + step.spellName);
    }

    private StepResult doCastSpellOnItem(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        StepResult cast = doCastSpell(step);
        if (cast.outcome != Outcome.SUCCESS) return cast;
        Global.sleep(150, 300);
        boolean ok = !step.targetName.isEmpty()
                ? Rs2Inventory.interact(step.targetName)
                : Rs2Inventory.interact(step.targetId);
        return ok ? StepResult.ok() : StepResult.retry("Cast on item failed");
    }

    private StepResult doCastSpellOnNpc(GeneratedBlueprintModels.Step step)
    {
        closeBankIfOpen();
        StepResult cast = doCastSpell(step);
        if (cast.outcome != Outcome.SUCCESS) return cast;
        Global.sleep(150, 300);
        Rs2NpcModel npc = findNpc(step, true);
        if (npc == null) return StepResult.retry("NPC not found for spell");
        return npc.click() ? StepResult.ok() : StepResult.retry("Cast on NPC failed");
    }

    private StepResult doTogglePrayer(GeneratedBlueprintModels.Step step)
    {
        Rs2PrayerEnum prayer = parsePrayer(step.prayerName);
        if (prayer != null) Rs2Prayer.toggle(prayer, step.toggleOn);
        return StepResult.ok();
    }

    private void awaitPostCondition(GeneratedBlueprintModels.Step step, int invCountBefore, WorldPoint posBefore, boolean inMainLoop)
    {
        String cond = step.waitCondition == null ? "NONE" : step.waitCondition;
        int timeout = Math.max(1500, step.timeoutMs);

        switch (cond)
        {
            case "WAIT_FOR_BANK_OPEN":
                Global.sleepUntil(() -> !script.isRunning() || Rs2Bank.isOpen() || Rs2DepositBox.isOpen(), Math.min(timeout, 6000));
                break;
            case "WAIT_FOR_BANK_CLOSED":
                Global.sleepUntil(() -> !script.isRunning() || (!Rs2Bank.isOpen() && !Rs2DepositBox.isOpen()), 3000);
                break;
            case "WAIT_FOR_DIALOGUE":
                Global.sleepUntil(() -> !script.isRunning() || Rs2Dialogue.isInDialogue()
                        || Rs2Dialogue.hasCombinationDialogue() || Rs2Widget.isWidgetVisible(270, 0), Math.min(timeout, 4500));
                break;
            case "WAIT_FOR_INVENTORY_CHANGE":
                Global.sleepUntil(() -> !script.isRunning() || Rs2Inventory.count() != invCountBefore, Math.min(timeout, 4000));
                break;
            case "WAIT_UNTIL_NEAR_TILE":
                if (step.hasWorldAnchor())
                {
                    WorldPoint target = new WorldPoint(step.worldX, step.worldY, step.worldPlane);
                    int tol = Math.max(2, step.walkTolerance);
                    Global.sleepUntil(() ->
                    {
                        if (!script.isRunning()) return true;
                        WorldPoint p = Rs2Player.getWorldLocation();
                        return p != null && p.getPlane() == target.getPlane() && p.distanceTo(target) <= tol + 2 && !Rs2Player.isMoving();
                    }, timeout);
                }
                break;
            case "WAIT_FOR_PLANE_CHANGE":
                Global.sleepUntil(() ->
                {
                    if (!script.isRunning()) return true;
                    WorldPoint cur = Rs2Player.getWorldLocation();
                    if (posBefore == null || cur == null) return true;
                    return cur.getPlane() != posBefore.getPlane() || cur.distanceTo(posBefore) > 8;
                }, Math.min(timeout, 7000));
                break;
            case "WAIT_WHILE_ANIMATING":
                Global.sleepUntil(() -> !script.isRunning() || Rs2Player.isAnimating() || Rs2Player.isMoving(), 2500);
                long endAnim = System.currentTimeMillis() + timeout;
                while (script.isRunning() && !Microbot.pauseAllScripts.get() && System.currentTimeMillis() < endAnim)
                {
                    if (Rs2Dialogue.hasContinue())
                    {
                        Rs2Dialogue.clickContinue();
                        break;
                    }
                    if (!Rs2Player.isAnimating(2400) && !Rs2Player.isMoving())
                    {
                        break;
                    }
                    humanizer.onIdleWaitTick();
                    runSafetyChecks(inMainLoop);
                    Global.sleep(350, 600);
                }
                break;
            case "WAIT_FOR_COMBAT_END":
                Global.sleepUntil(() -> !script.isRunning() || Rs2Player.isInCombat() || Rs2Player.isInteracting(), 3500);
                long endCombat = System.currentTimeMillis() + timeout;
                while (script.isRunning() && !Microbot.pauseAllScripts.get() && System.currentTimeMillis() < endCombat)
                {
                    StepResult safety = runSafetyChecks(inMainLoop);
                    if (safety.outcome != Outcome.SUCCESS) break;
                    if (!Rs2Player.isInteracting() && !Rs2Player.isInCombat()) break;
                    humanizer.onIdleWaitTick();
                    Global.sleep(400, 700);
                }
                break;
            case "FIXED_DELAY":
                humanizer.sleepAfterStep(Math.max(step.delayAfterMs, 1000), false);
                break;
            case "NONE":
            default:
                break;
        }
    }

    // ---- State Machine Live Condition & Action Helpers ----

    public boolean needsInventorySetupGear()
    {
        if (!config.useInventorySetup()) return false;
        InventorySetup setup = resolveInventorySetup("");
        if (setup == null) return false;
        Rs2InventorySetup helper = new Rs2InventorySetup(setup, script.getMainFuture());
        return !helper.doesEquipmentMatch();
    }

    public boolean hasAnyConfiguredFood()
    {
        String food = config.foodName() == null ? "" : config.foodName().trim();
        if (!food.isEmpty())
        {
            return Rs2Inventory.contains(food);
        }
        return !Rs2Inventory.getInventoryFood().isEmpty();
    }

    public boolean hasAnyConfiguredPrayerPotion()
    {
        String potPrefix = config.prayerPotionName() == null ? "" : config.prayerPotionName().trim().toLowerCase(Locale.ROOT);
        if (!potPrefix.isEmpty() && findInventoryByPrefix(potPrefix) != null)
        {
            return true;
        }
        return findInventoryFromList(Rs2Potion.getPrayerPotionsVariants()) != null;
    }

    public boolean hasAllRequiredInputs(List<String> requiredItems)
    {
        if (requiredItems == null || requiredItems.isEmpty()) return true;
        for (String item : requiredItems)
        {
            if (item == null || item.trim().isEmpty()) continue;
            if (!Rs2Inventory.contains(item.trim()))
            {
                return false;
            }
        }
        return true;
    }

    StepResult handleFullInventoryWithoutPowerDrop(boolean inMainLoop, boolean hasEffectiveDropItems)
    {
        if (inMainLoop && script.hasWhenFullLane())
        {
            return StepResult.triggerWhenFull("Inventory full — banking");
        }
        if (hasEffectiveDropItems)
        {
            // Yield back to the state machine so the next tick enters DROP_INVENTORY and drops configured items.
            return StepResult.ok();
        }
        if (script.shouldStopWhenInventoryFull())
        {
            return StepResult.safetyStop("Inventory full (banking disabled)");
        }
        return StepResult.ok();
    }

    StepResult handleMissingUseItem(String itemName, int itemId)
    {
        String label = nonEmpty(itemName, "#" + itemId);
        if (script.isRepeatingGatherOrCombatMode()
                && !GeneratedDropSafety.isKnownToolOrSupplyName(itemName))
        {
            // In combat/gathering loops (e.g. cooking looted Raw chicken on a Cooking pot),
            // skip cleanly when none of the optional drop/gathered item is in inventory yet.
            return StepResult.ok();
        }
        if (script.isBankSuppliedProcessingMode() && script.hasWhenFullLane()
                && script.isRequiredInputItem(itemName))
        {
            return StepResult.triggerWhenFull("Out of " + label + " — banking");
        }
        return config.stopOnMissingSupplies()
                ? StepResult.missingSupplies("Missing item: " + label)
                : StepResult.retry("Missing item");
    }

    StepResult handleMissingCombineItems(String a, boolean hasA, String b, boolean hasB)
    {
        String missingNonInput = (!hasA && !script.isRequiredInputItem(a)) ? a
                : ((!hasB && !script.isRequiredInputItem(b)) ? b : null);
        String missingLabel = missingNonInput != null ? missingNonInput : (!hasA ? a : b);
        if (script.isRepeatingGatherOrCombatMode()
                && ((!hasA && hasB && !GeneratedDropSafety.isKnownToolOrSupplyName(a))
                || (!hasB && hasA && !GeneratedDropSafety.isKnownToolOrSupplyName(b))))
        {
            return StepResult.ok();
        }
        if (script.isBankSuppliedProcessingMode() && script.hasWhenFullLane()
                && missingNonInput == null && script.isRequiredInputItem(missingLabel))
        {
            return StepResult.triggerWhenFull("Out of " + missingLabel + " — banking");
        }
        return config.stopOnMissingSupplies()
                ? StepResult.missingSupplies("Missing combine materials: " + missingLabel)
                : StepResult.retry("Missing combine items");
    }

    public boolean hasGroundLootNearby(WorldPoint anchor, int radius)
    {
        return hasGroundLootNearby(anchor, radius, script.excludedLootItemNames());
    }

    public boolean hasGroundLootNearby(WorldPoint anchor, int radius, List<String> excludedNames)
    {
        List<String> wantNames = parseCommaList(config.lootItemNames());
        int minGp = config.minLootGeValue();
        if (wantNames.isEmpty() && minGp <= 0) return false;

        WorldPoint center = anchor != null ? anchor : Rs2Player.getWorldLocation();
        var query = Microbot.getRs2TileItemCache().query();
        if (center != null) query = query.within(center, Math.max(8, radius));
        Rs2TileItemModel match = query.where(item ->
                item != null && shouldLootGroundItem(item.getName(), item.getTotalGeValue(), wantNames, minGp, excludedNames)
        ).nearest();
        return match != null;
    }

    /**
     * Decides whether a ground item should be picked up.
     * Skips items in the active drop list or explicit loot-exclusion list for BOTH name and GP matches.
     */
    public static boolean shouldLootGroundItem(
            String itemName,
            long totalGeValue,
            List<String> wantNames,
            int minGp,
            List<String> excludedNames)
    {
        if (itemName == null || itemName.trim().isEmpty())
        {
            return false;
        }
        if (GeneratedDropSafety.matchesAnyItemName(itemName, excludedNames))
        {
            return false;
        }
        if (matchesLootName(itemName, wantNames))
        {
            return true;
        }
        return minGp > 0 && totalGeValue >= minGp;
    }

    /**
     * Matches ground item names against user-configured loot filters, tolerating natural English
     * plurals (e.g. "Feathers" -> "Feather", "Cowhides" -> "Cowhide") as well as substring matches.
     */
    public static boolean matchesLootName(String itemName, List<String> wantNames)
    {
        if (itemName == null || itemName.trim().isEmpty() || wantNames == null || wantNames.isEmpty())
        {
            return false;
        }
        String lower = itemName.trim().toLowerCase(Locale.ROOT);
        for (String rawWant : wantNames)
        {
            if (rawWant == null) continue;
            String want = rawWant.trim().toLowerCase(Locale.ROOT);
            if (want.isEmpty()) continue;
            if (lower.contains(want))
            {
                return true;
            }
            if (want.length() >= 4 && want.endsWith("s") && lower.contains(want.substring(0, want.length() - 1)))
            {
                return true;
            }
            if (want.length() >= 5 && want.endsWith("es") && lower.contains(want.substring(0, want.length() - 2)))
            {
                return true;
            }
        }
        return false;
    }

    public int countDropItems(List<String> dropNames)
    {
        if (dropNames == null || dropNames.isEmpty()) return 0;
        return Rs2Inventory.count(i -> i != null && i.getName() != null
                && !script.isProtectedInventoryItem(i)
                && GeneratedDropSafety.matchesAnyItemName(i.getName(), dropNames));
    }

    public void executeDropNamedItems(List<String> dropNames)
    {
        if (dropNames == null || dropNames.isEmpty()) return;
        closeBankIfOpen();
        Rs2Inventory.dropAll(i -> i != null && i.getName() != null
                && !script.isProtectedInventoryItem(i)
                && GeneratedDropSafety.matchesAnyItemName(i.getName(), dropNames),
                humanizer.sessionInteractOrder());
        Global.sleep(180, 340);
    }

    public StepResult executeGearUpSetup()
    {
        GeneratedBlueprintModels.Step s = new GeneratedBlueprintModels.Step();
        s.type = "GEAR_UP_INVENTORY_SETUP";
        s.inventorySetupName = config.inventorySetupFallback();
        return doGearUpInventorySetup(s);
    }

    public StepResult executeInventorySetupBankTrip()
    {
        GeneratedBlueprintModels.Step s = new GeneratedBlueprintModels.Step();
        s.type = "BANK_AT_LOCATION";
        s.inventorySetupName = config.inventorySetupFallback();
        s.reloadInventorySetupAtBank = true;
        return doBankAtLocation(s);
    }

    public StepResult executeAutoBankDepositKeepTools(List<String> keepTools)
    {
        GeneratedBlueprintModels.Step s = new GeneratedBlueprintModels.Step();
        s.type = "BANK_AT_LOCATION";
        s.reloadInventorySetupAtBank = false;
        if (keepTools != null) s.keepItemNames.addAll(keepTools);
        return doBankAtLocation(s);
    }

    public void executeLiveLoot(WorldPoint anchor, int radius)
    {
        executeLiveLoot(anchor, radius, script.excludedLootItemNames(), script.isBuryingBones());
    }

    public void executeLiveLoot(WorldPoint anchor, int radius, List<String> excludedNames, boolean buryBones)
    {
        GeneratedBlueprintModels.Step s = new GeneratedBlueprintModels.Step();
        s.type = "LOOT_AREA";
        s.lootItemNames = config.lootItemNames();
        s.minLootGeValue = config.minLootGeValue();
        s.buryLootedBones = buryBones;
        s.searchRadius = Math.max(8, radius);
        if (anchor != null)
        {
            s.worldX = anchor.getX();
            s.worldY = anchor.getY();
            s.worldPlane = anchor.getPlane();
        }
        doLootArea(s);
    }

    public StepResult executePowerDropInventory()
    {
        closeBankIfOpen();
        int droppable = Rs2Inventory.count(item -> item != null && script.isEligiblePowerDropItem(item));
        if (droppable <= 0)
        {
            return StepResult.safetyStop("Inventory full — no gathered or configured drop items to drop.");
        }
        int before = Rs2Inventory.count();
        Rs2Inventory.dropAll(item -> item != null && script.isEligiblePowerDropItem(item),
                humanizer.sessionInteractOrder());
        Global.sleep(220, 420);
        if (Rs2Inventory.isFull() && Rs2Inventory.count() >= before)
        {
            return StepResult.safetyStop("Inventory full — could not drop any eligible items.");
        }
        return StepResult.ok();
    }

    public void executeDropInventory(List<String> dropNames, List<String> keepTools)
    {
        executePowerDropInventory();
    }

    public void closeBankIfOpenPublic()
    {
        closeBankIfOpen();
    }

    // ---- Helpers ----

    private StepResult powerDropGatheredItems(GeneratedBlueprintModels.Step step)
    {
        List<String> keep = step.keepItemNames;
        int droppable = Rs2Inventory.count(item ->
                item != null
                        && script.isEligiblePowerDropItem(item)
                        && !GeneratedDropSafety.matchesAnyItemName(item.getName(), keep));
        if (droppable <= 0)
        {
            return StepResult.safetyStop("Inventory full — no gathered or configured drop items to drop.");
        }
        Rs2Inventory.dropAll(item ->
                item != null
                        && script.isEligiblePowerDropItem(item)
                        && !GeneratedDropSafety.matchesAnyItemName(item.getName(), keep),
                humanizer.sessionInteractOrder());
        return StepResult.ok();
    }

    private void drinkNeededBoostsIfInInventory()
    {
        if (Rs2Player.getRunEnergy() < 60)
        {
            Rs2ItemModel stam = findInventoryByPrefix(Rs2Potion.getStaminaPotion().toLowerCase(Locale.ROOT));
            if (stam != null)
            {
                Rs2Inventory.interact(stam, "Drink");
                Global.sleep(500, 750);
            }
        }
        if (Microbot.getClient().getBoostedSkillLevel(Skill.STRENGTH)
                <= Microbot.getClient().getRealSkillLevel(Skill.STRENGTH) + 3)
        {
            Rs2ItemModel combat = findInventoryFromList(Rs2Potion.getCombatPotionsVariants());
            if (combat != null)
            {
                Rs2Inventory.interact(combat, "Drink");
                Global.sleep(500, 750);
            }
        }
    }

    private InventorySetup resolveInventorySetup(String stepSetupName)
    {
        if (config.inventorySetup() != null)
        {
            return config.inventorySetup();
        }
        String name = nonEmpty(stepSetupName, config.inventorySetupFallback());
        if (name.isEmpty())
        {
            return null;
        }
        try
        {
            List<InventorySetup> all = MInventorySetupsPlugin.getInventorySetups();
            if (all != null)
            {
                for (InventorySetup s : all)
                {
                    if (s != null && name.equalsIgnoreCase(s.getName()))
                    {
                        return s;
                    }
                }
            }
        }
        catch (Throwable ignored)
        {
        }
        return null;
    }

    private String resolveBankChoice(String stepBank)
    {
        if (!config.useNearestBank() && config.bankLocation() != null)
        {
            return config.bankLocation().name();
        }
        return nonEmpty(stepBank, "NEAREST");
    }

    public boolean isStageAlreadySatisfied(GeneratedBlueprintModels.Step step)
    {
        if (step == null) return true;
        if (step.expectedEquippedItem != null && !step.expectedEquippedItem.trim().isEmpty())
        {
            if (Rs2Equipment.isWearing(step.expectedEquippedItem.trim()))
            {
                return true;
            }
        }
        if (step.expectedGainedItem != null && !step.expectedGainedItem.trim().isEmpty())
        {
            String want = step.expectedGainedItem.trim();
            if (Rs2Inventory.contains(want) || Rs2Equipment.isWearing(want))
            {
                return true;
            }
        }
        if (step.expectedPostX > 0 && step.expectedPostY > 0 && step.expectedPostPlane >= 0)
        {
            WorldPoint here = Rs2Player.getWorldLocation();
            WorldPoint post = new WorldPoint(step.expectedPostX, step.expectedPostY, step.expectedPostPlane);
            boolean wasDifferentPlaneOrFar = !step.hasWorldAnchor()
                    || step.worldPlane != step.expectedPostPlane
                    || new WorldPoint(step.worldX, step.worldY, step.worldPlane).distanceTo(post) > 20;
            if (wasDifferentPlaneOrFar && here != null && here.getPlane() == post.getPlane() && here.distanceTo(post) <= 12)
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Drains an entire NPC/object conversation (any number of Continue boxes, sprite boxes,
     * and Select-an-Option prompts) choosing exact recorded option texts in order.
     */
    private void drainDialogue(List<String> optionQueue)
    {
        Global.sleepUntil(() -> !script.isRunning() || isAnyDialogueOpen(), 4000);
        if (!isAnyDialogueOpen())
        {
            return;
        }

        int optIdx = 0;
        long lastDialogueSeenAt = System.currentTimeMillis();
        long hardDeadline = System.currentTimeMillis() + 90_000L;

        while (script.isRunning() && !Microbot.pauseAllScripts.get() && System.currentTimeMillis() < hardDeadline)
        {
            dismissQuestCompleteIfOpen();

            if (Rs2Dialogue.hasSelectAnOption())
            {
                lastDialogueSeenAt = System.currentTimeMillis();
                boolean picked = false;
                if (optionQueue != null && optIdx < optionQueue.size())
                {
                    String want = optionQueue.get(optIdx);
                    if (want != null && !want.trim().isEmpty())
                    {
                        picked = Rs2Dialogue.clickOption(want.trim(), false);
                        if (picked) optIdx++;
                    }
                }
                if (!picked && optionQueue != null)
                {
                    // Try any remaining option in queue in case an earlier branch was already passed
                    for (int k = optIdx; k < optionQueue.size(); k++)
                    {
                        String want = optionQueue.get(k);
                        if (want != null && !want.trim().isEmpty() && Rs2Dialogue.clickOption(want.trim(), false))
                        {
                            optIdx = k + 1;
                            picked = true;
                            break;
                        }
                    }
                }
                if (!picked)
                {
                    Rs2Dialogue.keyPressForDialogueOption(1);
                }
                Global.sleep(450, 750);
                continue;
            }

            if (Rs2Dialogue.hasContinue())
            {
                lastDialogueSeenAt = System.currentTimeMillis();
                Rs2Dialogue.clickContinue();
                Global.sleep(320, 620);
                continue;
            }

            if (Rs2Widget.isWidgetVisible(193, 0) || Rs2Widget.isWidgetVisible(229, 0))
            {
                lastDialogueSeenAt = System.currentTimeMillis();
                Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
                Global.sleep(380, 650);
                continue;
            }

            // Allow a brief grace window (1800ms) for multi-tick pauses/cutscenes between lines
            if (System.currentTimeMillis() - lastDialogueSeenAt > 1800L)
            {
                break;
            }
            Global.sleep(250, 400);
        }
    }

    private static boolean isAnyDialogueOpen()
    {
        return Rs2Dialogue.isInDialogue()
                || Rs2Dialogue.hasContinue()
                || Rs2Dialogue.hasSelectAnOption()
                || Rs2Widget.isWidgetVisible(193, 0)
                || Rs2Widget.isWidgetVisible(229, 0);
    }

    private static void dismissQuestCompleteIfOpen()
    {
        if (Rs2Widget.isWidgetVisible(153, 16))
        {
            Rs2Widget.clickWidget(153, 16);
            Global.sleep(300, 500);
        }
    }

    private static boolean isDoorOrGateOpenAction(GeneratedBlueprintModels.Step step)
    {
        if (step == null || step.action == null || !step.action.trim().equalsIgnoreCase("Open")) return false;
        String n = step.targetName == null ? "" : step.targetName.toLowerCase(Locale.ROOT);
        return n.contains("door") || n.contains("gate") || n.contains("curtain");
    }

    private boolean hasConditionItem(GeneratedBlueprintModels.Step step)
    {
        String name = nonEmpty(step.conditionItemName,
                "USE_ITEM_ON_OBJECT".equals(step.type) ? step.secondaryItemName : step.targetName);
        if (!name.isEmpty()) return Rs2Inventory.contains(name);
        int id = step.conditionItemId > 0 ? step.conditionItemId
                : ("USE_ITEM_ON_OBJECT".equals(step.type) ? step.secondaryItemId : step.targetId);
        return id > 0 && Rs2Inventory.contains(id);
    }

    private Rs2TileObjectModel findObject(GeneratedBlueprintModels.Step step)
    {
        WorldPoint anchor = step.hasWorldAnchor() ? new WorldPoint(step.worldX, step.worldY, step.worldPlane) : null;
        int radius = Math.max(8, step.searchRadius);

        // 1. Exact-tile priority (<= 2 tiles of recorded anchor) so Doors/Stairs/Barrels never click the wrong house!
        if (anchor != null)
        {
            if (step.targetId > 0)
            {
                Rs2TileObjectModel exactId = Microbot.getRs2TileObjectCache().query()
                        .withId(step.targetId).within(anchor, 2).nearest();
                if (exactId != null) return exactId;
            }
            if (step.targetName != null && !step.targetName.trim().isEmpty())
            {
                Rs2TileObjectModel exactName = Microbot.getRs2TileObjectCache().query()
                        .withName(step.targetName.trim()).within(anchor, 2).nearest();
                if (exactName != null) return exactName;
            }
        }

        // 2. Wider anchor radius fallback (trees, rocks, dynamic spawns)
        if (step.targetId > 0)
        {
            var q = Microbot.getRs2TileObjectCache().query().withId(step.targetId);
            if (anchor != null) q = q.within(anchor, radius);
            Rs2TileObjectModel found = q.nearest();
            if (found != null) return found;
        }
        if (step.targetName != null && !step.targetName.trim().isEmpty())
        {
            var q = Microbot.getRs2TileObjectCache().query().withName(step.targetName.trim());
            if (anchor != null) q = q.within(anchor, radius);
            Rs2TileObjectModel found = q.nearest();
            if (found != null) return found;
            if (!isDoorOrGateOpenAction(step))
            {
                found = Microbot.getRs2TileObjectCache().query().withName(step.targetName.trim()).nearest();
                if (found != null) return found;
            }
        }
        if (step.targetId > 0 && !isDoorOrGateOpenAction(step))
        {
            return Microbot.getRs2TileObjectCache().query().withId(step.targetId).nearest();
        }
        return null;
    }

    private Rs2NpcModel findNpc(GeneratedBlueprintModels.Step step, boolean preferAvailableForCombat)
    {
        WorldPoint anchor = step.hasWorldAnchor() ? new WorldPoint(step.worldX, step.worldY, step.worldPlane) : null;
        int radius = Math.max(10, step.searchRadius);
        if (step.targetName != null && !step.targetName.trim().isEmpty())
        {
            String name = step.targetName.trim();
            if (preferAvailableForCombat)
            {
                var q = Microbot.getRs2NpcCache().query().withName(name)
                        .where(n -> n.getNpc() != null && !n.getNpc().isDead() && !n.isInteractingWithPlayer());
                if (anchor != null) q = q.within(anchor, radius);
                Rs2NpcModel found = q.nearest();
                if (found != null) return found;
            }
            var q = Microbot.getRs2NpcCache().query().withName(name);
            if (anchor != null) q = q.within(anchor, radius);
            Rs2NpcModel found = q.nearest();
            if (found != null) return found;
        }
        if (step.targetId > 0)
        {
            var q = Microbot.getRs2NpcCache().query().withId(step.targetId);
            if (anchor != null) q = q.within(anchor, radius);
            Rs2NpcModel found = q.nearest();
            if (found != null) return found;
            return Microbot.getRs2NpcCache().query().withId(step.targetId).nearest();
        }
        return null;
    }

    private void walkNearAnchorIfFar(GeneratedBlueprintModels.Step step, int maxDistance)
    {
        if (!step.hasWorldAnchor()) return;
        WorldPoint cur = Rs2Player.getWorldLocation();
        WorldPoint anchor = new WorldPoint(step.worldX, step.worldY, step.worldPlane);
        if (cur == null || cur.getPlane() != anchor.getPlane() || cur.distanceTo(anchor) > maxDistance)
        {
            walker.walkTo(humanizer.jitterWalkableTile(anchor), Math.min(5, Math.max(2, step.walkTolerance)));
        }
    }

    private boolean ensureBankOpen(String bankChoice)
    {
        if (Rs2Bank.isOpen()) return true;
        return walker.walkToBankAndOpen(resolveBankChoice(bankChoice));
    }

    private void closeBankIfOpen()
    {
        if (Rs2Bank.isOpen())
        {
            Rs2Bank.closeBank();
            Global.sleepUntil(() -> !Rs2Bank.isOpen(), 2000);
        }
    }

    private static Rs2ItemModel findInventoryByPrefix(String lowerPrefix)
    {
        if (lowerPrefix == null || lowerPrefix.isEmpty()) return null;
        return Rs2Inventory.get(i -> i != null && i.getName() != null
                && i.getName().toLowerCase(Locale.ROOT).contains(lowerPrefix));
    }

    private static Rs2ItemModel findInventoryFromList(List<String> variants)
    {
        if (variants == null || variants.isEmpty()) return null;
        return Rs2Inventory.get(i ->
        {
            if (i == null || i.getName() == null) return false;
            String n = i.getName().toLowerCase(Locale.ROOT);
            for (String v : variants)
            {
                if (v != null && n.contains(v.toLowerCase(Locale.ROOT))) return true;
            }
            return false;
        });
    }

    private static List<String> parseCommaList(String csv)
    {
        List<String> out = new ArrayList<>();
        if (csv == null || csv.trim().isEmpty()) return out;
        for (String p : csv.split(","))
        {
            String clean = p.trim().toLowerCase(Locale.ROOT);
            if (!clean.isEmpty()) out.add(clean);
        }
        return out;
    }

    private static Rs2Spells parseSpell(String name)
    {
        if (name == null || name.trim().isEmpty()) return null;
        try { return Rs2Spells.valueOf(name.trim().toUpperCase(Locale.ROOT).replace(' ', '_')); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    private static Rs2CombatSpells parseCombatSpell(String name)
    {
        if (name == null || name.trim().isEmpty()) return null;
        try { return Rs2CombatSpells.valueOf(name.trim().toUpperCase(Locale.ROOT).replace(' ', '_')); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    private static Rs2PrayerEnum parsePrayer(String name)
    {
        if (name == null || name.trim().isEmpty()) return null;
        try { return Rs2PrayerEnum.valueOf(name.trim().toUpperCase(Locale.ROOT).replace(' ', '_')); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    private static String stripChargeSuffix(String name)
    {
        if (name == null) return "";
        return name.replaceAll("\\s*\\(\\d+\\)\\s*$", "").trim();
    }

    private static String nonEmpty(String primary, String fallback)
    {
        return (primary != null && !primary.trim().isEmpty()) ? primary.trim() : (fallback == null ? "" : fallback.trim());
    }
}
