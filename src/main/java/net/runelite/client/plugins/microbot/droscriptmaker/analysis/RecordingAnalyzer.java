package net.runelite.client.plugins.microbot.droscriptmaker.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.io.RecordingHealthValidator;
import net.runelite.client.plugins.microbot.droscriptmaker.model.AnalysisResult;
import net.runelite.client.plugins.microbot.droscriptmaker.model.HumanizationLevel;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingRole;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsItem;
import net.runelite.client.plugins.microbot.inventorysetups.MInventorySetupsPlugin;

/**
 * End-to-end recording analysis pipeline supporting BOTH single recordings AND stacked/ordered
 * multi-recording inputs. Compiles recordings into a true condition-driven State Machine.
 */
public final class RecordingAnalyzer
{
    public static final class StackedInput
    {
        public final ParsedRecording recording;
        public final RecordingRole role;

        public StackedInput(ParsedRecording recording, RecordingRole role)
        {
            this.recording = recording;
            this.role = role == null ? RecordingRole.AUTO : role;
        }
    }

    private RecordingAnalyzer()
    {
    }

    public static AnalysisResult analyze(
            ParsedRecording recording,
            boolean autoDetectLoops,
            boolean filterMistakeWindows,
            String defaultAuthor,
            OverlayStyle defaultOverlayStyle)
    {
        return analyzeStacked(
                List.of(new StackedInput(recording, RecordingRole.AUTO)),
                autoDetectLoops,
                filterMistakeWindows,
                defaultAuthor,
                defaultOverlayStyle);
    }

    public static AnalysisResult analyzeStacked(
            List<StackedInput> inputs,
            boolean autoDetectLoops,
            boolean filterMistakeWindows,
            String defaultAuthor,
            OverlayStyle defaultOverlayStyle)
    {
        AnalysisResult result = new AnalysisResult();
        if (inputs == null || inputs.isEmpty())
        {
            return result;
        }

        ParsedRecording primaryRec = inputs.get(0).recording;
        result.health = RecordingHealthValidator.validate(primaryRec);

        List<StateMachineCompiler.StackedSegment> segments = new ArrayList<>();
        Map<String, Integer> totalSkillXp = new LinkedHashMap<>();
        List<String> sessionNames = new ArrayList<>();

        for (StackedInput input : inputs)
        {
            if (input == null || input.recording == null) continue;
            ParsedRecording rec = input.recording;
            sessionNames.add(rec.sessionName);

            MicrobotApiMatcher.MatchOutput matched = MicrobotApiMatcher.match(rec, filterMistakeWindows);
            result.filteredNoiseClicks += matched.filteredNoiseClicks;
            result.filteredMistakeClicks += matched.filteredMistakeClicks;
            for (String f : matched.detectedFoods) if (!result.detectedFoods.contains(f)) result.detectedFoods.add(f);
            for (String p : matched.detectedPrayerPotions) if (!result.detectedPrayerPotions.contains(p)) result.detectedPrayerPotions.add(p);

            for (Map.Entry<String, Integer> e : rec.skillXpGain.entrySet())
            {
                totalSkillXp.merge(e.getKey(), e.getValue(), Integer::sum);
            }

            for (ScriptStep step : matched.steps)
            {
                step.sourceTag = "RECORDED";
                result.fullTimelineSteps.add(step.copy());
            }

            segments.add(new StateMachineCompiler.StackedSegment(
                    rec, input.role, matched.steps, matched.detectedFoods, matched.detectedPrayerPotions));
        }

        // Sort detected skills by total XP gained descending
        List<Map.Entry<String, Integer>> skillEntries = new ArrayList<>(totalSkillXp.entrySet());
        skillEntries.sort(Comparator.comparingInt((Map.Entry<String, Integer> e) -> e.getValue()).reversed());
        for (Map.Entry<String, Integer> entry : skillEntries)
        {
            result.detectedSkills.add(entry.getKey());
        }

        // Also retain LoopDetector diagnostics on the combined raw timeline
        LoopDetector.LoopDetection rawDetection = LoopDetector.extractCanonicalLoop(result.fullTimelineSteps);
        for (ScriptStep s : rawDetection.canonicalLoop)
        {
            s.sourceTag = "RECORDED";
            result.singleLoopSteps.add(s);
        }

        // Compile the real condition-driven State Machine across all stacked/single segments!
        StateMachineCompiler.CompileOutput compiled = StateMachineCompiler.compile(segments, autoDetectLoops);
        result.detectedLoops = Math.max(compiled.detectedLoopCount, rawDetection.loopCount);
        result.loopExtracted = compiled.loopExtracted || rawDetection.extracted;
        result.loopSummary = compiled.summary;

        // Build ScriptBlueprint
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.sourceRecordingName = String.join(" + ", sessionNames);
        bp.author = (defaultAuthor == null || defaultAuthor.trim().isEmpty()) ? "droplugins" : defaultAuthor.trim();
        bp.pluginPrefix = "[Dro] ";
        bp.version = "1.0.0";
        bp.minClientVersion = "2.6.80";
        bp.trackedSkills.addAll(result.detectedSkills);

        StateMachineCompiler.applyToBlueprint(compiled, bp);

        // Calibrate human cadence from the richest recording (prefer activity recording if stacked)
        ParsedRecording rhythmSource = primaryRec;
        for (StackedInput in : inputs)
        {
            if (in.recording != null && in.recording.menuClickCount > rhythmSource.menuClickCount)
            {
                rhythmSource = in.recording;
            }
        }
        String primarySkill = result.detectedSkills.isEmpty() ? "" : result.detectedSkills.get(0);
        bp.rhythm = HumanRhythmExtractor.extract(rhythmSource, primarySkill);

        // Auto-match saved InventorySetup against tick #1 equipment + inventory (leaves useInventorySetup=false by default)
        String matchedSetup = matchSavedInventorySetup(primaryRec);
        if (!matchedSetup.isEmpty())
        {
            bp.matchedInventorySetup = matchedSetup;
            bp.defaults.inventorySetupName = matchedSetup;
        }
        bp.defaults.useInventorySetup = false;

        String questName = "";
        for (StackedInput in : inputs)
        {
            if (in.recording != null && !in.recording.detectedQuestName.isEmpty())
            {
                questName = in.recording.detectedQuestName;
                break;
            }
        }
        bp.pluginName = !questName.isEmpty()
                ? questName
                : suggestPluginName(bp.steps, result.detectedSkills, bp.stateMachine.hasBanking);
        bp.description = suggestDescription(bp, result.detectedSkills);
        bp.tags.addAll(suggestTags(bp, result.detectedSkills));

        bp.defaults.overlayStyle = defaultOverlayStyle == null ? OverlayStyle.DRO_BRASS : defaultOverlayStyle;
        bp.defaults.humanizationLevel = HumanizationLevel.NATURAL;
        bp.defaults.useEfficientWalker = true;

        result.blueprint = bp;
        return result;
    }

    private static String matchSavedInventorySetup(ParsedRecording recording)
    {
        if (recording == null || (recording.startingEquipmentIds.isEmpty() && recording.startingInventoryIds.isEmpty()))
        {
            return "";
        }
        try
        {
            List<InventorySetup> saved = MInventorySetupsPlugin.getInventorySetups();
            if (saved == null || saved.isEmpty())
            {
                return "";
            }
            Set<Integer> recorded = new LinkedHashSet<>();
            recorded.addAll(recording.startingEquipmentIds);
            recorded.addAll(recording.startingInventoryIds);

            String bestName = "";
            double bestScore = 0.65;
            for (InventorySetup setup : saved)
            {
                if (setup == null || setup.getName() == null || setup.getName().isEmpty())
                {
                    continue;
                }
                Set<Integer> setupIds = new LinkedHashSet<>();
                collectIds(setup.getEquipment(), setupIds);
                collectIds(setup.getInventory(), setupIds);
                if (setupIds.isEmpty()) continue;

                int hits = 0;
                for (Integer id : setupIds)
                {
                    if (recorded.contains(id)) hits++;
                }
                double score = (double) hits / (double) setupIds.size();
                if (score > bestScore)
                {
                    bestScore = score;
                    bestName = setup.getName();
                }
            }
            return bestName;
        }
        catch (Throwable ignored)
        {
            return "";
        }
    }

    private static void collectIds(List<InventorySetupsItem> items, Set<Integer> out)
    {
        if (items == null) return;
        for (InventorySetupsItem item : items)
        {
            if (item != null && item.getId() > 0) out.add(item.getId());
        }
    }

    private static String suggestPluginName(List<ScriptStep> workSteps, List<String> skills, boolean hasBanking)
    {
        String primarySubject = "";
        String primaryVerb = "";

        for (ScriptStep s : workSteps)
        {
            if (primarySubject.isEmpty())
            {
                switch (s.type)
                {
                    case INTERACT_OBJECT:
                        if (!isGenericDoorOrStairs(s.targetName))
                        {
                            primaryVerb = s.action;
                            primarySubject = s.targetName;
                        }
                        break;
                    case INTERACT_NPC:
                        primaryVerb = s.action;
                        primarySubject = s.targetName;
                        break;
                    case ALCH_ITEM:
                        primaryVerb = "Alch";
                        primarySubject = s.targetName;
                        break;
                    case COMBINE_ITEMS:
                        primaryVerb = "Craft";
                        primarySubject = s.secondaryItemName.isEmpty() ? s.targetName : s.secondaryItemName;
                        break;
                    case USE_ITEM_ON_OBJECT:
                        primaryVerb = "Process";
                        primarySubject = s.secondaryItemName;
                        break;
                    case INVENTORY_INTERACT:
                        if (!isTeleportOrGearItem(s.targetName))
                        {
                            primaryVerb = s.action;
                            primarySubject = s.targetName;
                        }
                        break;
                    default:
                        break;
                }
            }
        }

        if (!primarySubject.isEmpty())
        {
            String clean = titleCase(primarySubject);
            if ("Attack".equalsIgnoreCase(primaryVerb))
            {
                return clean + " Killer";
            }
            if (!skills.isEmpty())
            {
                String skillName = titleCase(skills.get(0));
                if (!clean.toLowerCase(Locale.ROOT).contains(skillName.toLowerCase(Locale.ROOT)))
                {
                    return clean + " " + skillName + (hasBanking ? " Loop" : "");
                }
            }
            if (!primaryVerb.isEmpty() && primaryVerb.length() <= 10)
            {
                return titleCase(primaryVerb) + " " + clean;
            }
            return clean + " Loop";
        }
        if (!skills.isEmpty())
        {
            return titleCase(skills.get(0)) + (hasBanking ? " Bank Loop" : " Loop");
        }
        return "Custom Recorded Loop";
    }

    private static String suggestDescription(ScriptBlueprint bp, List<String> skills)
    {
        StringBuilder sb = new StringBuilder("Automated ");
        if (!skills.isEmpty())
        {
            sb.append(titleCase(skills.get(0))).append(" ");
        }
        sb.append(bp.stateMachine.archetype.getLabel().toLowerCase(Locale.ROOT))
                .append(" state machine generated by [Dro] Script Maker.");
        return sb.toString();
    }

    private static List<String> suggestTags(ScriptBlueprint bp, List<String> skills)
    {
        Set<String> tags = new LinkedHashSet<>();
        tags.add("dro");
        tags.add("scriptmaker");
        tags.add("microbot");
        for (String skill : skills)
        {
            tags.add(skill.toLowerCase(Locale.ROOT));
            if (tags.size() >= 6) break;
        }
        if (bp.stateMachine.hasBanking) tags.add("banking");
        return new ArrayList<>(tags);
    }

    private static boolean isGenericDoorOrStairs(String name)
    {
        if (name == null) return true;
        String l = name.toLowerCase(Locale.ROOT);
        return l.contains("door") || l.contains("gate") || l.contains("stair")
                || l.contains("ladder") || l.contains("spirit tree");
    }

    private static boolean isTeleportOrGearItem(String name)
    {
        if (name == null) return true;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("necklace") || lower.contains("ring of") || lower.contains("amulet of")
                || lower.contains("teleport") || lower.contains("bracelet") || lower.contains("cape");
    }

    private static String titleCase(String raw)
    {
        if (raw == null || raw.trim().isEmpty()) return "";
        String[] parts = raw.trim().replace('_', ' ').split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts)
        {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }
}
