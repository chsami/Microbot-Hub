package net.runelite.client.plugins.microbot.droscriptmaker.analysis;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.io.RecordedEvent;
import net.runelite.client.plugins.microbot.droscriptmaker.io.RecordedTickState;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.droscriptmaker.model.WaitCondition;

/**
 * Translates raw [Dro] Recorder events + tick snapshots into clean, semantic Microbot API steps:
 *  - Reconstructs WALK destinations from tick snapshots when menu_click omits world coords
 *  - Filters UI noise, Ctrl+F8 mistake windows, aborted misclicks, failed actions, and zero-op detours
 *  - Recovers keyboard-pressed dialogue options (1/2/3/4) from dialogue_changed transitions
 *  - Folds multi-line conversations into atomic drainsDialogue + dialogueOptions[] steps
 *  - Infers exact WaitConditions and per-stage live postconditions from tick deltas
 */
public final class MicrobotApiMatcher
{
    private static final int GROUP_BANK_MAIN = 12;
    private static final int GROUP_BANK_INVENTORY = 15;
    private static final int GROUP_SETTINGS_SIDE = 116;
    private static final int GROUP_SETTINGS_ALL = 134;
    private static final int GROUP_INVENTORY = 149;
    private static final int GROUP_QUEST_COMPLETE = 153;
    private static final int GROUP_MINIMAP_ORBS = 160;
    private static final int GROUP_CHATBOX_SEARCH = 162;
    private static final int GROUP_DEPOSIT_BOX = 192;
    private static final int GROUP_DIALOG_SPRITE = 193;
    private static final int GROUP_DIALOG_PLAYER = 217;
    private static final int GROUP_SPELLBOOK = 218;
    private static final int GROUP_DIALOG_OPTION = 219;
    private static final int GROUP_DIALOG_MESSAGE = 229;
    private static final int GROUP_DIALOG_NPC = 231;
    private static final int GROUP_SKILL_MULTI = 270;
    private static final int GROUP_EQUIPMENT = 387;
    private static final int GROUP_GRAND_EXCHANGE = 465;
    private static final int GROUP_PRAYER = 541;
    private static final int GROUP_TOPLEVEL_RESIZABLE = 161;
    private static final int GROUP_TOPLEVEL_CLASSIC = 548;
    private static final int GROUP_TOPLEVEL_STRETCH = 164;

    private static final Pattern NUMBER_SUFFIX = Pattern.compile(".*-(\\d+)$");

    public static final class MatchOutput
    {
        public final List<ScriptStep> steps = new ArrayList<>();
        public final Set<String> detectedFoods = new LinkedHashSet<>();
        public final Set<String> detectedPrayerPotions = new LinkedHashSet<>();
        public int filteredNoiseClicks;
        public int filteredMistakeClicks;
    }

    private MicrobotApiMatcher()
    {
    }

    public static MatchOutput match(ParsedRecording recording, boolean filterMistakeWindows)
    {
        MatchOutput out = new MatchOutput();
        List<RecordedEvent> clicks = new ArrayList<>();
        List<RecordedEvent> dialogues = new ArrayList<>();
        List<RecordedEvent> gameMessages = new ArrayList<>();

        for (RecordedEvent ev : recording.events)
        {
            if ("menu_click".equals(ev.type))
            {
                if (ev.widgetGroupId() == GROUP_QUEST_COMPLETE)
                {
                    recording.sawQuestComplete = true;
                    out.filteredNoiseClicks++;
                    continue;
                }
                if (isNoiseClick(ev))
                {
                    out.filteredNoiseClicks++;
                    continue;
                }
                if (filterMistakeWindows && isInsideMistakeWindow(ev.tick, recording.mistakeTicks))
                {
                    out.filteredMistakeClicks++;
                    continue;
                }
                clicks.add(ev);
            }
            else if ("dialogue_changed".equals(ev.type))
            {
                dialogues.add(ev);
            }
            else if ("game_message".equals(ev.type))
            {
                gameMessages.add(ev);
            }
        }

        List<ScriptStep> rawSteps = new ArrayList<>();
        int stepCounter = 1;

        for (int i = 0; i < clicks.size(); i++)
        {
            RecordedEvent click = clicks.get(i);
            RecordedEvent nextClick = (i + 1 < clicks.size()) ? clicks.get(i + 1) : null;
            int nextTick = nextClick != null ? nextClick.tick : (click.tick + 12);

            // Drop aborted misclicks (clicked an object/NPC and immediately walked/clicked elsewhere <= 2 ticks later with zero effect)
            if (isAbortedMisclick(recording, click, nextClick, dialogues))
            {
                out.filteredNoiseClicks++;
                continue;
            }

            // Drop clicks that immediately produced a failure game message with zero world/inventory/dialogue effect
            if (isFailedClick(recording, click, nextTick, dialogues, gameMessages))
            {
                out.filteredNoiseClicks++;
                continue;
            }

            // Handle 2-click target combinations: WIDGET_TARGET -> WIDGET_TARGET_ON_*
            if ("WIDGET_TARGET".equals(click.action) && nextClick != null
                    && nextClick.action != null && nextClick.action.startsWith("WIDGET_TARGET_ON_")
                    && (nextClick.tick - click.tick) <= 10)
            {
                int afterPairTick = (i + 2 < clicks.size()) ? clicks.get(i + 2).tick : (nextClick.tick + 12);
                ScriptStep combined = matchTwoClickTarget(recording, click, nextClick, afterPairTick, dialogues);
                if (combined != null)
                {
                    combined.id = "step_" + (stepCounter++);
                    rawSteps.add(combined);
                    i++;
                    continue;
                }
            }

            ScriptStep step = matchSingleClick(recording, click, nextTick, dialogues, out);
            if (step != null)
            {
                step.id = "step_" + (stepCounter++);
                rawSteps.add(step);
            }
        }

        // Pass 1: Fold dialogues (both clicked & keyboard-pressed 1/2/3/4 options!) onto the triggering step
        List<ScriptStep> folded = foldDialoguesAndRecoverKeyboardOptions(rawSteps, dialogues);

        // Pass 2: Coalesce walks, drops, counted repeats, and duplicate clicks safely
        List<ScriptStep> distilled = coalesceAndInferConditions(folded, recording);

        // Pass 2.5: Hoist protection/combat prayers enabled mid-fight BEFORE the Attack step!
        distilled = hoistMidCombatPrayers(distilled);

        // Pass 3: Remove zero-op staircase/ladder detours (climb up -> zero actions -> climb right back down)
        List<ScriptStep> pruned = pruneZeroOpPlaneDetours(distilled, recording);

        // Pass 4: Annotate per-stage live postconditions (gained item, worn item, immediate plane/area jump)
        annotateStagePostconditions(pruned, recording);

        for (int idx = 0; idx < pruned.size(); idx++)
        {
            pruned.get(idx).id = "step_" + (idx + 1);
        }
        out.steps.addAll(pruned);
        return out;
    }

    private static boolean isNoiseClick(RecordedEvent click)
    {
        if (click.consumedAtCapture)
        {
            return true;
        }
        String opt = click.option == null ? "" : click.option.trim();
        String act = click.action == null ? "" : click.action.trim();
        String tgt = click.cleanTarget == null ? "" : click.cleanTarget.trim();
        if (opt.equalsIgnoreCase("Cancel") || opt.equalsIgnoreCase("Examine")
                || opt.equalsIgnoreCase("Look North") || opt.equalsIgnoreCase("Toggle Run")
                || opt.equalsIgnoreCase("Floating World Map")
                || act.startsWith("EXAMINE_") || "CANCEL".equals(act))
        {
            return true;
        }
        int group = click.widgetGroupId();
        // Transient Grand Exchange browsing/buying clicks, chatbox search dropdown, & OSRS Settings panels
        if (group == GROUP_GRAND_EXCHANGE || group == GROUP_CHATBOX_SEARCH
                || group == GROUP_SETTINGS_SIDE || group == GROUP_SETTINGS_ALL)
        {
            return true;
        }
        if (act.startsWith("NPC_") && opt.equalsIgnoreCase("Exchange")
                && tgt.toLowerCase(Locale.ROOT).contains("grand exchange"))
        {
            return true;
        }
        // Tab switching clicks on toplevel HUD (Microbot opens tabs automatically)
        if ((group == GROUP_TOPLEVEL_RESIZABLE || group == GROUP_TOPLEVEL_CLASSIC || group == GROUP_TOPLEVEL_STRETCH)
                && ("CC_OP".equals(act) || "CC_OP_LOW_PRIORITY".equals(act)))
        {
            String lower = opt.toLowerCase(Locale.ROOT);
            if (lower.contains("inventory") || lower.contains("prayer") || lower.contains("magic")
                    || lower.contains("worn equipment") || lower.contains("combat options")
                    || lower.contains("skills") || lower.contains("settings") || lower.contains("logout")
                    || lower.contains("quest") || lower.contains("friends") || lower.contains("chat")
                    || lower.contains("music") || lower.contains("emotes"))
            {
                return true;
            }
        }
        return false;
    }

    private static boolean isAbortedMisclick(
            ParsedRecording recording,
            RecordedEvent click,
            RecordedEvent nextClick,
            List<RecordedEvent> dialogues)
    {
        if (nextClick == null || click.tick < 0) return false;
        String act = click.action == null ? "" : click.action;
        boolean isWorldInteract = act.startsWith("GAME_OBJECT_") || act.startsWith("NPC_");
        if (!isWorldInteract) return false;

        int dt = nextClick.tick - click.tick;
        if (dt < 0 || dt > 2) return false;

        // If the very next click within 0-2 ticks is WALK or a DIFFERENT object/NPC, check if click had any effect!
        boolean changedMind = "WALK".equals(nextClick.action)
                || (nextClick.action != null && (nextClick.action.startsWith("GAME_OBJECT_") || nextClick.action.startsWith("NPC_"))
                && !click.cleanTarget.equalsIgnoreCase(nextClick.cleanTarget));
        if (!changedMind) return false;

        if (hadDialogueInRange(dialogues, click.tick, nextClick.tick)) return false;
        if (!recording.inventoryDelta(Math.max(0, click.tick - 1), nextClick.tick).isEmpty()) return false;

        RecordedTickState before = recording.tickAtOrBefore(click.tick);
        RecordedTickState after = recording.tickAtOrBefore(nextClick.tick);
        if (before != null && after != null)
        {
            if (before.worldPlane != after.worldPlane) return false;
            if (manhattan(before.worldX, before.worldY, after.worldX, after.worldY) > 6) return false;
            if (after.animation > 0) return false;
        }
        return true;
    }

    private static boolean isFailedClick(
            ParsedRecording recording,
            RecordedEvent click,
            int nextTick,
            List<RecordedEvent> dialogues,
            List<RecordedEvent> gameMessages)
    {
        if (click.tick < 0 || gameMessages.isEmpty()) return false;
        int end = Math.min(nextTick, click.tick + 3);
        boolean sawFailureMsg = false;
        for (RecordedEvent gm : gameMessages)
        {
            if (gm.tick >= click.tick && gm.tick <= end && gm.message != null)
            {
                String m = gm.message.toLowerCase(Locale.ROOT);
                if (m.contains("you must complete") || m.contains("can't reach")
                        || m.contains("nothing interesting happens") || m.contains("you cannot"))
                {
                    sawFailureMsg = true;
                    break;
                }
            }
        }
        if (!sawFailureMsg) return false;
        if (hadDialogueInRange(dialogues, click.tick, end)) return false;
        if (!recording.inventoryDelta(Math.max(0, click.tick - 1), end).isEmpty()) return false;

        RecordedTickState before = recording.tickAtOrBefore(click.tick);
        RecordedTickState after = recording.tickAtOrBefore(end);
        if (before != null && after != null)
        {
            if (before.worldPlane != after.worldPlane) return false;
            if (manhattan(before.worldX, before.worldY, after.worldX, after.worldY) > 8) return false;
        }
        return true;
    }

    private static boolean isInsideMistakeWindow(int tick, List<Integer> mistakeTicks)
    {
        if (mistakeTicks == null || mistakeTicks.isEmpty() || tick < 0) return false;
        for (int mTick : mistakeTicks)
        {
            if (tick >= mTick - 8 && tick <= mTick + 1) return true;
        }
        return false;
    }

    private static ScriptStep matchTwoClickTarget(
            ParsedRecording recording,
            RecordedEvent first,
            RecordedEvent second,
            int nextTick,
            List<RecordedEvent> dialogues)
    {
        int firstGroup = first.widgetGroupId();
        String secondAction = second.action;

        if (firstGroup == GROUP_SPELLBOOK)
        {
            String spellLabel = first.cleanTarget;
            String rs2Spell = SpellAndPrayerCatalog.matchRs2Spell(spellLabel);

            if ("WIDGET_TARGET_ON_WIDGET".equals(secondAction) && second.widgetGroupId() == GROUP_INVENTORY)
            {
                String itemName = extractSecondaryName(second.cleanTarget, recording.resolveItemName(second.itemId, ""));
                ScriptStep s = baseStep(recording, first);
                if ("HIGH_LEVEL_ALCHEMY".equals(rs2Spell) || "LOW_LEVEL_ALCHEMY".equals(rs2Spell))
                {
                    s.type = StepActionType.ALCH_ITEM;
                    s.spellName = rs2Spell;
                    s.targetId = second.itemId;
                    s.targetName = itemName;
                    s.label = ("HIGH_LEVEL_ALCHEMY".equals(rs2Spell) ? "High Alch " : "Low Alch ") + itemName;
                    s.waitCondition = WaitCondition.WAIT_WHILE_ANIMATING;
                    s.delayAfterMs = 650;
                    return s;
                }
                s.type = StepActionType.CAST_SPELL_ON_ITEM;
                s.spellName = rs2Spell.isEmpty() ? spellLabel : rs2Spell;
                s.targetId = second.itemId;
                s.targetName = itemName;
                s.widgetGroup = firstGroup;
                s.widgetChild = first.widgetChildId();
                s.label = "Cast " + spellLabel + " on " + itemName;
                s.waitCondition = WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
                return s;
            }

            if ("WIDGET_TARGET_ON_NPC".equals(secondAction))
            {
                String npcName = !second.resolvedNpcName.isEmpty()
                        ? second.resolvedNpcName
                        : extractSecondaryName(second.cleanTarget, "NPC");
                ScriptStep s = baseStep(recording, second);
                s.type = StepActionType.CAST_SPELL_ON_NPC;
                s.spellName = rs2Spell.isEmpty() ? spellLabel : rs2Spell;
                s.targetId = second.resolvedNpcId;
                s.targetName = npcName;
                s.widgetGroup = firstGroup;
                s.widgetChild = first.widgetChildId();
                s.label = "Cast " + spellLabel + " on " + npcName;
                s.waitCondition = WaitCondition.WAIT_WHILE_ANIMATING;
                return s;
            }
        }

        String firstItemName = recording.resolveItemName(first.itemId, extractPrimaryName(first.cleanTarget));
        if ("WIDGET_TARGET_ON_WIDGET".equals(secondAction) && second.widgetGroupId() == GROUP_INVENTORY)
        {
            String secondItemName = recording.resolveItemName(second.itemId, extractSecondaryName(second.cleanTarget, ""));
            ScriptStep s = baseStep(recording, first);
            s.type = StepActionType.COMBINE_ITEMS;
            s.targetId = first.itemId;
            s.targetName = firstItemName;
            s.secondaryItemId = second.itemId;
            s.secondaryItemName = secondItemName;
            s.label = "Combine " + firstItemName + " + " + secondItemName;
            // Instant combines (no Make-All dialog) should wait for inventory change, NOT 4.5s for a dialogue!
            boolean openedMultiDialogue = hasMakeAllOrOptionDialogueInRange(dialogues, second.tick, Math.min(nextTick, second.tick + 5));
            s.waitCondition = openedMultiDialogue ? WaitCondition.WAIT_FOR_DIALOGUE : WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
            s.delayAfterMs = 500;
            return s;
        }

        if ("WIDGET_TARGET_ON_GAME_OBJECT".equals(secondAction))
        {
            String objName = !second.resolvedObjectName.isEmpty()
                    ? second.resolvedObjectName
                    : extractSecondaryName(second.cleanTarget, "Object");
            ScriptStep s = baseStep(recording, second);
            s.type = StepActionType.USE_ITEM_ON_OBJECT;
            s.secondaryItemId = first.itemId;
            s.secondaryItemName = firstItemName;
            s.targetId = second.resolvedId > 0 ? second.resolvedId : second.identifier;
            s.targetName = objName;
            s.action = "Use";
            s.label = "Use " + firstItemName + " on " + objName;
            s.waitCondition = inferObjectWait(recording, second, nextTick, dialogues);
            return s;
        }

        if ("WIDGET_TARGET_ON_NPC".equals(secondAction))
        {
            String npcName = !second.resolvedNpcName.isEmpty()
                    ? second.resolvedNpcName
                    : extractSecondaryName(second.cleanTarget, "NPC");
            ScriptStep s = baseStep(recording, second);
            s.type = StepActionType.USE_ITEM_ON_NPC;
            s.secondaryItemId = first.itemId;
            s.secondaryItemName = firstItemName;
            s.targetId = second.resolvedNpcId;
            s.targetName = npcName;
            s.action = "Use";
            s.label = "Use " + firstItemName + " on " + npcName;
            s.waitCondition = hadDialogueInRange(dialogues, second.tick, Math.min(nextTick, second.tick + 8))
                    ? WaitCondition.WAIT_FOR_DIALOGUE
                    : WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
            return s;
        }

        return null;
    }

    private static ScriptStep matchSingleClick(
            ParsedRecording recording,
            RecordedEvent click,
            int nextTick,
            List<RecordedEvent> dialogues,
            MatchOutput out)
    {
        String action = click.action == null ? "" : click.action;
        String option = click.option == null ? "" : click.option.trim();
        String lowerOpt = option.toLowerCase(Locale.ROOT);
        int group = click.widgetGroupId();

        // 1. Walking — reconstruct destination from session tick snapshots when resolvedTarget.world is omitted!
        if ("WALK".equals(action))
        {
            int wx = click.targetWorldX;
            int wy = click.targetWorldY;
            int wp = click.targetWorldPlane;
            if (wx <= 0 || wy <= 0)
            {
                RecordedTickState settled = recording.tickAtOrBefore(Math.max(click.tick, nextTick - 1));
                if (settled != null && settled.worldX > 0 && settled.worldY > 0)
                {
                    wx = settled.worldX;
                    wy = settled.worldY;
                    wp = settled.worldPlane;
                }
                else
                {
                    wx = click.playerWorldX;
                    wy = click.playerWorldY;
                    wp = click.playerWorldPlane;
                }
            }
            if (wx <= 0 || wy <= 0) return null;
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.WALK_TO;
            s.worldX = wx;
            s.worldY = wy;
            s.worldPlane = wp;
            s.label = "Walk to (" + wx + ", " + wy + ", " + wp + ")";
            s.waitCondition = WaitCondition.WAIT_UNTIL_NEAR_TILE;
            return s;
        }

        // 2. Game Objects (Banks, Deposit Boxes, Doors, Stairs, Trees, etc.)
        if (action.startsWith("GAME_OBJECT_"))
        {
            String objName = !click.resolvedObjectName.isEmpty() ? click.resolvedObjectName : click.cleanTarget;
            String lowerObj = objName.toLowerCase(Locale.ROOT);
            int objId = click.resolvedId > 0 ? click.resolvedId : click.identifier;

            if (lowerOpt.equals("bank") || (lowerOpt.equals("use") && lowerObj.contains("bank")))
            {
                ScriptStep s = baseStep(recording, click);
                s.type = StepActionType.BANK_OPEN;
                s.targetId = objId;
                s.targetName = objName;
                s.action = option;
                s.label = "Open Bank (" + (objName.isEmpty() ? "Nearest" : objName) + ")";
                s.waitCondition = WaitCondition.WAIT_FOR_BANK_OPEN;
                return s;
            }
            if (lowerOpt.equals("deposit") && lowerObj.contains("deposit"))
            {
                ScriptStep s = baseStep(recording, click);
                s.type = StepActionType.DEPOSIT_BOX_OPEN;
                s.targetId = objId;
                s.targetName = objName;
                s.action = option;
                s.label = "Open Deposit Box";
                s.waitCondition = WaitCondition.WAIT_FOR_BANK_OPEN;
                return s;
            }
            // Skip incidental "Close Door" clicks (closing a door behind yourself rarely matters and can block pathing)
            if (lowerOpt.equals("close") && (lowerObj.contains("door") || lowerObj.contains("gate")))
            {
                return null;
            }

            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.INTERACT_OBJECT;
            s.targetId = objId;
            s.targetName = objName;
            s.action = option;
            s.label = option + " " + objName;
            s.waitCondition = inferObjectWait(recording, click, nextTick, dialogues);
            return s;
        }

        // 3. NPCs
        if (action.startsWith("NPC_"))
        {
            String npcName = !click.resolvedNpcName.isEmpty() ? click.resolvedNpcName : stripCombatLevel(click.cleanTarget);
            int npcId = click.resolvedNpcId > 0 ? click.resolvedNpcId : click.identifier;

            if (lowerOpt.equals("bank"))
            {
                ScriptStep s = baseStep(recording, click);
                s.type = StepActionType.BANK_OPEN;
                s.targetId = npcId;
                s.targetName = npcName;
                s.action = "Bank";
                s.label = "Open Bank (" + npcName + ")";
                s.waitCondition = WaitCondition.WAIT_FOR_BANK_OPEN;
                return s;
            }

            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.INTERACT_NPC;
            s.targetId = npcId;
            s.targetName = npcName;
            s.action = option;
            s.label = option + " " + npcName;
            if (lowerOpt.equals("attack"))
            {
                s.waitCondition = WaitCondition.WAIT_FOR_COMBAT_END;
                s.timeoutMs = 30000;
            }
            else if (lowerOpt.equals("talk-to"))
            {
                s.waitCondition = WaitCondition.WAIT_FOR_DIALOGUE;
            }
            else
            {
                s.waitCondition = inferObjectWait(recording, click, nextTick, dialogues);
            }
            return s;
        }

        // 4. Ground items
        if (action.startsWith("GROUND_ITEM_"))
        {
            String itemName = !click.resolvedName.isEmpty() ? click.resolvedName : stripStackCount(click.cleanTarget);
            int itemId = click.resolvedId > 0 ? click.resolvedId : click.identifier;
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.LOOT_GROUND_ITEM;
            s.targetId = itemId;
            s.targetName = itemName;
            s.action = option.isEmpty() ? "Take" : option;
            s.label = "Loot " + itemName;
            s.waitCondition = WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
            return s;
        }

        // 5. Bank Main (12) & Bank Inventory (15)
        if (group == GROUP_BANK_MAIN || group == GROUP_BANK_INVENTORY)
        {
            return matchBankClick(recording, click, nextTick);
        }

        // 6. Deposit Box (192)
        if (group == GROUP_DEPOSIT_BOX)
        {
            ScriptStep s = baseStep(recording, click);
            if (lowerOpt.contains("deposit inventory") || lowerOpt.contains("deposit all"))
            {
                s.type = StepActionType.DEPOSIT_BOX_DEPOSIT_ALL;
                s.label = "Deposit Box: Deposit All";
                s.waitCondition = WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
                return s;
            }
            if (lowerOpt.equals("close"))
            {
                s.type = StepActionType.DEPOSIT_BOX_CLOSE;
                s.label = "Close Deposit Box";
                s.waitCondition = WaitCondition.WAIT_FOR_BANK_CLOSED;
                return s;
            }
            return null;
        }

        // 7. Skill Make-X / Production (270)
        if (group == GROUP_SKILL_MULTI)
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.MAKE_ALL_DIALOG;
            s.widgetGroup = group;
            s.widgetChild = click.widgetChildId();
            s.targetName = click.cleanTarget.isEmpty() ? option : click.cleanTarget;
            s.action = option;
            s.label = "Produce: " + (s.targetName.isEmpty() ? "Make All" : s.targetName);
            s.waitCondition = WaitCondition.WAIT_WHILE_ANIMATING;
            s.timeoutMs = 45000;
            return s;
        }

        // 8. Dialogue interfaces (will be folded onto the preceding NPC/object step in Pass 1!)
        if (group == GROUP_DIALOG_NPC || group == GROUP_DIALOG_PLAYER
                || group == GROUP_DIALOG_MESSAGE || group == GROUP_DIALOG_SPRITE
                || ("WIDGET_CONTINUE".equals(action) && group != GROUP_DIALOG_OPTION))
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.DIALOGUE_CONTINUE;
            s.label = "Dialogue: Continue";
            s.waitCondition = WaitCondition.NONE;
            s.delayAfterMs = 350;
            return s;
        }
        if (group == GROUP_DIALOG_OPTION)
        {
            String optText = resolveDialogueOptionText(dialogues, click.tick, click.param0);
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.DIALOGUE_OPTION;
            s.widgetIndex = click.param0;
            s.dialogueText = optText;
            s.label = optText.isEmpty() ? ("Dialogue: Option #" + click.param0) : ("Dialogue: \"" + optText + "\"");
            s.waitCondition = WaitCondition.NONE;
            s.delayAfterMs = 400;
            return s;
        }

        // 9. Inventory Interface (149)
        if (group == GROUP_INVENTORY && (click.itemId > 0 || !click.cleanTarget.isEmpty()))
        {
            String itemName = recording.resolveItemName(click.itemId, extractPrimaryName(click.cleanTarget));
            if (lowerOpt.equals("drop"))
            {
                ScriptStep s = baseStep(recording, click);
                s.type = StepActionType.INVENTORY_DROP;
                s.targetId = click.itemId;
                s.targetName = itemName;
                s.action = "Drop";
                s.label = "Drop " + itemName;
                s.waitCondition = WaitCondition.NONE;
                s.delayAfterMs = 200;
                return s;
            }
            if (lowerOpt.equals("eat")) out.detectedFoods.add(itemName);
            else if (lowerOpt.equals("drink") && isPrayerPotionName(itemName)) out.detectedPrayerPotions.add(itemName);

            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.INVENTORY_INTERACT;
            s.targetId = click.itemId;
            s.targetName = itemName;
            s.action = option;
            s.label = capitalize(option) + " " + itemName;
            if (lowerOpt.equals("wear") || lowerOpt.equals("wield") || lowerOpt.equals("equip"))
            {
                s.action = capitalize(option);
                s.waitCondition = WaitCondition.NONE;
                s.delayAfterMs = 450;
            }
            else if (lowerOpt.equals("eat") || lowerOpt.equals("drink") || lowerOpt.equals("bury") || lowerOpt.equals("clean"))
            {
                s.waitCondition = WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
            }
            else
            {
                s.waitCondition = didTeleportOrMoveFar(recording, click.tick, nextTick)
                        ? WaitCondition.WAIT_FOR_PLANE_CHANGE : WaitCondition.NONE;
            }
            return s;
        }

        // 10. Equipment Interface (387) — only worn item interactions; non-item tab buttons
        // (e.g. "View equipment stats", "View guide prices") fall through to WIDGET_CLICK below.
        if (group == GROUP_EQUIPMENT)
        {
            String itemName = recording.resolveItemName(click.itemId, click.cleanTarget);
            if (click.itemId > 0 || !itemName.isEmpty())
            {
                ScriptStep s = baseStep(recording, click);
                s.type = StepActionType.EQUIPMENT_INTERACT;
                s.targetId = click.itemId;
                s.targetName = itemName;
                s.action = option;
                s.label = "Equipment: " + (option.isEmpty() ? "Use" : option) + (itemName.isEmpty() ? "" : " " + itemName);
                s.waitCondition = ("remove".equalsIgnoreCase(option) || "check".equalsIgnoreCase(option))
                        ? WaitCondition.NONE
                        : WaitCondition.WAIT_FOR_PLANE_CHANGE;
                return s;
            }
        }

        // 11. Spellbook (218)
        if (group == GROUP_SPELLBOOK)
        {
            String spellLabel = click.cleanTarget.isEmpty() ? option : click.cleanTarget;
            String rs2Spell = SpellAndPrayerCatalog.matchRs2Spell(spellLabel);
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.CAST_SPELL;
            s.spellName = rs2Spell.isEmpty() ? spellLabel : rs2Spell;
            s.widgetGroup = group;
            s.widgetChild = click.widgetChildId();
            s.label = "Cast " + spellLabel;
            s.waitCondition = spellLabel.toLowerCase(Locale.ROOT).contains("teleport")
                    ? WaitCondition.WAIT_FOR_PLANE_CHANGE
                    : WaitCondition.WAIT_WHILE_ANIMATING;
            return s;
        }

        // 12. Prayer book (541) & Quick-prayers orb (160)
        if (group == GROUP_PRAYER)
        {
            String prayerName = SpellAndPrayerCatalog.matchRs2Prayer(click.cleanTarget);
            if (!prayerName.isEmpty())
            {
                ScriptStep s = baseStep(recording, click);
                s.type = StepActionType.TOGGLE_PRAYER;
                s.prayerName = prayerName;
                s.toggleOn = !lowerOpt.contains("deactivate");
                s.label = (s.toggleOn ? "Enable " : "Disable ") + click.cleanTarget;
                s.waitCondition = WaitCondition.NONE;
                s.delayAfterMs = 250;
                return s;
            }
        }
        if (group == GROUP_MINIMAP_ORBS && lowerOpt.contains("quick-prayers"))
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.TOGGLE_QUICK_PRAYER;
            s.toggleOn = lowerOpt.contains("activate");
            s.label = (s.toggleOn ? "Enable" : "Disable") + " Quick Prayers";
            s.waitCondition = WaitCondition.NONE;
            s.delayAfterMs = 250;
            return s;
        }

        // 13. Generic fallback widget click (skip generic "Close" buttons on popups/jewellery boxes when teleport happened)
        if (group > 0 && !option.isEmpty())
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.WIDGET_CLICK;
            s.widgetGroup = group;
            s.widgetChild = click.widgetChildId();
            s.widgetIndex = click.resolvedWidgetIndex >= 0 ? click.resolvedWidgetIndex : click.param0;
            s.action = option;
            s.targetName = click.cleanTarget;
            s.label = "Widget: " + option + (click.cleanTarget.isEmpty() ? "" : " " + click.cleanTarget);
            s.confidence = "REVIEW";
            s.note = "Matched as generic widget (" + group + ":" + s.widgetChild + ").";
            s.waitCondition = WaitCondition.NONE;
            return s;
        }

        return null;
    }

    /**
     * Folds all DIALOGUE_CONTINUE / DIALOGUE_OPTION steps AND keyboard-driven (1/2/3/4) dialogue
     * selections directly into the triggering NPC/Object/Item step so runtime drains entire
     * conversations atomically regardless of dialogue line count!
     */
    private static List<ScriptStep> foldDialoguesAndRecoverKeyboardOptions(
            List<ScriptStep> rawSteps,
            List<RecordedEvent> dialogues)
    {
        List<ScriptStep> out = new ArrayList<>();

        int i = 0;
        while (i < rawSteps.size())
        {
            ScriptStep current = rawSteps.get(i);

            // Standalone dialogue steps with no preceding trigger (e.g. recording started mid-dialogue) -> keep
            if (current.type == StepActionType.DIALOGUE_CONTINUE || current.type == StepActionType.DIALOGUE_OPTION)
            {
                if (current.type == StepActionType.DIALOGUE_OPTION)
                {
                    out.add(current);
                }
                i++;
                continue;
            }

            // Collect any immediately following DIALOGUE_CONTINUE / DIALOGUE_OPTION clicks belonging to this step
            int j = i + 1;
            List<ScriptStep> trailingDlgClicks = new ArrayList<>();
            while (j < rawSteps.size()
                    && (rawSteps.get(j).type == StepActionType.DIALOGUE_CONTINUE
                    || rawSteps.get(j).type == StepActionType.DIALOGUE_OPTION))
            {
                trailingDlgClicks.add(rawSteps.get(j));
                j++;
            }

            int windowStart = current.sourceTick;
            int windowEnd = (j < rawSteps.size()) ? rawSteps.get(j).sourceTick - 1 : (windowStart + 80);

            // Scan dialogue_changed events in [windowStart .. windowEnd] to detect conversation + keyboard options!
            boolean sawDialogue = !trailingDlgClicks.isEmpty() || hadDialogueInRange(dialogues, windowStart, windowEnd);
            if (sawDialogue && canTriggerDialogue(current.type))
            {
                current.drainsDialogue = true;
                List<String> recovered = recoverDialogueOptionsInWindow(dialogues, trailingDlgClicks, windowStart, windowEnd);
                for (String opt : recovered)
                {
                    if (opt != null && !opt.trim().isEmpty())
                    {
                        current.dialogueOptions.add(opt.trim());
                    }
                }
                if (!current.dialogueOptions.isEmpty())
                {
                    current.note = "Dialogue options: " + String.join(" -> ", current.dialogueOptions);
                }
                if (current.type == StepActionType.INTERACT_NPC && "Talk-to".equalsIgnoreCase(current.action))
                {
                    current.waitCondition = WaitCondition.WAIT_FOR_DIALOGUE;
                }
            }
            else if (!trailingDlgClicks.isEmpty())
            {
                // Preserve explicit dialogue options if attached to a step type that doesn't normally converse
                for (ScriptStep d : trailingDlgClicks)
                {
                    if (d.type == StepActionType.DIALOGUE_OPTION)
                    {
                        out.add(current);
                        out.add(d);
                        current = null;
                        break;
                    }
                }
            }

            if (current != null)
            {
                out.add(current);
            }
            i = j;
        }
        return out;
    }

    private static List<String> recoverDialogueOptionsInWindow(
            List<RecordedEvent> dialogues,
            List<ScriptStep> explicitOptionClicks,
            int startTick,
            int endTick)
    {
        List<String> chosen = new ArrayList<>();
        List<RecordedEvent> inWindow = new ArrayList<>();
        for (RecordedEvent d : dialogues)
        {
            if (d.tick >= startTick && d.tick <= endTick && !d.dialogueTexts.isEmpty())
            {
                inWindow.add(d);
            }
        }

        // Walk every distinct 219 (Select an option) prompt in the window and determine which option was picked!
        int idx = 0;
        while (idx < inWindow.size())
        {
            RecordedEvent ev = inWindow.get(idx);
            if (ev.dialogueGroupId != GROUP_DIALOG_OPTION)
            {
                idx++;
                continue;
            }
            // Collapse consecutive 219 refreshes for the same prompt (e.g. Quest Helper adding "[1]" highlight 1 tick later)
            RecordedEvent last219 = ev;
            while (idx + 1 < inWindow.size() && inWindow.get(idx + 1).dialogueGroupId == GROUP_DIALOG_OPTION)
            {
                idx++;
                last219 = inWindow.get(idx);
            }

            String matched = null;

            // 1. Check if the very next non-219 dialogue event is group 217 (Player speech repeating the chosen option!)
            if (idx + 1 < inWindow.size() && inWindow.get(idx + 1).dialogueGroupId == GROUP_DIALOG_PLAYER)
            {
                String playerSaid = String.join(" ", inWindow.get(idx + 1).dialogueTexts).trim();
                matched = matchOptionText(last219.dialogueTexts, playerSaid);
            }

            // 2. Otherwise check if an explicit DIALOGUE_OPTION click happened right after this 219 prompt!
            if (matched == null)
            {
                for (ScriptStep clickStep : explicitOptionClicks)
                {
                    if (clickStep.type == StepActionType.DIALOGUE_OPTION
                            && clickStep.sourceTick >= ev.tick
                            && clickStep.sourceTick <= last219.tick + 12)
                    {
                        if (clickStep.dialogueText != null && !clickStep.dialogueText.isEmpty())
                        {
                            matched = clickStep.dialogueText;
                        }
                        else if (clickStep.widgetIndex > 0)
                        {
                            matched = lookupOptionByIndex(last219, clickStep.widgetIndex);
                        }
                        break;
                    }
                }
            }

            if (matched != null && !matched.isEmpty())
            {
                if (chosen.isEmpty() || !chosen.get(chosen.size() - 1).equalsIgnoreCase(matched))
                {
                    chosen.add(matched);
                }
            }
            idx++;
        }

        // Fallback: if dialogues list was empty (e.g. minimal unit test) but explicit DIALOGUE_OPTION clicks exist
        if (chosen.isEmpty())
        {
            for (ScriptStep clickStep : explicitOptionClicks)
            {
                if (clickStep.type == StepActionType.DIALOGUE_OPTION && clickStep.dialogueText != null && !clickStep.dialogueText.isEmpty())
                {
                    chosen.add(clickStep.dialogueText);
                }
            }
        }
        return chosen;
    }

    private static String matchOptionText(List<String> optionTexts, String playerSpeech)
    {
        if (optionTexts == null || optionTexts.isEmpty() || playerSpeech == null || playerSpeech.isEmpty()) return null;
        String normPlayer = normalizeText(playerSpeech);
        for (int i = 0; i < optionTexts.size(); i++)
        {
            String opt = optionTexts.get(i);
            if (opt == null || opt.equalsIgnoreCase("Select an option")) continue;
            String normOpt = normalizeText(opt);
            if (normOpt.isEmpty()) continue;
            if (normPlayer.equals(normOpt) || normPlayer.startsWith(normOpt) || normOpt.startsWith(normPlayer))
            {
                return opt;
            }
        }
        return null;
    }

    private static String lookupOptionByIndex(RecordedEvent dlg219, int optionIndex)
    {
        if (dlg219 == null) return "";
        for (int i = 0; i < dlg219.dialogueOptionIndices.size() && i < dlg219.dialogueTexts.size(); i++)
        {
            if (dlg219.dialogueOptionIndices.get(i) == optionIndex)
            {
                return dlg219.dialogueTexts.get(i);
            }
        }
        if (optionIndex >= 0 && optionIndex < dlg219.dialogueTexts.size())
        {
            return dlg219.dialogueTexts.get(optionIndex);
        }
        return "";
    }

    private static boolean canTriggerDialogue(StepActionType type)
    {
        switch (type)
        {
            case INTERACT_NPC:
            case INTERACT_OBJECT:
            case USE_ITEM_ON_OBJECT:
            case USE_ITEM_ON_NPC:
            case INVENTORY_INTERACT:
            case COMBINE_ITEMS:
                return true;
            default:
                return false;
        }
    }

    private static ScriptStep matchBankClick(ParsedRecording recording, RecordedEvent click, int nextTick)
    {
        String option = click.option == null ? "" : click.option.trim();
        String lowerOpt = option.toLowerCase(Locale.ROOT);
        String itemName = recording.resolveItemName(click.itemId, click.cleanTarget);

        if (lowerOpt.equals("deposit inventory"))
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.BANK_DEPOSIT_ALL;
            s.label = "Bank: Deposit All Inventory";
            s.waitCondition = WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
            return s;
        }
        if (lowerOpt.equals("deposit worn items"))
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.BANK_DEPOSIT_EQUIPMENT;
            s.label = "Bank: Deposit Equipment";
            s.waitCondition = WaitCondition.NONE;
            s.delayAfterMs = 500;
            return s;
        }
        if (lowerOpt.equals("close"))
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.BANK_CLOSE;
            s.label = "Close Bank";
            s.waitCondition = WaitCondition.WAIT_FOR_BANK_CLOSED;
            return s;
        }
        if (lowerOpt.startsWith("withdraw"))
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.BANK_WITHDRAW;
            s.targetId = click.itemId;
            s.targetName = itemName;
            s.action = option;
            s.quantity = inferBankQuantity(recording, click, nextTick, true, lowerOpt);
            s.label = "Bank: Withdraw " + formatQuantity(s.quantity) + " " + itemName;
            s.waitCondition = WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
            return s;
        }
        if (lowerOpt.startsWith("deposit"))
        {
            ScriptStep s = baseStep(recording, click);
            s.type = StepActionType.BANK_DEPOSIT_ITEM;
            s.targetId = click.itemId;
            s.targetName = itemName;
            s.action = option;
            s.quantity = inferBankQuantity(recording, click, nextTick, false, lowerOpt);
            s.label = "Bank: Deposit " + formatQuantity(s.quantity) + " " + itemName;
            s.waitCondition = WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
            return s;
        }
        return null;
    }

    private static int inferBankQuantity(
            ParsedRecording recording,
            RecordedEvent click,
            int nextTick,
            boolean withdraw,
            String lowerOpt)
    {
        if (lowerOpt.contains("all-but-1") || lowerOpt.contains("all-but-one")) return -2;
        if (lowerOpt.endsWith("-all")) return -1;
        Matcher m = NUMBER_SUFFIX.matcher(lowerOpt);
        if (m.matches())
        {
            try { return Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
        }
        if (click.itemId > 0 && click.tick >= 0)
        {
            int endTick = Math.min(nextTick, click.tick + 6);
            Map<Integer, Integer> delta = recording.inventoryDelta(Math.max(0, click.tick - 1), endTick);
            int observed = delta.getOrDefault(click.itemId, 0);
            int mag = withdraw ? observed : -observed;
            if (mag > 0) return mag;
        }
        return 1;
    }

    private static String formatQuantity(int qty)
    {
        if (qty == -1) return "All";
        if (qty == -2) return "All-but-1";
        return String.valueOf(qty);
    }

    private static WaitCondition inferObjectWait(
            ParsedRecording recording,
            RecordedEvent click,
            int nextTick,
            List<RecordedEvent> dialogues)
    {
        if (click.tick < 0) return WaitCondition.NONE;
        int end = Math.min(Math.max(click.tick + 1, nextTick - 1), click.tick + 20);

        if (hadDialogueInRange(dialogues, click.tick, Math.min(end, click.tick + 10)))
        {
            return WaitCondition.WAIT_FOR_DIALOGUE;
        }

        if (!recording.ticks.isEmpty())
        {
            // Only inspect immediate ticks (<= 8 ticks) for plane/area transitions so walking AFTER opening a door never looks like a teleport!
            int immediateEnd = Math.min(end, click.tick + 8);
            RecordedTickState start = recording.tickAtOrBefore(click.tick);
            RecordedTickState immediateState = recording.tickAtOrBefore(immediateEnd);
            if (start != null && immediateState != null)
            {
                if (start.worldPlane != immediateState.worldPlane)
                {
                    return WaitCondition.WAIT_FOR_PLANE_CHANGE;
                }
                if (manhattan(start.worldX, start.worldY, immediateState.worldX, immediateState.worldY) > 16)
                {
                    return WaitCondition.WAIT_FOR_PLANE_CHANGE;
                }
            }
            if (!recording.inventoryDelta(Math.max(0, click.tick - 1), immediateEnd).isEmpty())
            {
                return WaitCondition.WAIT_FOR_INVENTORY_CHANGE;
            }
            int animatingTicks = 0;
            for (RecordedTickState t : recording.ticksInRange(click.tick, end))
            {
                if (t.animation > 0) animatingTicks++;
            }
            if (animatingTicks >= 2)
            {
                return WaitCondition.WAIT_WHILE_ANIMATING;
            }
            return WaitCondition.NONE;
        }
        return WaitCondition.WAIT_WHILE_ANIMATING;
    }

    private static List<ScriptStep> coalesceAndInferConditions(List<ScriptStep> rawSteps, ParsedRecording recording)
    {
        List<ScriptStep> result = new ArrayList<>();

        int i = 0;
        while (i < rawSteps.size())
        {
            ScriptStep current = rawSteps.get(i);

            // 1. Coalesce consecutive WALK_TO steps into one clean destination waypoint (unless plane changes)
            if (current.type == StepActionType.WALK_TO)
            {
                ScriptStep lastWalk = current;
                while (i + 1 < rawSteps.size()
                        && rawSteps.get(i + 1).type == StepActionType.WALK_TO
                        && rawSteps.get(i + 1).worldPlane == lastWalk.worldPlane)
                {
                    i++;
                    lastWalk = rawSteps.get(i);
                }
                int travelDist = manhattan(current.worldX, current.worldY, lastWalk.worldX, lastWalk.worldY);
                boolean nextIsNearbyInteraction = (i + 1 < rawSteps.size())
                        && rawSteps.get(i + 1).hasWorldAnchor()
                        && rawSteps.get(i + 1).worldPlane == lastWalk.worldPlane
                        && manhattan(lastWalk.worldX, lastWalk.worldY, rawSteps.get(i + 1).worldX, rawSteps.get(i + 1).worldY) <= 10;
                if (!nextIsNearbyInteraction || travelDist >= 12)
                {
                    result.add(lastWalk);
                }
                i++;
                continue;
            }

            // 2. Coalesce consecutive INVENTORY_DROP on the same item into INVENTORY_DROP_ALL
            if (current.type == StepActionType.INVENTORY_DROP)
            {
                int dropCount = 1;
                while (i + 1 < rawSteps.size()
                        && rawSteps.get(i + 1).type == StepActionType.INVENTORY_DROP
                        && sameTarget(current, rawSteps.get(i + 1)))
                {
                    dropCount++;
                    i++;
                }
                if (dropCount >= 2)
                {
                    current.type = StepActionType.INVENTORY_DROP_ALL;
                    current.label = "Drop All " + current.targetName;
                    current.note = "Coalesced " + dropCount + " recorded drops into Drop All.";
                    current.waitCondition = WaitCondition.NONE;
                }
                result.add(current);
                i++;
                continue;
            }

            // 3. Coalesce repeated identical gathering/processing/use-item-on-object actions
            // (NEVER merge two separate Doors/Stairs, and NEVER merge if an intervening dialogue happened!)
            if (isRepeatableAction(current.type) && !current.drainsDialogue)
            {
                int runStart = i;
                int runEnd = i;
                while (runEnd + 1 < rawSteps.size()
                        && !rawSteps.get(runEnd + 1).drainsDialogue
                        && isSameActionIntent(current, rawSteps.get(runEnd + 1)))
                {
                    runEnd++;
                }

                if (runEnd > runStart)
                {
                    int firstTick = rawSteps.get(runStart).sourceTick;
                    int lastTick = rawSteps.get(runEnd).sourceTick;
                    int count = (runEnd - runStart) + 1;
                    RecordedTickState before = recording.tickAtOrBefore(Math.max(0, firstTick - 1));
                    RecordedTickState after = recording.tickAtOrAfter(lastTick + 2);
                    if (after == null) after = recording.tickAtOrBefore(lastTick + 10);

                    if (current.type == StepActionType.USE_ITEM_ON_OBJECT)
                    {
                        // E.g. pouring 4x Bucket of water onto Mud patch until Bucket of water == 0!
                        String usedName = current.secondaryItemName;
                        boolean depleted = before != null && after != null
                                && !usedName.isEmpty()
                                && before.countItemByName(usedName) > 0
                                && after.countItemByName(usedName) == 0;
                        if (depleted)
                        {
                            current.waitCondition = WaitCondition.REPEAT_UNTIL_ITEM_DEPLETED;
                            current.conditionItemName = usedName;
                            current.conditionItemId = current.secondaryItemId;
                            current.repeatCount = count;
                            current.label = "Use all " + usedName + " on " + current.targetName;
                            current.note = "Inferred repeat-until-depleted (" + count + "x) for " + usedName;
                        }
                        else if (lastTick - firstTick > 3)
                        {
                            current.repeatCount = count;
                            current.label = current.label + " (x" + count + ")";
                        }
                    }
                    else if (isDoorOrStairsTransition(current))
                    {
                        // Deduplicate repeated clicks (<= 12 ticks) on the exact same door/stairs while walking up to it
                        if (lastTick - firstTick <= 12)
                        {
                            current.note = "Coalesced " + count + " rapid clicks.";
                        }
                        else
                        {
                            runEnd = runStart;
                        }
                    }
                    else if (before != null && after != null
                            && after.occupiedInventorySlots >= 27
                            && after.occupiedInventorySlots > before.occupiedInventorySlots)
                    {
                        current.waitCondition = WaitCondition.REPEAT_UNTIL_INVENTORY_FULL;
                        current.note = "Inferred gathering loop from " + count + " repeated clicks until inventory full.";
                    }
                    else if (before != null && after != null
                            && current.targetId > 0
                            && before.countItem(current.targetId) > 0
                            && after.countItem(current.targetId) == 0)
                    {
                        current.waitCondition = WaitCondition.REPEAT_UNTIL_ITEM_DEPLETED;
                        current.conditionItemId = current.targetId;
                        current.conditionItemName = current.targetName;
                        current.note = "Inferred processing loop from " + count + " actions until " + current.targetName + " depleted.";
                    }
                    else if (current.type == StepActionType.INTERACT_OBJECT || current.type == StepActionType.INTERACT_NPC)
                    {
                        if (lastTick - firstTick <= 4)
                        {
                            current.note = "Coalesced " + count + " rapid clicks.";
                        }
                        else if (after != null && before != null && after.occupiedInventorySlots > before.occupiedInventorySlots + 2)
                        {
                            current.waitCondition = WaitCondition.REPEAT_UNTIL_INVENTORY_FULL;
                            current.note = "Collapsed " + count + " gathering interactions into repeat-until-full.";
                        }
                    }
                    i = runEnd;
                }
                result.add(current);
                i++;
                continue;
            }

            // 4. Deduplicate accidental double-clicks on Bank Open / Close / Deposit / Withdraw or approach click before Dialogue Door
            if (!result.isEmpty())
            {
                ScriptStep prev = result.get(result.size() - 1);
                if (prev.type == current.type
                        && (current.type == StepActionType.BANK_OPEN
                        || current.type == StepActionType.BANK_CLOSE
                        || current.type == StepActionType.BANK_DEPOSIT_ALL
                        || (current.type == StepActionType.BANK_WITHDRAW && sameTarget(prev, current)))
                        && Math.abs(current.sourceTick - prev.sourceTick) <= 8)
                {
                    i++;
                    continue;
                }
                // Merge approach click on a door/NPC immediately followed (<= 8 ticks) by the same door/NPC that opened dialogue!
                if (prev.type == current.type
                        && (current.type == StepActionType.INTERACT_OBJECT || current.type == StepActionType.INTERACT_NPC)
                        && !prev.drainsDialogue && current.drainsDialogue
                        && sameTarget(prev, current)
                        && prev.action.equalsIgnoreCase(current.action)
                        && Math.abs(current.sourceTick - prev.sourceTick) <= 10)
                {
                    result.set(result.size() - 1, current);
                    i++;
                    continue;
                }
            }

            // 5. Link MAKE_ALL_DIALOG conditionItemName from preceding COMBINE_ITEMS / USE_ITEM_ON_OBJECT
            if (current.type == StepActionType.MAKE_ALL_DIALOG && !result.isEmpty())
            {
                ScriptStep prev = result.get(result.size() - 1);
                if (prev.type == StepActionType.COMBINE_ITEMS || prev.type == StepActionType.USE_ITEM_ON_OBJECT)
                {
                    // Opening a Make-All prompt happens before animating; wait for widget 270 / dialogue first.
                    prev.waitCondition = WaitCondition.WAIT_FOR_DIALOGUE;
                    String inputName = !prev.secondaryItemName.isEmpty() ? prev.secondaryItemName : prev.targetName;
                    int inputId = prev.secondaryItemId > 0 ? prev.secondaryItemId : prev.targetId;
                    if (inputName != null && !inputName.isEmpty())
                    {
                        current.conditionItemName = inputName;
                        current.conditionItemId = inputId;
                        current.waitCondition = WaitCondition.WAIT_WHILE_ANIMATING;
                        current.timeoutMs = 45000;
                    }
                }
            }

            result.add(current);
            i++;
        }
        return result;
    }

    /**
     * Removes accidental staircase/ladder detours where the player climbed up/down,
     * did ZERO interactions/dialogues/inventory changes, and climbed straight back.
     */
    private static List<ScriptStep> pruneZeroOpPlaneDetours(List<ScriptStep> steps, ParsedRecording recording)
    {
        if (steps.size() < 2) return steps;
        List<ScriptStep> out = new ArrayList<>();
        int i = 0;
        while (i < steps.size())
        {
            ScriptStep cur = steps.get(i);
            if (i + 1 < steps.size() && isClimbStep(cur) && isClimbStep(steps.get(i + 1)))
            {
                ScriptStep next = steps.get(i + 1);
                if (cur.targetName.equalsIgnoreCase(next.targetName)
                        && !cur.action.equalsIgnoreCase(next.action)
                        && !cur.drainsDialogue && !next.drainsDialogue
                        && cur.sourceTick >= 0 && next.sourceTick >= cur.sourceTick
                        && recording.inventoryDelta(Math.max(0, cur.sourceTick - 1), next.sourceTick + 2).isEmpty())
                {
                    // Confirmed empty round-trip climb up -> climb down with zero actions on the upper/lower floor!
                    i += 2;
                    continue;
                }
            }
            out.add(cur);
            i++;
        }
        return out;
    }

    /**
     * If the player clicked Attack on a boss/NPC and turned ON protection/combat prayers right after,
     * hoist those Enable Prayer steps BEFORE the Attack step (because Attack waits for combat end!).
     */
    private static List<ScriptStep> hoistMidCombatPrayers(List<ScriptStep> steps)
    {
        List<ScriptStep> out = new ArrayList<>(steps);
        int i = 0;
        while (i < out.size())
        {
            ScriptStep cur = out.get(i);
            boolean isAttack = cur.type == StepActionType.INTERACT_NPC && "Attack".equalsIgnoreCase(cur.action);
            if (isAttack)
            {
                List<ScriptStep> prayersToEnable = new ArrayList<>();
                int j = i + 1;
                while (j < out.size()
                        && (out.get(j).type == StepActionType.TOGGLE_PRAYER || out.get(j).type == StepActionType.TOGGLE_QUICK_PRAYER)
                        && out.get(j).toggleOn)
                {
                    prayersToEnable.add(out.remove(j));
                }
                if (!prayersToEnable.isEmpty())
                {
                    out.addAll(i, prayersToEnable);
                    i += prayersToEnable.size();
                }
            }
            i++;
        }
        return out;
    }

    /**
     * Infers live verifiable postconditions for every step (item gained, item equipped, immediate plane/region jump)
     * from tick snapshots so STAGE_PROGRESSION scripts can resume idempotently from anywhere!
     */
    private static void annotateStagePostconditions(List<ScriptStep> steps, ParsedRecording recording)
    {
        if (recording.ticks.isEmpty()) return;
        for (int i = 0; i < steps.size(); i++)
        {
            ScriptStep s = steps.get(i);
            if (s.sourceTick < 0) continue;
            int nextStepTick = (i + 1 < steps.size() && steps.get(i + 1).sourceTick > s.sourceTick)
                    ? steps.get(i + 1).sourceTick - 1
                    : s.sourceTick + 12;
            int beforeTick = Math.max(0, s.sourceTick - 1);
            int immediateTick = Math.min(nextStepTick, s.sourceTick + 8);

            // 1. Equipped item delta ONLY on explicit Wear/Wield/Equip steps (never on charged jewellery teleports!)
            boolean isEquipAction = s.type == StepActionType.INVENTORY_INTERACT && s.action != null
                    && (s.action.equalsIgnoreCase("Wear") || s.action.equalsIgnoreCase("Wield") || s.action.equalsIgnoreCase("Equip"));
            if (isEquipAction)
            {
                Map<Integer, Integer> eqDelta = recording.equipmentDelta(beforeTick, immediateTick);
                if (eqDelta.size() == 1)
                {
                    Map.Entry<Integer, Integer> e = eqDelta.entrySet().iterator().next();
                    if (e.getValue() > 0)
                    {
                        String name = recording.resolveItemName(e.getKey(), "");
                        if (!name.isEmpty()) s.expectedEquippedItem = name;
                    }
                }
            }

            // 2. Gained item delta (never treat empty container byproducts like Bucket/Vial or repeat-until-depleted as skip guards!)
            if (s.waitCondition != WaitCondition.REPEAT_UNTIL_ITEM_DEPLETED)
            {
                Map<Integer, Integer> invDelta = recording.inventoryDelta(beforeTick, nextStepTick);
                List<String> gainedNames = new ArrayList<>();
                for (Map.Entry<Integer, Integer> e : invDelta.entrySet())
                {
                    if (e.getValue() > 0)
                    {
                        String name = recording.resolveItemName(e.getKey(), "");
                        if (!name.isEmpty() && !isEmptyContainerOrGenericDrop(name))
                        {
                            gainedNames.add(name);
                        }
                    }
                }
                if (gainedNames.size() == 1 && (s.type == StepActionType.INTERACT_NPC
                        || s.type == StepActionType.INTERACT_OBJECT
                        || s.type == StepActionType.LOOT_GROUND_ITEM
                        || s.type == StepActionType.COMBINE_ITEMS
                        || s.type == StepActionType.USE_ITEM_ON_OBJECT))
                {
                    s.expectedGainedItem = gainedNames.get(0);
                }
            }

            // 3. Immediate plane / region transition delta (ONLY within <= 8 ticks — never across post-step walking!)
            boolean canTransitionArea = s.type == StepActionType.INTERACT_OBJECT
                    || s.type == StepActionType.USE_ITEM_ON_OBJECT
                    || s.type == StepActionType.EQUIPMENT_INTERACT
                    || s.type == StepActionType.INVENTORY_INTERACT
                    || s.type == StepActionType.CAST_SPELL
                    || s.type == StepActionType.SMART_TELEPORT;
            if (canTransitionArea && !isPlainDoorOpen(s))
            {
                RecordedTickState before = recording.tickAtOrBefore(beforeTick);
                RecordedTickState after = recording.tickAtOrBefore(immediateTick);
                if (before != null && after != null && before.worldX > 0 && after.worldX > 0)
                {
                    boolean planeChanged = before.worldPlane != after.worldPlane;
                    boolean hugeJump = manhattan(before.worldX, before.worldY, after.worldX, after.worldY) > 20;
                    if (planeChanged || hugeJump)
                    {
                        s.expectedPostX = after.worldX;
                        s.expectedPostY = after.worldY;
                        s.expectedPostPlane = after.worldPlane;
                    }
                }
            }
        }
    }

    private static boolean isEmptyContainerOrGenericDrop(String name)
    {
        String l = name.toLowerCase(Locale.ROOT).trim();
        return l.equals("coins") || l.equals("bucket") || l.equals("vial")
                || l.equals("jug") || l.equals("bowl") || l.equals("pot") || l.equals("pie dish");
    }

    private static boolean isPlainDoorOpen(ScriptStep s)
    {
        if (s.type != StepActionType.INTERACT_OBJECT) return false;
        String n = s.targetName == null ? "" : s.targetName.toLowerCase(Locale.ROOT);
        return (n.contains("door") || n.contains("gate")) && "Open".equalsIgnoreCase(s.action);
    }

    private static boolean isRepeatableAction(StepActionType type)
    {
        return type == StepActionType.INTERACT_OBJECT
                || type == StepActionType.USE_ITEM_ON_OBJECT
                || type == StepActionType.INTERACT_NPC
                || type == StepActionType.INVENTORY_INTERACT
                || type == StepActionType.ALCH_ITEM
                || type == StepActionType.CAST_SPELL_ON_ITEM
                || type == StepActionType.COMBINE_ITEMS
                || type == StepActionType.LOOT_GROUND_ITEM;
    }

    private static boolean isSameActionIntent(ScriptStep a, ScriptStep b)
    {
        if (a.type != b.type) return false;
        if (!a.action.equalsIgnoreCase(b.action)) return false;
        if (!a.secondaryItemName.equalsIgnoreCase(b.secondaryItemName)) return false;
        return sameTarget(a, b);
    }

    private static boolean sameTarget(ScriptStep a, ScriptStep b)
    {
        boolean nameMatch = !a.targetName.isEmpty() && !b.targetName.isEmpty()
                && a.targetName.equalsIgnoreCase(b.targetName);
        boolean idMatch = a.targetId > 0 && a.targetId == b.targetId;
        if (!nameMatch && !idMatch) return false;

        // Spatial guard: two objects/NPCs far apart (e.g. two different Doors 55 tiles apart!) are NOT the same target!
        if ((a.type == StepActionType.INTERACT_OBJECT || a.type == StepActionType.USE_ITEM_ON_OBJECT)
                && a.hasWorldAnchor() && b.hasWorldAnchor())
        {
            if (a.worldPlane != b.worldPlane) return false;
            if (a.targetId > 0 && b.targetId > 0 && a.targetId != b.targetId) return false;
            if (manhattan(a.worldX, a.worldY, b.worldX, b.worldY) > 8) return false;
        }
        return true;
    }

    private static boolean isDoorOrStairsTransition(ScriptStep s)
    {
        if (s.type != StepActionType.INTERACT_OBJECT) return false;
        String lowerName = s.targetName == null ? "" : s.targetName.toLowerCase(Locale.ROOT);
        String lowerAct = s.action == null ? "" : s.action.toLowerCase(Locale.ROOT);
        return lowerName.contains("door") || lowerName.contains("gate") || lowerName.contains("stair")
                || lowerName.contains("ladder") || lowerName.contains("pipe") || lowerName.contains("manhole")
                || lowerAct.startsWith("climb") || lowerAct.startsWith("walk-up") || lowerAct.startsWith("walk-down");
    }

    private static boolean isClimbStep(ScriptStep s)
    {
        if (s.type != StepActionType.INTERACT_OBJECT) return false;
        String lowerAct = s.action == null ? "" : s.action.toLowerCase(Locale.ROOT);
        return lowerAct.startsWith("climb") || lowerAct.startsWith("walk-up") || lowerAct.startsWith("walk-down");
    }

    private static ScriptStep baseStep(ParsedRecording recording, RecordedEvent click)
    {
        ScriptStep s = new ScriptStep();
        s.sourceTick = click.tick;
        if (click.targetWorldX > 0 && click.targetWorldY > 0)
        {
            s.worldX = click.targetWorldX;
            s.worldY = click.targetWorldY;
            s.worldPlane = click.targetWorldPlane;
        }
        else if (click.playerWorldX > 0 && click.playerWorldY > 0)
        {
            s.worldX = click.playerWorldX;
            s.worldY = click.playerWorldY;
            s.worldPlane = click.playerWorldPlane;
        }
        else if (click.tick >= 0)
        {
            RecordedTickState tickState = recording.tickAtOrBefore(click.tick);
            if (tickState != null && tickState.worldX > 0)
            {
                s.worldX = tickState.worldX;
                s.worldY = tickState.worldY;
                s.worldPlane = tickState.worldPlane;
            }
        }
        return s;
    }

    private static String resolveDialogueOptionText(List<RecordedEvent> dialogues, int clickTick, int optionIndex)
    {
        RecordedEvent latest219 = null;
        for (RecordedEvent d : dialogues)
        {
            if (d.tick <= clickTick)
            {
                if (d.dialogueGroupId == GROUP_DIALOG_OPTION || (d.dialogueGroupId < 0 && d.dialogueTexts.size() >= 2))
                {
                    latest219 = d;
                }
            }
            else
            {
                break;
            }
        }
        if (latest219 == null || latest219.dialogueTexts.isEmpty()) return "";
        String byIdx = lookupOptionByIndex(latest219, optionIndex);
        if (!byIdx.isEmpty()) return byIdx;
        if (optionIndex >= 1 && optionIndex - 1 < latest219.dialogueTexts.size())
        {
            return latest219.dialogueTexts.get(optionIndex - 1);
        }
        return "";
    }

    private static boolean hadDialogueInRange(List<RecordedEvent> dialogues, int fromTick, int toTick)
    {
        for (RecordedEvent d : dialogues)
        {
            if (d.tick >= fromTick && d.tick <= toTick && !d.dialogueTexts.isEmpty())
            {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMakeAllOrOptionDialogueInRange(List<RecordedEvent> dialogues, int fromTick, int toTick)
    {
        for (RecordedEvent d : dialogues)
        {
            if (d.tick >= fromTick && d.tick <= toTick
                    && (d.dialogueGroupId == GROUP_SKILL_MULTI || d.dialogueGroupId == GROUP_DIALOG_OPTION))
            {
                return true;
            }
        }
        return false;
    }

    private static boolean didTeleportOrMoveFar(ParsedRecording recording, int tick, int nextTick)
    {
        if (recording.ticks.isEmpty() || tick < 0) return false;
        RecordedTickState before = recording.tickAtOrBefore(tick);
        RecordedTickState after = recording.tickAtOrBefore(Math.min(Math.max(tick + 1, nextTick - 1), tick + 8));
        if (before == null || after == null) return false;
        return before.worldPlane != after.worldPlane
                || manhattan(before.worldX, before.worldY, after.worldX, after.worldY) > 16;
    }

    private static String extractPrimaryName(String cleanTarget)
    {
        if (cleanTarget == null) return "";
        int arrow = cleanTarget.indexOf("->");
        return (arrow > 0 ? cleanTarget.substring(0, arrow) : cleanTarget).trim();
    }

    private static String extractSecondaryName(String cleanTarget, String fallback)
    {
        if (cleanTarget == null || cleanTarget.isEmpty()) return fallback;
        int arrow = cleanTarget.indexOf("->");
        String part = (arrow >= 0 ? cleanTarget.substring(arrow + 2) : cleanTarget).trim();
        part = stripCombatLevel(part);
        return part.isEmpty() ? fallback : part;
    }

    private static String stripCombatLevel(String name)
    {
        if (name == null) return "";
        return name.replaceAll("\\s*\\(level-\\d+\\)\\s*$", "").trim();
    }

    private static String stripStackCount(String name)
    {
        if (name == null) return "";
        return name.replaceAll("\\s*\\(\\d+\\)\\s*$", "").trim();
    }

    private static String normalizeText(String raw)
    {
        return raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", "").replaceAll("\\s+", " ").trim();
    }

    private static String capitalize(String raw)
    {
        if (raw == null || raw.isEmpty()) return "";
        return Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
    }

    private static boolean isPrayerPotionName(String name)
    {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("prayer potion") || lower.contains("super restore")
                || lower.contains("moonlight moth") || lower.contains("sanfew");
    }

    private static int manhattan(int x1, int y1, int x2, int y2)
    {
        if (x1 <= 0 || y1 <= 0 || x2 <= 0 || y2 <= 0) return 0;
        return Math.abs(x1 - x2) + Math.abs(y1 - y2);
    }
}
