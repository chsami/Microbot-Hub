package net.runelite.client.plugins.microbot.droscriptmaker.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Output of analyzing a [Dro] Recorder session into both a canonical single loop and full timeline.
 */
public class AnalysisResult
{
    public RecordingHealthReport health = new RecordingHealthReport();
    public ScriptBlueprint blueprint = new ScriptBlueprint();
    public List<ScriptStep> singleLoopSteps = new ArrayList<>();
    public List<ScriptStep> fullTimelineSteps = new ArrayList<>();
    public int detectedLoops = 1;
    public boolean loopExtracted = false;
    public String loopSummary = "";
    public int filteredNoiseClicks;
    public int filteredMistakeClicks;
    public List<String> detectedFoods = new ArrayList<>();
    public List<String> detectedPrayerPotions = new ArrayList<>();
    public List<String> detectedSkills = new ArrayList<>();
}
