package net.runelite.client.plugins.microbot.droscriptmaker.model;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight preview metadata shown in the Recordings tab before full import.
 */
public class RecordingSummary
{
    public Path sourcePath;
    public Path eventsFile;
    public Path sessionFile;
    public String name;
    public long lastModifiedMs;
    public long sizeBytes;
    public boolean compressed;
    public boolean finalizedCleanly;
    public long durationMs;
    public int menuClickCount;
    public int tickCount;
    public int mistakeMarkerCount;
    public List<String> skillsDetected = new ArrayList<>();
    public String healthStatus = "READY"; // READY, WARN, BLOCKED
    public String healthHeadline = "";

    public String formattedDuration()
    {
        long totalSeconds = Math.max(0, durationMs / 1000L);
        long mins = totalSeconds / 60L;
        long secs = totalSeconds % 60L;
        if (mins >= 60)
        {
            long hrs = mins / 60L;
            mins = mins % 60L;
            return String.format("%dh %02dm %02ds", hrs, mins, secs);
        }
        return String.format("%dm %02ds", mins, secs);
    }
}
