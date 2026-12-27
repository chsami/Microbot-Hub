package net.runelite.client.plugins.microbot.droscriptmaker.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Result of the "No Crazy Settings" preflight validation on a [Dro] Recorder capture.
 */
public class RecordingHealthReport
{
    public enum Status
    {
        READY,
        WARN,
        BLOCKED
    }

    public Status status = Status.READY;
    public String headline = "Recording looks clean and ready to build.";
    public List<String> checksPassed = new ArrayList<>();
    public List<String> warnings = new ArrayList<>();
    public List<String> blockers = new ArrayList<>();

    public int totalMenuClicks;
    public int totalTicks;
    public int mistakeMarkers;
    public int anchorMarkers;
    public long droppedLines;
    public long essentialRecordsLost;
    public boolean hasSessionStop;
    public boolean hasTickSnapshots;
    public boolean hasInventoryEvents;
}
