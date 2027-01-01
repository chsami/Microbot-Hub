package net.runelite.client.plugins.microbot.droscriptmaker.analysis;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.droscriptmaker.catalog.LocationCatalog;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingRole;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptArchetype;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StateMachineSpec;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.droscriptmaker.model.WaitCondition;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedDropSafety;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedWalkerCoordinator;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;

/**
 * Compiles cleaned Microbot API steps (from 1 full recording or N stacked/ordered recordings)
 * into a genuine condition-driven State Machine:
 *   - Strips reactive survival clicks (Eat / Drink boost/antifire/prayer potions) into the supervisor
 *   - Separates one-time non-loop startup vs. travel vs. core repeating work loop vs. loot vs. return/bank
 *   - Never drops walk-out or bank trips when an inner combat/gathering loop repeats inside a single trip
 *   - Infers archetype, work/bank anchors, required processing inputs, and tools to keep in worn-gear mode
 */
public final class StateMachineCompiler
{
    public static final class StackedSegment
    {
        public final ParsedRecording recording;
        public final RecordingRole role;
        public final List<ScriptStep> matchedSteps;
        public final Set<String> detectedFoods;
        public final Set<String> detectedPrayerPotions;

        public StackedSegment(
                ParsedRecording recording,
                RecordingRole role,
                List<ScriptStep> matchedSteps,
                Set<String> detectedFoods,
                Set<String> detectedPrayerPotions)
        {
            this.recording = recording;
            this.role = role == null ? RecordingRole.AUTO : role;
            this.matchedSteps = matchedSteps == null ? new ArrayList<>() : matchedSteps;
            this.detectedFoods = detectedFoods == null ? new LinkedHashSet<>() : detectedFoods;
            this.detectedPrayerPotions = detectedPrayerPotions == null ? new LinkedHashSet<>() : detectedPrayerPotions;
        }
    }

    public static final class CompileOutput
    {
        public final StateMachineSpec spec = new StateMachineSpec();
        public final List<ScriptStep> onStartSteps = new ArrayList<>();
        public final List<ScriptStep> workSteps = new ArrayList<>();
        public final List<ScriptStep> whenFullSteps = new ArrayList<>();
        public final Set<String> lootItems = new LinkedHashSet<>();
        public final Set<String> foods = new LinkedHashSet<>();
        public final Set<String> prayerPotions = new LinkedHashSet<>();
        public boolean detectedBoostOrAntifire;
        public String detectedBankLocation = "NEAREST";
        public int detectedLoopCount = 1;
        public boolean loopExtracted;
        public String summary = "";
    }

    private StateMachineCompiler()
    {
    }

    public static CompileOutput compile(
            List<StackedSegment> segments,
            boolean autoDetectLoops)
    {
        CompileOutput out = new CompileOutput();
        if (segments == null || segments.isEmpty())
        {
            return out;
        }

        // Gather starting tools across all recordings so worn-gear banking never banks axes/knives/rune pouch
        Set<String> tools = new LinkedHashSet<>();
        for (StackedSegment seg : segments)
        {
            out.foods.addAll(seg.detectedFoods);
            out.prayerPotions.addAll(seg.detectedPrayerPotions);
            collectToolsFromRecording(seg.recording, tools);
        }
        out.spec.keepToolItems.addAll(tools);

        // Check if this recording is a Multi-Stage / Quest Progression (NOT a repeating bank-loop!)
        boolean sawQuestSignal = false;
        for (StackedSegment seg : segments)
        {
            if (seg.recording != null && (!seg.recording.detectedQuestName.isEmpty() || seg.recording.sawQuestComplete))
            {
                sawQuestSignal = true;
                break;
            }
        }

        boolean hasExplicitRoles = segments.size() > 1 && segments.stream().anyMatch(s -> s.role != RecordingRole.AUTO);
        if (hasExplicitRoles)
        {
            compileWithExplicitRoles(segments, autoDetectLoops, out);
        }
        else
        {
            List<ScriptStep> combined = new ArrayList<>();
            for (StackedSegment seg : segments)
            {
                for (ScriptStep s : seg.matchedSteps)
                {
                    combined.add(s.copy());
                }
            }
            compileSingleTimeline(combined, autoDetectLoops, sawQuestSignal, out);
        }

        // Populate whenFullSteps mirror for backwards compatibility / display
        out.whenFullSteps.clear();
        for (ScriptStep s : out.spec.returnToBankSteps) out.whenFullSteps.add(s.copy());
        for (ScriptStep s : out.spec.bankSteps) out.whenFullSteps.add(s.copy());

        finalizeAnchorsAndBank(out);
        renumber(out.onStartSteps, "start");
        renumber(out.spec.travelToWorkSteps, "travel");
        renumber(out.workSteps, "work");
        renumber(out.spec.returnToBankSteps, "return");
        renumber(out.spec.bankSteps, "bank");
        renumber(out.whenFullSteps, "full");
        return out;
    }

    public static void applyToBlueprint(CompileOutput compiled, ScriptBlueprint bp)
    {
        bp.blueprintVersion = 3;
        bp.stateMachine = compiled.spec;
        bp.onStartSteps = new ArrayList<>(compiled.onStartSteps);
        bp.steps = new ArrayList<>(compiled.workSteps);
        bp.whenFullSteps = new ArrayList<>(compiled.whenFullSteps);
        bp.detectedLoopCount = compiled.detectedLoopCount;
        bp.detectedBankLocation = compiled.detectedBankLocation;
        bp.defaults.bankLocationName = compiled.detectedBankLocation;
        bp.defaults.useNearestBank = "NEAREST".equalsIgnoreCase(compiled.detectedBankLocation);

        if (!compiled.lootItems.isEmpty())
        {
            bp.defaults.lootItemNames = String.join(", ", compiled.lootItems);
        }
        if (!compiled.foods.isEmpty())
        {
            bp.defaults.enableAutoEat = true;
            bp.defaults.foodName = compiled.foods.iterator().next();
        }
        if (!compiled.prayerPotions.isEmpty())
        {
            bp.defaults.enableAutoPrayer = true;
            bp.defaults.prayerPotionName = compiled.prayerPotions.iterator().next();
        }
        if (compiled.detectedBoostOrAntifire)
        {
            bp.defaults.enableAutoPotions = true;
        }
    }

    // ---- Explicit Role Compilation (Stacked Recordings with user-picked roles) ----

    private static void compileWithExplicitRoles(
            List<StackedSegment> segments,
            boolean autoDetectLoops,
            CompileOutput out)
    {
        List<ScriptStep> autoOverflow = new ArrayList<>();
        List<ScriptStep> rawWork = new ArrayList<>();
        List<ScriptStep> rawBank = new ArrayList<>();

        for (StackedSegment seg : segments)
        {
            List<ScriptStep> cleaned = stripReactiveSurvivalClicks(seg.matchedSteps, out);
            switch (seg.role)
            {
                case START_ONCE:
                    for (ScriptStep s : cleaned) out.onStartSteps.add(s.copy());
                    break;
                case TRAVEL_TO_SPOT:
                    for (ScriptStep s : cleaned) out.spec.travelToWorkSteps.add(s.copy());
                    break;
                case ACTIVITY_LOOP:
                    for (ScriptStep s : cleaned) rawWork.add(s.copy());
                    break;
                case BANK_AND_RETURN:
                    for (ScriptStep s : cleaned) rawBank.add(s.copy());
                    break;
                case AUTO:
                default:
                    // Classify each AUTO segment cleanly by what it contains
                    if (containsAnyBankStep(cleaned) && !containsCoreWorkStep(cleaned))
                    {
                        rawBank.addAll(cleaned);
                    }
                    else if (!containsAnyBankStep(cleaned) && !containsCoreWorkStep(cleaned) && containsAnyTravelStep(cleaned))
                    {
                        out.spec.travelToWorkSteps.addAll(cleaned);
                    }
                    else if (!containsAnyBankStep(cleaned) && containsCoreWorkStep(cleaned))
                    {
                        rawWork.addAll(cleaned);
                    }
                    else
                    {
                        autoOverflow.addAll(cleaned);
                    }
                    break;
            }
        }

        if (!autoOverflow.isEmpty() && rawWork.isEmpty() && rawBank.isEmpty())
        {
            compileSingleTimeline(autoOverflow, autoDetectLoops, false, out);
            return;
        }
        if (!autoOverflow.isEmpty())
        {
            CompileOutput sub = new CompileOutput();
            compileSingleTimeline(autoOverflow, autoDetectLoops, false, sub);
            if (rawWork.isEmpty()) rawWork.addAll(sub.workSteps);
            if (rawBank.isEmpty())
            {
                out.spec.returnToBankSteps.addAll(sub.spec.returnToBankSteps);
                rawBank.addAll(sub.spec.bankSteps);
            }
            if (out.spec.travelToWorkSteps.isEmpty())
            {
                out.spec.travelToWorkSteps.addAll(sub.spec.travelToWorkSteps);
            }
            out.lootItems.addAll(sub.lootItems);
        }

        // Split BANK_AND_RETURN into returnToBankSteps (teleport/walk before bank) + bankSteps (bank interactions)
        if (!rawBank.isEmpty())
        {
            int firstBank = firstIndexMatching(rawBank, StateMachineCompiler::isBankStep);
            if (firstBank >= 0)
            {
                for (int i = 0; i < firstBank; i++) out.spec.returnToBankSteps.add(rawBank.get(i).copy());
                for (int i = firstBank; i < rawBank.size(); i++)
                {
                    if (isBankStep(rawBank.get(i))) out.spec.bankSteps.add(rawBank.get(i).copy());
                }
            }
            else
            {
                out.spec.returnToBankSteps.addAll(rawBank);
            }
            out.spec.hasBanking = !out.spec.bankSteps.isEmpty();
        }

        // Distill ACTIVITY_LOOP: promote Loot/Drop steps to dedicated states & deduplicate repeated work steps
        extractLootDropAndWork(rawWork, autoDetectLoops, out);
        inferArchetypeAndRequiredInputs(out);
        out.summary = out.spec.archetype.getLabel() + " (" + segments.size() + " stacked recordings)";
    }

    // ---- Single Timeline Compilation (1 full recording OR N auto-stacked recordings) ----

    private static void compileSingleTimeline(
            List<ScriptStep> rawSteps,
            boolean autoDetectLoops,
            boolean sawQuestSignal,
            CompileOutput out)
    {
        List<ScriptStep> cleaned = stripReactiveSurvivalClicks(rawSteps, out);
        if (cleaned.isEmpty())
        {
            return;
        }

        // Remove empty bank peeks (Open Bank -> Close Bank with ZERO deposit/withdraw!) so a quick bank check
        // never hijacks a quest or drops earlier steps!
        cleaned = stripNoOpBankPeeks(cleaned);

        if (sawQuestSignal || isStageProgressionTimeline(cleaned))
        {
            compileStageProgression(cleaned, out);
            return;
        }

        if (containsAnyBankStep(cleaned))
        {
            compileBankedTimeline(cleaned, autoDetectLoops, out);
        }
        else
        {
            compileNonBankedTimeline(cleaned, autoDetectLoops, out);
        }
    }

    /**
     * Detects non-repeating multi-stage / quest / diary progressions:
     * many unique targets/NPCs/dialogues across multiple locations without a repeating bank-deposit/withdraw cycle.
     */
    private static boolean isStageProgressionTimeline(List<ScriptStep> cleaned)
    {
        if (cleaned.size() < 8) return false;
        int bankingTransactions = 0;
        int dialogueSteps = 0;
        Set<String> uniqueTargets = new LinkedHashSet<>();
        for (ScriptStep s : cleaned)
        {
            if (s.type == StepActionType.BANK_DEPOSIT_ALL || s.type == StepActionType.BANK_DEPOSIT_ITEM
                    || s.type == StepActionType.BANK_WITHDRAW || s.type == StepActionType.DEPOSIT_BOX_DEPOSIT_ALL)
            {
                bankingTransactions++;
            }
            if (s.drainsDialogue || (s.type == StepActionType.INTERACT_NPC && "Talk-to".equalsIgnoreCase(s.action)))
            {
                dialogueSteps++;
            }
            if (isCoreWorkStep(s) && s.targetName != null && !s.targetName.isEmpty())
            {
                uniqueTargets.add(s.type.name() + ":" + s.targetName.toLowerCase(Locale.ROOT));
            }
        }
        // Multiple distinct NPC conversations + unique quest/task targets with no repeating bank transactions!
        return bankingTransactions == 0 && (dialogueSteps >= 3 && uniqueTargets.size() >= 5);
    }

    private static void compileStageProgression(List<ScriptStep> cleaned, CompileOutput out)
    {
        out.spec.archetype = ScriptArchetype.STAGE_PROGRESSION;
        out.spec.hasBanking = false;
        out.spec.stopOnCompletion = true;
        out.detectedLoopCount = 1;
        out.loopExtracted = false;

        // Preserve the FULL ordered progression (including any real bank deposit/withdraw blocks,
        // while skipping redundant WALK_TO since every stage auto-walks to its world anchor!).
        for (ScriptStep s : cleaned)
        {
            if (s.type == StepActionType.WALK_TO)
            {
                continue;
            }
            out.workSteps.add(s.copy());
        }

        if (out.workSteps.isEmpty())
        {
            for (ScriptStep s : cleaned) out.workSteps.add(s.copy());
        }
        out.summary = "Multi-Stage Progression (" + out.workSteps.size() + " stages)";
    }

    /** Removes Open Bank -> Close Bank blocks that performed zero deposits or withdrawals. */
    private static List<ScriptStep> stripNoOpBankPeeks(List<ScriptStep> steps)
    {
        List<ScriptStep> out = new ArrayList<>();
        int i = 0;
        while (i < steps.size())
        {
            if (isBankStep(steps.get(i)))
            {
                int j = i;
                boolean hadTransaction = false;
                while (j < steps.size() && isBankStep(steps.get(j)))
                {
                    StepActionType t = steps.get(j).type;
                    if (t != StepActionType.BANK_OPEN && t != StepActionType.BANK_CLOSE
                            && t != StepActionType.DEPOSIT_BOX_OPEN && t != StepActionType.DEPOSIT_BOX_CLOSE)
                    {
                        hadTransaction = true;
                    }
                    j++;
                }
                if (hadTransaction)
                {
                    for (int k = i; k < j; k++) out.add(steps.get(k));
                }
                i = j;
            }
            else
            {
                out.add(steps.get(i));
                i++;
            }
        }
        return out;
    }

    private static void compileBankedTimeline(
            List<ScriptStep> cleaned,
            boolean autoDetectLoops,
            CompileOutput out)
    {
        // Partition timeline into alternating [Non-Bank Segment] and [Bank Block]
        List<List<ScriptStep>> bankBlocks = new ArrayList<>();
        List<List<ScriptStep>> nonBankSegments = new ArrayList<>();
        List<Boolean> segmentBeforeFirstBank = new ArrayList<>();

        int i = 0;
        boolean seenBank = false;
        while (i < cleaned.size())
        {
            if (isBankStep(cleaned.get(i)))
            {
                seenBank = true;
                List<ScriptStep> bankBlock = new ArrayList<>();
                while (i < cleaned.size() && isBankStep(cleaned.get(i)))
                {
                    bankBlock.add(cleaned.get(i).copy());
                    i++;
                }
                bankBlocks.add(bankBlock);
            }
            else
            {
                List<ScriptStep> seg = new ArrayList<>();
                boolean isPreBank = !seenBank;
                while (i < cleaned.size() && !isBankStep(cleaned.get(i)))
                {
                    seg.add(cleaned.get(i).copy());
                    i++;
                }
                nonBankSegments.add(seg);
                segmentBeforeFirstBank.add(isPreBank);
            }
        }

        out.spec.hasBanking = !bankBlocks.isEmpty();
        out.detectedLoopCount = Math.max(1, bankBlocks.size());
        out.loopExtracted = bankBlocks.size() >= 2;

        // 1. Choose canonical Bank Block (prefer 2nd block if >=2 and equally complete, else richest bank block)
        List<ScriptStep> chosenBank = selectBestBankBlock(bankBlocks);
        out.spec.bankSteps.addAll(chosenBank);

        // 2. Identify non-repeating startup prefix (pure travel/setup before first bank with NO core work!)
        List<List<ScriptStep>> workCandidateSegments = new ArrayList<>();
        List<ScriptStep> postBankTravelOnly = null;
        for (int idx = 0; idx < nonBankSegments.size(); idx++)
        {
            List<ScriptStep> seg = nonBankSegments.get(idx);
            boolean hasWork = containsCoreWorkStep(seg);
            boolean isFirstPreBank = (idx == 0 && segmentBeforeFirstBank.get(idx));
            if (isFirstPreBank && !hasWork)
            {
                // E.g. user walked from GE to Edgeville before looping Edgeville Bank <-> Furnace!
                out.onStartSteps.addAll(seg);
            }
            else if (hasWork)
            {
                workCandidateSegments.add(seg);
            }
            else if (!isFirstPreBank && containsAnyTravelStep(seg))
            {
                // E.g. user ended recording right after walking back from bank to trees!
                postBankTravelOnly = seg;
            }
        }

        // 3. Choose canonical Work Segment (prefer 2nd work segment when user recorded 2+ trips, else richest)
        List<ScriptStep> chosenWorkSeg = selectBestWorkSegment(workCandidateSegments);

        if (!chosenWorkSeg.isEmpty())
        {
            int firstWork = firstIndexMatching(chosenWorkSeg, StateMachineCompiler::isCoreWorkStep);
            int lastWorkOrLoot = lastIndexMatching(chosenWorkSeg,
                    s -> isCoreWorkStep(s) || isLootStep(s) || isDropStep(s));

            // Leading travel before work -> travelToWorkSteps
            for (int k = 0; k < firstWork; k++)
            {
                out.spec.travelToWorkSteps.add(chosenWorkSeg.get(k).copy());
            }
            // Trailing travel/teleport after work -> returnToBankSteps
            for (int k = lastWorkOrLoot + 1; k < chosenWorkSeg.size(); k++)
            {
                out.spec.returnToBankSteps.add(chosenWorkSeg.get(k).copy());
            }

            // If recording started AT the spot (work -> walk to bank -> bank -> walk back to spot),
            // capture the post-bank walk-back as travelToWorkSteps!
            if (out.spec.travelToWorkSteps.isEmpty() && postBankTravelOnly != null)
            {
                out.spec.travelToWorkSteps.addAll(postBankTravelOnly);
            }

            // Middle [firstWork .. lastWorkOrLoot] -> core activity loop + loot promotion!
            List<ScriptStep> coreSlice = new ArrayList<>();
            for (int k = firstWork; k <= lastWorkOrLoot; k++)
            {
                coreSlice.add(chosenWorkSeg.get(k).copy());
            }
            extractLootDropAndWork(coreSlice, autoDetectLoops, out);
        }

        inferArchetypeAndRequiredInputs(out);
        String startNote = out.onStartSteps.isEmpty() ? "" : (out.onStartSteps.size() + " startup + ");
        out.summary = out.spec.archetype.getLabel() + " (" + startNote
                + out.workSteps.size() + " work, " + out.spec.bankSteps.size() + " bank)";
    }

    private static void compileNonBankedTimeline(
            List<ScriptStep> cleaned,
            boolean autoDetectLoops,
            CompileOutput out)
    {
        boolean hasDrop = cleaned.stream().anyMatch(StateMachineCompiler::isDropStep);
        boolean hasCombat = cleaned.stream().anyMatch(StateMachineCompiler::isCombatStep);

        if (hasDrop || hasCombat)
        {
            int firstWork = firstIndexMatching(cleaned, StateMachineCompiler::isCoreWorkStep);
            if (firstWork > 0)
            {
                for (int k = 0; k < firstWork; k++)
                {
                    out.spec.travelToWorkSteps.add(cleaned.get(k).copy());
                }
            }
            List<ScriptStep> body = firstWork > 0
                    ? new ArrayList<>(cleaned.subList(firstWork, cleaned.size()))
                    : cleaned;
            extractLootDropAndWork(body, autoDetectLoops, out);
            inferArchetypeAndRequiredInputs(out);
            out.summary = out.spec.archetype.getLabel() + " (" + out.workSteps.size() + " work steps)";
            return;
        }

        // Pure repeating sequence or stationary skilling (e.g. Agility Rooftop, Thieving, Alching)
        if (autoDetectLoops)
        {
            LoopDetector.LoopDetection det = LoopDetector.extractCanonicalLoop(cleaned);
            out.detectedLoopCount = det.loopCount;
            out.loopExtracted = det.extracted;
            out.onStartSteps.addAll(det.leadInSteps);
            out.workSteps.addAll(det.canonicalLoop);
            out.summary = det.summary;
        }
        else
        {
            out.workSteps.addAll(cleaned);
            out.summary = "1 sequence (" + cleaned.size() + " steps)";
        }

        // Check if stationary single-spot skilling vs multi-tile obstacle route (e.g. rooftop lap)
        int spread = computeCoordinateSpread(out.workSteps);
        if (spread > 14 && out.workSteps.size() >= 3)
        {
            out.spec.archetype = ScriptArchetype.SEQUENTIAL_ROUTE;
        }
        else
        {
            inferArchetypeAndRequiredInputs(out);
        }
    }

    /**
     * Separates LOOT steps (promoted to live LOOT state) and DROP steps (promoted to DROP_INVENTORY state),
     * then collapses repeated inner-loop work clicks (e.g. Attack -> Loot -> Attack -> Loot -> Attack)
     * into a clean canonical work sequence!
     */
    private static void extractLootDropAndWork(
            List<ScriptStep> slice,
            boolean autoDetectLoops,
            CompileOutput out)
    {
        List<ScriptStep> workOnly = new ArrayList<>();
        for (ScriptStep s : slice)
        {
            if (isLootStep(s))
            {
                out.spec.hasLooting = true;
                if (s.type == StepActionType.LOOT_GROUND_ITEM && s.targetName != null && !s.targetName.trim().isEmpty())
                {
                    out.lootItems.add(s.targetName.trim());
                }
                else if (s.type == StepActionType.LOOT_AREA && s.lootItemNames != null && !s.lootItemNames.trim().isEmpty())
                {
                    for (String n : s.lootItemNames.split(","))
                    {
                        if (!n.trim().isEmpty()) out.lootItems.add(n.trim());
                    }
                }
                continue;
            }
            if (isDropStep(s))
            {
                if (s.targetName != null && !s.targetName.trim().isEmpty()
                        && !containsIgnoreCase(out.spec.dropItemNames, s.targetName.trim()))
                {
                    out.spec.dropItemNames.add(s.targetName.trim());
                }
                continue;
            }
            // Strip Combat Options panel clicks (group 593: Auto retaliate / attack style toggles)
            // from repeating loops so they never toggle Auto Retaliate off/on every cycle.
            if (s.type == StepActionType.WIDGET_CLICK && s.widgetGroup == 593)
            {
                continue;
            }
            workOnly.add(s.copy());
        }

        if (workOnly.isEmpty())
        {
            return;
        }

        // Step 1: Collapse consecutive identical work intents (e.g. 8x Attack Green dragon after Loot & Eat were promoted!)
        List<ScriptStep> collapsed = new ArrayList<>();
        for (ScriptStep s : workOnly)
        {
            if (!collapsed.isEmpty() && sameWorkSignature(collapsed.get(collapsed.size() - 1), s))
            {
                continue;
            }
            collapsed.add(s);
        }

        // Step 1.5: Collapse interleaved combat attacks on variant NPCs in the same pen/zone
        // (e.g. Attack Cow -> Attack Cow calf -> Attack Cow -> Attack Cow calf => [Attack Cow, Attack Cow calf])
        collapsed = collapseInterleavedCombatRuns(collapsed);

        // Step 2: If inner work still repeats a multi-step cycle (e.g. [Attack, Bury] x 5 or [Combine, MakeAll] x 2),
        // extract 1 clean inner cycle!
        if (autoDetectLoops && collapsed.size() >= 4)
        {
            LoopDetector.LoopDetection inner = LoopDetector.extractCanonicalLoop(collapsed);
            if (inner.extracted)
            {
                collapsed = inner.canonicalLoop;
            }
        }

        // Drop incidental short walk steps inside a combat/gather work zone if everything else is NPC/Object clicks
        if (collapsed.size() >= 2 && collapsed.stream().anyMatch(StateMachineCompiler::isCoreWorkStep))
        {
            List<ScriptStep> withoutMicroWalks = new ArrayList<>();
            for (ScriptStep s : collapsed)
            {
                if (s.type == StepActionType.WALK_TO)
                {
                    continue;
                }
                withoutMicroWalks.add(s);
            }
            if (!withoutMicroWalks.isEmpty())
            {
                collapsed = withoutMicroWalks;
            }
        }

        out.workSteps.addAll(collapsed);
    }

    private static void inferArchetypeAndRequiredInputs(CompileOutput out)
    {
        // Detect processing inputs consumed by WORK steps and bank withdrawals (never drop withdrawals!)
        Set<String> requiredInputs = new LinkedHashSet<>();
        Set<String> withdrawnItems = new LinkedHashSet<>();
        for (ScriptStep b : out.spec.bankSteps)
        {
            if (b.type == StepActionType.BANK_WITHDRAW && b.targetName != null && !b.targetName.trim().isEmpty())
            {
                withdrawnItems.add(b.targetName.trim());
            }
            else if (b.type == StepActionType.BANK_WITHDRAW_LIST)
            {
                withdrawnItems.addAll(GeneratedDropSafety.extractWithdrawRecipeItemNames(b.withdrawRecipe));
            }
        }
        out.spec.bankWithdrawnItems.clear();
        out.spec.bankWithdrawnItems.addAll(withdrawnItems);

        boolean hasProcessingAction = false;
        boolean buriesBones = false;
        Set<String> gatheredItems = new LinkedHashSet<>();
        for (ScriptStep w : out.workSteps)
        {
            if (w.type == StepActionType.LOOT_AREA && w.buryLootedBones)
            {
                buriesBones = true;
            }
            if (w.type == StepActionType.COMBINE_ITEMS)
            {
                hasProcessingAction = true;
                addIfNotToolOrFood(w.secondaryItemName, out, requiredInputs);
                addIfNotToolOrFood(w.targetName, out, requiredInputs);
            }
            else if (w.type == StepActionType.USE_ITEM_ON_OBJECT || w.type == StepActionType.USE_ITEM_ON_NPC)
            {
                hasProcessingAction = true;
                addIfNotToolOrFood(w.secondaryItemName, out, requiredInputs);
            }
            else if (w.type == StepActionType.ALCH_ITEM || w.type == StepActionType.CAST_SPELL_ON_ITEM)
            {
                hasProcessingAction = true;
                addIfNotToolOrFood(w.targetName, out, requiredInputs);
            }
            else if (w.type == StepActionType.INVENTORY_INTERACT)
            {
                String act = w.action == null ? "" : w.action.toLowerCase(Locale.ROOT);
                if (act.equals("bury") && GeneratedDropSafety.isBoneItem(w.targetName))
                {
                    buriesBones = true;
                }
                if (act.equals("clean") || act.equals("bury") || act.equals("crush") || act.equals("light") || act.equals("scatter"))
                {
                    hasProcessingAction = true;
                    addIfNotToolOrFood(w.targetName, out, requiredInputs);
                }
            }
            else if (w.type == StepActionType.MAKE_ALL_DIALOG)
            {
                hasProcessingAction = true;
                if (w.conditionItemName != null && !w.conditionItemName.isEmpty())
                {
                    addIfNotToolOrFood(w.conditionItemName, out, requiredInputs);
                }
            }

            if (w.type != null)
            {
                for (String g : GeneratedDropSafety.inferGatheredItemsForStep(
                        w.type.name(), w.action, w.targetName, w.expectedGainedItem))
                {
                    if (!GeneratedDropSafety.isProtectedFromDropName(
                            g,
                            out.foods.isEmpty() ? "" : out.foods.iterator().next(),
                            out.prayerPotions.isEmpty() ? "" : out.prayerPotions.iterator().next(),
                            out.spec.keepToolItems,
                            requiredInputs,
                            withdrawnItems,
                            buriesBones))
                    {
                        gatheredItems.add(g);
                    }
                }
            }
        }

        // Also include non-food/non-potion/non-tool items withdrawn in bankSteps when processing
        if (hasProcessingAction)
        {
            for (String item : withdrawnItems)
            {
                addIfNotToolOrFood(item, out, requiredInputs);
            }
        }
        out.spec.requiredInputItems.clear();
        out.spec.requiredInputItems.addAll(requiredInputs);
        out.spec.gatheredItemNames.clear();
        out.spec.gatheredItemNames.addAll(gatheredItems);

        // Compile-time drop protection: never allow recorded drops of food, potions, tools,
        // required inputs, bank withdrawals, or buried bones to turn into drop-all rules.
        String detectedFood = out.foods.isEmpty() ? "" : out.foods.iterator().next();
        String detectedPrayer = out.prayerPotions.isEmpty() ? "" : out.prayerPotions.iterator().next();
        List<String> safeDrops = new ArrayList<>();
        for (String candidate : out.spec.dropItemNames)
        {
            if (GeneratedDropSafety.matchesAnyItemName(candidate, out.foods)
                    || GeneratedDropSafety.matchesAnyItemName(candidate, out.prayerPotions))
            {
                continue;
            }
            if (GeneratedDropSafety.isProtectedFromDropName(
                    candidate, detectedFood, detectedPrayer,
                    out.spec.keepToolItems, requiredInputs, withdrawnItems, buriesBones))
            {
                continue;
            }
            if (!GeneratedDropSafety.matchesAnyItemName(candidate, safeDrops))
            {
                safeDrops.add(candidate);
            }
        }
        out.spec.dropItemNames.clear();
        out.spec.dropItemNames.addAll(safeDrops);

        boolean hasCombat = out.workSteps.stream().anyMatch(StateMachineCompiler::isCombatStep);
        boolean hasDrop = !out.spec.dropItemNames.isEmpty();
        boolean hasBank = out.spec.hasBanking;

        if (hasCombat)
        {
            out.spec.archetype = ScriptArchetype.COMBAT_LOOT_BANK;
        }
        else if (hasProcessingAction && hasBank)
        {
            out.spec.archetype = ScriptArchetype.PROCESS_BANK;
        }
        else if (hasDrop && !hasBank)
        {
            out.spec.archetype = ScriptArchetype.GATHER_DROP;
        }
        else if (hasBank)
        {
            out.spec.archetype = ScriptArchetype.GATHER_BANK;
        }
        else
        {
            out.spec.archetype = ScriptArchetype.SEQUENTIAL_ROUTE;
        }
    }

    private static List<ScriptStep> stripReactiveSurvivalClicks(List<ScriptStep> steps, CompileOutput out)
    {
        List<ScriptStep> kept = new ArrayList<>();
        List<ScriptStep> stripped = new ArrayList<>();

        for (ScriptStep s : steps)
        {
            if (s.type == StepActionType.INVENTORY_INTERACT)
            {
                String act = s.action == null ? "" : s.action.trim().toLowerCase(Locale.ROOT);
                String name = s.targetName == null ? "" : s.targetName.trim();
                String lower = name.toLowerCase(Locale.ROOT);

                if (act.equals("eat"))
                {
                    if (!name.isEmpty()) out.foods.add(name);
                    out.spec.strippedReactiveEatClicks++;
                    stripped.add(s);
                    continue;
                }
                if (act.equals("drink") && isReactivePotion(lower))
                {
                    if (isPrayerPotion(lower))
                    {
                        if (!name.isEmpty()) out.prayerPotions.add(name);
                    }
                    else
                    {
                        out.detectedBoostOrAntifire = true;
                    }
                    out.spec.strippedReactivePotionClicks++;
                    stripped.add(s);
                    continue;
                }
            }
            kept.add(s.copy());
        }

        // Safety fallback: if the entire recording consisted ONLY of eating/drinking, don't empty it
        return kept.isEmpty() ? stripped : kept;
    }

    private static void finalizeAnchorsAndBank(CompileOutput out)
    {
        // Detect BankLocation from bankSteps
        for (ScriptStep b : out.spec.bankSteps)
        {
            if ((b.type == StepActionType.BANK_OPEN || b.type == StepActionType.DEPOSIT_BOX_OPEN) && b.hasWorldAnchor())
            {
                out.spec.bankAnchorX = b.worldX;
                out.spec.bankAnchorY = b.worldY;
                out.spec.bankAnchorPlane = b.worldPlane;
                String match = LocationCatalog.matchNearestBankLocation(b.worldX, b.worldY, b.worldPlane, 18);
                if (!"NEAREST".equals(match))
                {
                    out.detectedBankLocation = match;
                }
                break;
            }
        }
        if (!out.spec.hasBankAnchor() && !"NEAREST".equals(out.detectedBankLocation))
        {
            BankLocation bl = GeneratedWalkerCoordinator.parseBankLocation(out.detectedBankLocation);
            if (bl != null && bl.getWorldPoint() != null)
            {
                WorldPoint wp = bl.getWorldPoint();
                out.spec.bankAnchorX = wp.getX();
                out.spec.bankAnchorY = wp.getY();
                out.spec.bankAnchorPlane = wp.getPlane();
            }
        }

        // Work anchor & bounding workRadius: compute centroid on dominant plane across all anchored
        // work steps so wide combat pens or multi-spot work loops never bounce back to TRAVEL_TO_WORK.
        List<ScriptStep> anchoredWork = new ArrayList<>();
        for (ScriptStep w : out.workSteps)
        {
            if (w.hasWorldAnchor())
            {
                anchoredWork.add(w);
            }
        }
        if (!anchoredWork.isEmpty())
        {
            int dominantPlane = findDominantPlane(anchoredWork);
            long sumX = 0;
            long sumY = 0;
            int count = 0;
            for (ScriptStep w : anchoredWork)
            {
                if (w.worldPlane == dominantPlane)
                {
                    sumX += w.worldX;
                    sumY += w.worldY;
                    count++;
                }
            }
            int cx = (int) Math.round((double) sumX / Math.max(1, count));
            int cy = (int) Math.round((double) sumY / Math.max(1, count));
            out.spec.workAnchorX = cx;
            out.spec.workAnchorY = cy;
            out.spec.workAnchorPlane = dominantPlane;

            int maxDist = 0;
            for (ScriptStep w : anchoredWork)
            {
                if (w.worldPlane == dominantPlane)
                {
                    int dist = Math.max(Math.abs(w.worldX - cx), Math.abs(w.worldY - cy));
                    if (dist > maxDist)
                    {
                        maxDist = dist;
                    }
                }
            }
            out.spec.workRadius = Math.max(18, Math.min(90, maxDist + 10));
        }
        if (!out.spec.hasWorkAnchor())
        {
            for (int i = out.spec.travelToWorkSteps.size() - 1; i >= 0; i--)
            {
                ScriptStep t = out.spec.travelToWorkSteps.get(i);
                if (t.hasWorldAnchor())
                {
                    out.spec.workAnchorX = t.worldX;
                    out.spec.workAnchorY = t.worldY;
                    out.spec.workAnchorPlane = t.worldPlane;
                    break;
                }
            }
        }
    }

    private static int findDominantPlane(List<ScriptStep> steps)
    {
        int[] counts = new int[4];
        for (ScriptStep s : steps)
        {
            int p = Math.max(0, Math.min(3, s.worldPlane));
            counts[p]++;
        }
        int bestPlane = steps.get(0).worldPlane;
        int bestCount = -1;
        for (int p = 0; p < counts.length; p++)
        {
            if (counts[p] > bestCount)
            {
                bestCount = counts[p];
                bestPlane = p;
            }
        }
        return bestPlane;
    }

    /**
     * Within any contiguous run of Attack steps in the same zone (within 24 tiles on the same plane),
     * keep each distinct NPC target once so alternating kills (e.g. Cow / Cow calf) stay compact.
     */
    private static List<ScriptStep> collapseInterleavedCombatRuns(List<ScriptStep> steps)
    {
        if (steps.size() < 3)
        {
            return steps;
        }
        List<ScriptStep> out = new ArrayList<>(steps.size());
        int i = 0;
        while (i < steps.size())
        {
            ScriptStep cur = steps.get(i);
            if (!isCombatAttackStep(cur))
            {
                out.add(cur);
                i++;
                continue;
            }
            int runEnd = i;
            while (runEnd + 1 < steps.size()
                    && isCombatAttackStep(steps.get(runEnd + 1))
                    && sameCombatArea(cur, steps.get(runEnd + 1)))
            {
                runEnd++;
            }
            Set<String> seenTargets = new LinkedHashSet<>();
            for (int k = i; k <= runEnd; k++)
            {
                ScriptStep atk = steps.get(k);
                String key = (atk.targetName == null ? "" : atk.targetName.trim().toLowerCase(Locale.ROOT));
                if (key.isEmpty())
                {
                    key = "#" + atk.targetId;
                }
                if (seenTargets.add(key))
                {
                    out.add(atk);
                }
            }
            i = runEnd + 1;
        }
        return out;
    }

    private static boolean isCombatAttackStep(ScriptStep s)
    {
        return s != null && s.type == StepActionType.INTERACT_NPC
                && s.action != null && "Attack".equalsIgnoreCase(s.action.trim());
    }

    private static boolean sameCombatArea(ScriptStep a, ScriptStep b)
    {
        if (!a.hasWorldAnchor() || !b.hasWorldAnchor())
        {
            return true;
        }
        if (a.worldPlane != b.worldPlane)
        {
            return false;
        }
        return Math.max(Math.abs(a.worldX - b.worldX), Math.abs(a.worldY - b.worldY)) <= 24;
    }

    // ---- Helpers ----

    private static List<ScriptStep> selectBestBankBlock(List<List<ScriptStep>> blocks)
    {
        if (blocks.isEmpty()) return new ArrayList<>();
        if (blocks.size() == 1) return blocks.get(0);
        // Prefer the 2nd bank block when it has >= actions of the 1st, otherwise pick the richest block
        List<ScriptStep> best = blocks.get(0);
        for (int i = 1; i < blocks.size(); i++)
        {
            List<ScriptStep> cand = blocks.get(i);
            if (cand.size() > best.size() || (i == 1 && cand.size() >= best.size()))
            {
                best = cand;
            }
        }
        return best;
    }

    private static List<ScriptStep> selectBestWorkSegment(List<List<ScriptStep>> segs)
    {
        if (segs.isEmpty()) return new ArrayList<>();
        if (segs.size() == 1) return segs.get(0);
        List<ScriptStep> best = segs.get(0);
        int bestWorkCount = countWorkSteps(best);
        for (int i = 1; i < segs.size(); i++)
        {
            List<ScriptStep> cand = segs.get(i);
            int wc = countWorkSteps(cand);
            if (wc > bestWorkCount || (i == 1 && wc >= bestWorkCount && cand.size() >= best.size()))
            {
                best = cand;
                bestWorkCount = wc;
            }
        }
        return best;
    }

    private static int countWorkSteps(List<ScriptStep> steps)
    {
        int c = 0;
        for (ScriptStep s : steps) if (isCoreWorkStep(s)) c++;
        return c;
    }

    private static boolean containsAnyBankStep(List<ScriptStep> steps)
    {
        for (ScriptStep s : steps) if (isBankStep(s)) return true;
        return false;
    }

    private static boolean containsCoreWorkStep(List<ScriptStep> steps)
    {
        for (ScriptStep s : steps) if (isCoreWorkStep(s)) return true;
        return false;
    }

    private static boolean containsAnyTravelStep(List<ScriptStep> steps)
    {
        for (ScriptStep s : steps) if (isTravelStep(s)) return true;
        return false;
    }

    static boolean isBankStep(ScriptStep s)
    {
        if (s == null || s.type == null) return false;
        switch (s.type)
        {
            case BANK_OPEN:
            case BANK_DEPOSIT_ALL:
            case BANK_DEPOSIT_ALL_EXCEPT:
            case BANK_DEPOSIT_EQUIPMENT:
            case BANK_DEPOSIT_ITEM:
            case BANK_WITHDRAW:
            case BANK_WITHDRAW_LIST:
            case BANK_CLOSE:
            case BANK_AT_LOCATION:
            case DEPOSIT_BOX_OPEN:
            case DEPOSIT_BOX_DEPOSIT_ALL:
            case DEPOSIT_BOX_CLOSE:
                return true;
            default:
                return false;
        }
    }

    static boolean isLootStep(ScriptStep s)
    {
        return s != null && (s.type == StepActionType.LOOT_GROUND_ITEM || s.type == StepActionType.LOOT_AREA);
    }

    static boolean isDropStep(ScriptStep s)
    {
        return s != null && (s.type == StepActionType.INVENTORY_DROP || s.type == StepActionType.INVENTORY_DROP_ALL);
    }

    static boolean isCombatStep(ScriptStep s)
    {
        if (s == null) return false;
        if (s.type == StepActionType.INTERACT_NPC && "Attack".equalsIgnoreCase(s.action)) return true;
        return s.type == StepActionType.CAST_SPELL_ON_NPC;
    }

    static boolean isTravelStep(ScriptStep s)
    {
        if (s == null || s.type == null) return false;
        if (s.type == StepActionType.WALK_TO || s.type == StepActionType.SMART_TELEPORT) return true;
        if (s.type == StepActionType.EQUIPMENT_INTERACT) return true;
        if (s.type == StepActionType.CAST_SPELL && s.spellName != null
                && s.spellName.toUpperCase(Locale.ROOT).contains("TELEPORT")) return true;
        if (s.type == StepActionType.INVENTORY_INTERACT)
        {
            String act = s.action == null ? "" : s.action.toLowerCase(Locale.ROOT);
            String name = s.targetName == null ? "" : s.targetName.toLowerCase(Locale.ROOT);
            if (act.equals("break") || act.equals("teleport") || act.equals("rub")
                    || name.contains("teleport") || name.contains("ring of dueling") || name.contains("amulet of glory"))
            {
                return true;
            }
        }
        return s.type == StepActionType.INTERACT_OBJECT && s.waitCondition == WaitCondition.WAIT_FOR_PLANE_CHANGE;
    }

    static boolean isCoreWorkStep(ScriptStep s)
    {
        return s != null
                && !isBankStep(s)
                && !isTravelStep(s)
                && !isLootStep(s)
                && !isDropStep(s)
                && s.type != StepActionType.GEAR_UP_INVENTORY_SETUP
                && s.type != StepActionType.SAFE_BREAK_CHECKPOINT
                && s.type != StepActionType.WAIT;
    }

    private static boolean sameWorkSignature(ScriptStep a, ScriptStep b)
    {
        if (a.type != b.type) return false;
        if (a.drainsDialogue || b.drainsDialogue) return false;
        String aa = a.action == null ? "" : a.action.trim();
        String ba = b.action == null ? "" : b.action.trim();
        if (!aa.equalsIgnoreCase(ba)) return false;
        String as = a.secondaryItemName == null ? "" : a.secondaryItemName.trim();
        String bs = b.secondaryItemName == null ? "" : b.secondaryItemName.trim();
        if (!as.equalsIgnoreCase(bs)) return false;
        String at = a.targetName == null ? "" : a.targetName.trim();
        String bt = b.targetName == null ? "" : b.targetName.trim();
        boolean targetMatch = (!at.isEmpty() || !bt.isEmpty()) ? at.equalsIgnoreCase(bt) : (a.targetId > 0 && a.targetId == b.targetId);
        if (!targetMatch) return false;
        if ((a.type == StepActionType.INTERACT_OBJECT || a.type == StepActionType.USE_ITEM_ON_OBJECT)
                && a.hasWorldAnchor() && b.hasWorldAnchor())
        {
            if (a.worldPlane != b.worldPlane) return false;
            if (Math.abs(a.worldX - b.worldX) + Math.abs(a.worldY - b.worldY) > 8) return false;
        }
        return true;
    }

    private static boolean isReactivePotion(String lowerName)
    {
        return isPrayerPotion(lowerName)
                || lowerName.contains("antifire")
                || lowerName.contains("combat potion")
                || lowerName.contains("super strength")
                || lowerName.contains("super attack")
                || lowerName.contains("super defence")
                || lowerName.contains("ranging potion")
                || lowerName.contains("bastion")
                || lowerName.contains("battlemage")
                || lowerName.contains("magic potion")
                || lowerName.contains("stamina")
                || lowerName.contains("anti-venom")
                || lowerName.contains("antipoison")
                || lowerName.contains("antidote");
    }

    private static boolean isPrayerPotion(String lowerName)
    {
        return lowerName.contains("prayer potion")
                || lowerName.contains("super restore")
                || lowerName.contains("sanfew")
                || lowerName.contains("moonlight moth");
    }

    private static void addIfNotToolOrFood(String itemName, CompileOutput out, Set<String> dest)
    {
        if (itemName == null || itemName.trim().isEmpty()) return;
        String clean = itemName.trim();
        String lower = clean.toLowerCase(Locale.ROOT);
        if (isToolItemName(lower) || isReactivePotion(lower)) return;
        for (String f : out.foods)
        {
            if (f.equalsIgnoreCase(clean)) return;
        }
        dest.add(clean);
    }

    private static void collectToolsFromRecording(ParsedRecording rec, Set<String> out)
    {
        if (rec == null || rec.startingInventoryIds == null) return;
        for (Integer id : rec.startingInventoryIds)
        {
            String name = rec.resolveItemName(id, "");
            if (!name.isEmpty() && isToolItemName(name.toLowerCase(Locale.ROOT)))
            {
                out.add(name);
            }
        }
    }

    static boolean isToolItemName(String lower)
    {
        return lower.contains("axe")
                || lower.contains("pickaxe")
                || lower.contains("fishing rod")
                || lower.contains("fly fishing")
                || lower.contains("lobster pot")
                || lower.contains("small fishing net")
                || lower.contains("big fishing net")
                || lower.contains("harpoon")
                || lower.contains("karambwan vessel")
                || lower.equals("knife")
                || lower.equals("chisel")
                || lower.equals("hammer")
                || lower.equals("tinderbox")
                || lower.equals("needle")
                || lower.equals("thread")
                || lower.contains("mould")
                || lower.equals("pestle and mortar")
                || lower.equals("glassblowing pipe")
                || lower.contains("rune pouch")
                || lower.contains("looting bag")
                || lower.contains("herb sack")
                || lower.contains("gem bag")
                || lower.contains("coal bag")
                || lower.contains("plank sack")
                || lower.equals("coins")
                || lower.equals("feather")
                || lower.equals("fishing bait")
                || lower.contains("ring of dueling")
                || lower.contains("amulet of glory")
                || lower.contains("games necklace")
                || lower.contains("teleport");
    }

    private static int computeCoordinateSpread(List<ScriptStep> steps)
    {
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        int count = 0;
        for (ScriptStep s : steps)
        {
            if (s.hasWorldAnchor())
            {
                minX = Math.min(minX, s.worldX);
                maxX = Math.max(maxX, s.worldX);
                minY = Math.min(minY, s.worldY);
                maxY = Math.max(maxY, s.worldY);
                count++;
            }
        }
        return count < 2 ? 0 : Math.max(maxX - minX, maxY - minY);
    }

    private static int firstIndexMatching(List<ScriptStep> list, java.util.function.Predicate<ScriptStep> pred)
    {
        for (int i = 0; i < list.size(); i++)
        {
            if (pred.test(list.get(i))) return i;
        }
        return -1;
    }

    private static int lastIndexMatching(List<ScriptStep> list, java.util.function.Predicate<ScriptStep> pred)
    {
        for (int i = list.size() - 1; i >= 0; i--)
        {
            if (pred.test(list.get(i))) return i;
        }
        return -1;
    }

    private static boolean containsIgnoreCase(List<String> list, String value)
    {
        for (String s : list) if (s.equalsIgnoreCase(value)) return true;
        return false;
    }

    private static void renumber(List<ScriptStep> list, String prefix)
    {
        for (int i = 0; i < list.size(); i++)
        {
            list.get(i).id = prefix + "_" + (i + 1);
        }
    }
}
