package net.runelite.client.plugins.microbot.droscriptmaker.io;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import net.runelite.client.RuneLite;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingHealthReport;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingSummary;
import net.runelite.client.ui.ClientUI;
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

    /**
     * Normalizes a user-picked recording file inside a [Dro] Recorder session directory
     * (events.jsonl(.gz) or session.jsonl(.gz)) to its parent session folder so both
     * streams stay paired and the session folder name is preserved.
     */
    public static Path normalizeSelectedRecordingPath(Path picked)
    {
        if (picked == null)
        {
            return null;
        }
        Path normalized = picked.toAbsolutePath().normalize();
        if (Files.isRegularFile(normalized))
        {
            String fileName = normalized.getFileName().toString().toLowerCase(Locale.ROOT);
            if ("events.jsonl".equals(fileName) || "events.jsonl.gz".equals(fileName)
                    || "session.jsonl".equals(fileName) || "session.jsonl.gz".equals(fileName))
            {
                Path parent = normalized.getParent();
                if (parent != null && isRecordingDirectory(parent))
                {
                    return parent;
                }
            }
        }
        return normalized;
    }

    /**
     * Formats a picked recording path cleanly for the narrow Microbot settings sidebar:
     * returns the short relative name (e.g. "20261228-183215-906") when inside recordingsRoot,
     * falling back to the full normalized path only for external locations.
     */
    public static String toDisplayReference(Path recordingPath, Path recordingsRoot)
    {
        Path normalized = normalizeSelectedRecordingPath(recordingPath);
        if (normalized == null)
        {
            return "";
        }
        if (recordingsRoot != null)
        {
            Path rootNorm = recordingsRoot.toAbsolutePath().normalize();
            if (normalized.startsWith(rootNorm) && !normalized.equals(rootNorm))
            {
                return rootNorm.relativize(normalized).toString().replace('\\', '/');
            }
        }
        return normalized.toString();
    }

    /**
     * Extracts a short readable label (folder or filename) from either a relative or absolute stored path.
     */
    public static String shortDisplayLabel(String storedRef)
    {
        if (storedRef == null || storedRef.trim().isEmpty())
        {
            return "";
        }
        String trimmed = storedRef.trim().replace('\\', '/');
        while (trimmed.endsWith("/") && trimmed.length() > 1)
        {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        int slash = trimmed.lastIndexOf('/');
        return slash >= 0 && slash + 1 < trimmed.length() ? trimmed.substring(slash + 1) : trimmed;
    }

    @FunctionalInterface
    interface DesktopOpener
    {
        void open(Path folder) throws IOException;
    }

    @FunctionalInterface
    interface CommandRunner
    {
        boolean run(List<String> command, boolean allowDetachedWindowsLaunch);
    }

    public static void openFolderAsync(Path folder)
    {
        openFolderAsync(folder, null);
    }

    public static void openFolderAsync(Path folder, Consumer<String> onFailure)
    {
        Thread opener = new Thread(() ->
        {
            String os = System.getProperty("os.name", "");
            boolean opened = openFolder(
                    folder,
                    os,
                    DroRecordingDiscovery::openWithDesktop,
                    DroRecordingDiscovery::runOpen);
            if (!opened)
            {
                String abs = folder == null ? "" : folder.toAbsolutePath().normalize().toString();
                log.warn("Could not open folder {}. Manual path: {}", folder, abs);
                if (onFailure != null)
                {
                    onFailure.accept("OS file manager could not be launched");
                }
                showCopyPathFallback(abs);
            }
        }, "DroScriptMaker-OpenFolder");
        opener.setDaemon(true);
        opener.start();
    }

    static boolean openFolder(Path folder, String osName, DesktopOpener desktopOpener, CommandRunner commandRunner)
    {
        if (folder == null)
        {
            return false;
        }
        Path normalized;
        try
        {
            Files.createDirectories(folder);
            normalized = folder.toAbsolutePath().normalize();
        }
        catch (IOException | SecurityException e)
        {
            log.warn("Could not create folder {}: {}", folder, e.getMessage());
            return false;
        }

        String abs = normalized.toString();
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);

        if (os.contains("mac"))
        {
            if (commandRunner.run(Arrays.asList("/usr/bin/open", abs), false))
            {
                return true;
            }
            if (tryDesktopOpen(normalized, desktopOpener))
            {
                return true;
            }
            if (commandRunner.run(Arrays.asList("/usr/bin/open", "-R", abs), false))
            {
                return true;
            }
            String escaped = abs.replace("\\", "\\\\").replace("\"", "\\\"");
            return commandRunner.run(Arrays.asList(
                    "/usr/bin/osascript",
                    "-e", "tell application \"Finder\" to open POSIX file \"" + escaped + "\"",
                    "-e", "tell application \"Finder\" to activate"), false);
        }

        if (os.contains("win"))
        {
            if (tryDesktopOpen(normalized, desktopOpener))
            {
                return true;
            }
            if (commandRunner.run(Arrays.asList("explorer.exe", abs), true))
            {
                return true;
            }
            return commandRunner.run(Arrays.asList("cmd.exe", "/c", "start", "", abs), true);
        }

        if (commandRunner.run(Arrays.asList("xdg-open", abs), false))
        {
            return true;
        }
        return tryDesktopOpen(normalized, desktopOpener);
    }

    private static void openWithDesktop(Path folder) throws IOException
    {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN))
        {
            throw new IOException("Desktop.Action.OPEN is not supported");
        }
        Desktop.getDesktop().open(folder.toFile());
    }

    private static boolean tryDesktopOpen(Path folder, DesktopOpener opener)
    {
        try
        {
            opener.open(folder);
            return true;
        }
        catch (Throwable e)
        {
            log.debug("Desktop.open failed for {}: {}", folder, e.getMessage());
            return false;
        }
    }

    private static boolean runOpen(List<String> command, boolean allowDetachedWindowsLaunch)
    {
        try
        {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(allowDetachedWindowsLaunch ? 2 : 3, TimeUnit.SECONDS))
            {
                if (allowDetachedWindowsLaunch)
                {
                    return true;
                }
                process.destroy();
                return false;
            }
            int exit = process.exitValue();
            return exit == 0 || (allowDetachedWindowsLaunch && exit == 1);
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

    private static void showCopyPathFallback(String absolutePath)
    {
        if (absolutePath == null || absolutePath.isEmpty() || GraphicsEnvironment.isHeadless())
        {
            return;
        }
        SwingUtilities.invokeLater(() ->
        {
            try
            {
                int choice = JOptionPane.showConfirmDialog(
                        ClientUI.getFrame(),
                        "Could not open the folder automatically.\nPath: " + absolutePath + "\n\nCopy path to clipboard?",
                        "[Dro] Script Maker Folder",
                        JOptionPane.OK_CANCEL_OPTION,
                        JOptionPane.INFORMATION_MESSAGE);
                if (choice == JOptionPane.OK_OPTION)
                {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(absolutePath), null);
                }
            }
            catch (Throwable ignored)
            {
            }
        });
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
