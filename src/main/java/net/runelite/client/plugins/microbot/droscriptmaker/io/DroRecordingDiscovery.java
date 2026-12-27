package net.runelite.client.plugins.microbot.droscriptmaker.io;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import net.runelite.client.RuneLite;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingHealthReport;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Discovers [Dro] Recorder folders in ~/.runelite/dro-recorder/ (or a custom directory)
 * and opens recording / build folders cross-platform.
 */
public final class DroRecordingDiscovery
{
    private static final Logger log = LoggerFactory.getLogger(DroRecordingDiscovery.class);

    private DroRecordingDiscovery()
    {
    }

    public static Path defaultRecordingsRoot()
    {
        return RuneLite.RUNELITE_DIR.toPath().resolve("dro-recorder");
    }

    public static Path defaultBuildsRoot()
    {
        return RuneLite.RUNELITE_DIR.toPath().resolve("dro-script-maker").resolve("builds");
    }

    public static Path defaultSourcesRoot()
    {
        return RuneLite.RUNELITE_DIR.toPath().resolve("dro-script-maker").resolve("sources");
    }

    public static Path resolveRecordingsRoot(String customPath)
    {
        if (customPath != null && !customPath.trim().isEmpty())
        {
            return Path.of(customPath.trim());
        }
        return defaultRecordingsRoot();
    }

    public static List<RecordingSummary> scanRecordings(Path rootDir)
    {
        List<RecordingSummary> summaries = new ArrayList<>();
        if (rootDir == null || !Files.isDirectory(rootDir))
        {
            return summaries;
        }

        // Check if rootDir itself is a recording directory.
        if (isRecordingDirectory(rootDir))
        {
            RecordingSummary single = summarizeRecording(rootDir);
            if (single != null)
            {
                summaries.add(single);
            }
            return summaries;
        }

        try (Stream<Path> children = Files.list(rootDir))
        {
            List<Path> candidates = new ArrayList<>();
            children.forEach(p ->
            {
                if (Files.isDirectory(p) && isRecordingDirectory(p))
                {
                    candidates.add(p);
                }
                else if (Files.isRegularFile(p) && isRecordingFile(p))
                {
                    candidates.add(p);
                }
            });

            candidates.sort(Comparator.comparingLong(DroRecordingDiscovery::safeLastModified).reversed());
            for (Path candidate : candidates)
            {
                RecordingSummary summary = summarizeRecording(candidate);
                if (summary != null)
                {
                    summaries.add(summary);
                }
            }
        }
        catch (IOException e)
        {
            log.warn("Failed scanning recordings in {}: {}", rootDir, e.getMessage());
        }

        return summaries;
    }

    public static RecordingSummary summarizeRecording(Path recordingPath)
    {
        try
        {
            RecordingSummary summary = new RecordingSummary();
            summary.sourcePath = recordingPath;
            summary.name = recordingPath.getFileName().toString();
            summary.lastModifiedMs = safeLastModified(recordingPath);

            if (Files.isDirectory(recordingPath))
            {
                summary.eventsFile = DroRecordingReader.findFirstExisting(recordingPath, "events.jsonl.gz", "events.jsonl");
                summary.sessionFile = DroRecordingReader.findFirstExisting(recordingPath, "session.jsonl.gz", "session.jsonl");
                summary.sizeBytes = safeSize(summary.eventsFile) + safeSize(summary.sessionFile);
            }
            else
            {
                summary.eventsFile = recordingPath;
                summary.sizeBytes = safeSize(recordingPath);
            }

            summary.compressed = (summary.eventsFile != null && summary.eventsFile.toString().endsWith(".gz"))
                    || (summary.sessionFile != null && summary.sessionFile.toString().endsWith(".gz"));

            // Fast lightweight preview: parse events file (typically tiny) for click/skill/duration preview.
            Path previewTarget = summary.eventsFile != null ? summary.eventsFile : summary.sessionFile;
            if (previewTarget != null)
            {
                ParsedRecording preview = DroRecordingReader.read(recordingPath);
                RecordingHealthReport report = RecordingHealthValidator.validate(preview);
                summary.finalizedCleanly = preview.hasSessionStop && !preview.truncatedStream;
                summary.durationMs = preview.durationMs;
                summary.menuClickCount = preview.menuClickCount;
                summary.tickCount = preview.ticks.size();
                summary.mistakeMarkerCount = preview.mistakeTicks.size();
                summary.skillsDetected = new ArrayList<>(preview.skillXpGain.keySet());
                summary.healthStatus = report.status.name();
                summary.healthHeadline = report.headline;
            }
            return summary;
        }
        catch (IOException e)
        {
            log.debug("Could not summarize recording {}: {}", recordingPath, e.getMessage());
            return null;
        }
    }

    public static boolean isRecordingDirectory(Path dir)
    {
        return DroRecordingReader.findFirstExisting(dir, "events.jsonl.gz", "events.jsonl", "session.jsonl.gz", "session.jsonl") != null;
    }

    public static boolean isRecordingFile(Path file)
    {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".jsonl") || name.endsWith(".jsonl.gz");
    }

    public static void openFolderAsync(Path folder)
    {
        Thread opener = new Thread(() ->
        {
            try
            {
                Files.createDirectories(folder);
                String abs = folder.toAbsolutePath().toString();
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

                if (os.contains("mac"))
                {
                    if (runOpen(new ProcessBuilder("/usr/bin/open", abs)))
                    {
                        return;
                    }
                }
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN))
                {
                    Desktop.getDesktop().open(folder.toFile());
                    return;
                }
                if (os.contains("win"))
                {
                    runOpen(new ProcessBuilder("explorer.exe", abs));
                }
                else
                {
                    runOpen(new ProcessBuilder("xdg-open", abs));
                }
            }
            catch (IOException | SecurityException e)
            {
                log.warn("Could not open folder {}: {}", folder, e.getMessage());
            }
        }, "DroScriptMaker-OpenFolder");
        opener.setDaemon(true);
        opener.start();
    }

    private static boolean runOpen(ProcessBuilder pb)
    {
        try
        {
            Process process = pb.redirectErrorStream(true).start();
            return process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() == 0;
        }
        catch (IOException e)
        {
            return false;
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static long safeLastModified(Path path)
    {
        try
        {
            return Files.getLastModifiedTime(path).toMillis();
        }
        catch (IOException e)
        {
            return 0L;
        }
    }

    private static long safeSize(Path path)
    {
        if (path == null)
        {
            return 0L;
        }
        try
        {
            return Files.size(path);
        }
        catch (IOException e)
        {
            return 0L;
        }
    }
}
