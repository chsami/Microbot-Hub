package net.runelite.client.plugins.microbot.droscriptmaker.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Complete portable specification for a 3-lane generated standalone Microbot plugin JAR.
 */
public class ScriptBlueprint
{
    public int blueprintVersion = 3;
    public String pluginName = "My Recorded Script";
    public String pluginPrefix = "[Dro] ";
    public String author = "droplugins";
    public String version = "1.0.0";
    public String minClientVersion = "2.6.80";
    public String description = "Generated from a [Dro] Recorder gameplay loop.";
    public List<String> tags = new ArrayList<>();
    public List<String> trackedSkills = new ArrayList<>();
    public String sourceRecordingName = "";
    public int detectedLoopCount = 1;
    public String detectedBankLocation = "NEAREST";
    public String matchedInventorySetup = "";

    public ScriptConfigDefaults defaults = new ScriptConfigDefaults();
    public HumanRhythmProfile rhythm = new HumanRhythmProfile();
    public StateMachineSpec stateMachine = new StateMachineSpec();

    /** Lane 1: Runs once on startup (e.g. Gear Up with Inventory Setup -> Walk To Spot). */
    public List<ScriptStep> onStartSteps = new ArrayList<>();

    /** Lane 2: Main repeating loop (imported from [Dro] Recorder + dragged presets). */
    public List<ScriptStep> steps = new ArrayList<>();

    /** Lane 3: Runs automatically when inventory fills or food/supplies run out, then resumes Lane 2. */
    public List<ScriptStep> whenFullSteps = new ArrayList<>();

    public List<ScriptStep> stepsForLane(ScriptLane lane)
    {
        if (lane == ScriptLane.BEFORE_START)
        {
            return onStartSteps;
        }
        if (lane == ScriptLane.WHEN_FULL)
        {
            return whenFullSteps;
        }
        return steps;
    }

    public String fullDisplayName()
    {
        String prefix = pluginPrefix == null ? "" : pluginPrefix.trim();
        String name = pluginName == null ? "Recorded Script" : pluginName.trim();
        if (prefix.isEmpty() || name.startsWith(prefix))
        {
            return name;
        }
        return prefix + " " + name;
    }

    public int enabledStepCount()
    {
        int smCount = stateMachine == null ? 0
                : countEnabled(stateMachine.travelToWorkSteps)
                + countEnabled(stateMachine.returnToBankSteps)
                + countEnabled(stateMachine.bankSteps);
        return countEnabled(onStartSteps) + countEnabled(steps) + countEnabled(whenFullSteps) + smCount;
    }

    private static int countEnabled(List<ScriptStep> list)
    {
        if (list == null) return 0;
        int c = 0;
        for (ScriptStep s : list)
        {
            if (s != null && s.enabled) c++;
        }
        return c;
    }
}
