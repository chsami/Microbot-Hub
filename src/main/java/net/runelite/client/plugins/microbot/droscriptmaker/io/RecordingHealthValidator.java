package net.runelite.client.plugins.microbot.droscriptmaker.io;

import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingHealthReport;

/**
 * Preflight validator enforcing the "No Crazy Settings" rule for [Dro] Recorder captures.
 * Surfaces clear actionable feedback if tick snapshots, inventory events, or clean shutdown are missing.
 */
public final class RecordingHealthValidator
{
    private RecordingHealthValidator()
    {
    }

    public static RecordingHealthReport validate(ParsedRecording recording)
    {
        RecordingHealthReport report = new RecordingHealthReport();
        if (recording == null)
        {
            report.status = RecordingHealthReport.Status.BLOCKED;
            report.headline = "No recording loaded.";
            report.blockers.add("Could not read recording data.");
            return report;
        }

        report.totalMenuClicks = recording.menuClickCount;
        report.totalTicks = recording.ticks.size();
        report.mistakeMarkers = recording.mistakeTicks.size();
        report.anchorMarkers = recording.anchorAnnotations.size();
        report.droppedLines = recording.droppedLines;
        report.essentialRecordsLost = recording.essentialRecordsLost;
        report.hasSessionStop = recording.hasSessionStop;
        report.hasTickSnapshots = !recording.ticks.isEmpty();
        report.hasInventoryEvents = recording.inventoryEventCount > 0;

        // 1. Must have player actions
        if (recording.menuClickCount == 0)
        {
            report.blockers.add("No menu clicks were recorded. Enable [Dro] Recorder, perform 1-3 loops, then turn it off.");
        }
        else
        {
            report.checksPassed.add("Captured " + recording.menuClickCount + " menu action(s).");
        }

        // 2. Tick snapshots check (critical for default settings)
        if (recording.ticks.isEmpty())
        {
            report.warnings.add("Tick snapshots missing (session.jsonl(.gz) not found or 'Record tick snapshots' was OFF). Keep [Dro] Recorder on default settings for accurate inventory & wait inference.");
        }
        else
        {
            report.checksPassed.add("Tick snapshots active (" + recording.ticks.size() + " ticks).");
        }

        // 3. Clean stop check
        if (!recording.hasSessionStop || recording.truncatedStream)
        {
            report.warnings.add("Recording was not cleanly stopped (missing session_stop). Turn OFF [Dro] Recorder before importing so the final actions flush cleanly.");
        }
        else
        {
            report.checksPassed.add("Recording finalized cleanly.");
        }

        // 4. Dropped essential evidence
        if (recording.essentialRecordsLost > 0)
        {
            report.warnings.add("Recorder dropped " + recording.essentialRecordsLost + " essential record(s) under load; verify steps carefully.");
        }

        // 5. Mistake markers (Ctrl+F8)
        if (!recording.mistakeTicks.isEmpty())
        {
            report.checksPassed.add("Found " + recording.mistakeTicks.size() + " Mistake marker(s) (Ctrl+F8) — nearby misclicks will be trimmed automatically.");
        }

        // 6. High-APM combat / instanced boss warning
        double durationMinutes = Math.max(0.25, recording.durationMs / 60000.0);
        double prayersPerMin = recording.prayerTransitionCount / durationMinutes;
        if (prayersPerMin > 25.0)
        {
            report.warnings.add("High prayer-switching rate (" + Math.round(prayersPerMin)
                    + "/min) detected. Script Maker is built for repeatable skilling, banking, gathering, and simple combat loops — not tick-perfect bossing.");
        }
        if (recording.ticks.size() > 10 && recording.instanceTickCount > recording.ticks.size() * 0.7)
        {
            report.warnings.add("Most of this recording took place inside a dynamic instance. Coordinates in instanced rooms change per visit; prefer overworld/static loops.");
        }
        if (recording.durationMs > 30 * 60_000L)
        {
            report.warnings.add("Recording is over 30 minutes long. For best results, record 1-3 short, clean loops (1-5 minutes).");
        }

        if (!report.blockers.isEmpty())
        {
            report.status = RecordingHealthReport.Status.BLOCKED;
            report.headline = report.blockers.get(0);
        }
        else if (!report.warnings.isEmpty())
        {
            report.status = RecordingHealthReport.Status.WARN;
            report.headline = "Usable with " + report.warnings.size() + " warning(s) — review before building.";
        }
        else
        {
            report.status = RecordingHealthReport.Status.READY;
            report.headline = "Clean default recording — ready to generate JAR.";
        }

        return report;
    }
}
