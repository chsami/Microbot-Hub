package net.runelite.client.plugins.microbot.drorecorder;


import com.google.gson.Gson;
import com.google.inject.Provides;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.events.*;
import net.runelite.client.RuneLite;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ExternalPluginsChanged;
import net.runelite.client.input.KeyManager;
import net.runelite.client.input.MouseManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.HotkeyListener;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import net.runelite.client.ui.ClientUI;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

@PluginDescriptor(
    name = PluginConstants.DRO + "Recorder",
    description = "Passive gameplay and arena recording for AI analysis",
    authors = {"droplugins"},
    version = "1.3.7",
    minClientVersion = "2.1.32",
    tags = {"dro", "recorder", "telemetry", "analytics", "arena", "microbot"},
    iconUrl = "https://chsami.github.io/Microbot-Hub/DroRecorderPlugin/assets/icon.png",
    cardUrl = "https://chsami.github.io/Microbot-Hub/DroRecorderPlugin/assets/card.png",
    enabledByDefault = PluginConstants.DEFAULT_ENABLED,
    isExternal = PluginConstants.IS_EXTERNAL
)
@Singleton
@Slf4j
public class DroRecorderPlugin extends Plugin
{
    public static final String NAME = "DRO's Recorder";
    private static final Path OUTPUT_ROOT = RuneLite.RUNELITE_DIR.toPath().resolve("dro-recorder");

    @Inject
    private Client client;

    @Inject
    private Gson gson;

    @Inject
    private DroRecorderConfig config;

    @Inject
    private DroRecorderOverlay overlay;

    @Inject
    private OverlayManager overlayManager;

    @Inject
    private KeyManager keyManager;

    @Inject
    private MouseManager mouseManager;

    @Inject
    private ClientThread clientThread;

    private volatile DroRecorderSession session;
    private volatile boolean running;
    private volatile long generation;
    @Inject private net.runelite.client.eventbus.EventBus eventBus;
    @Inject private net.runelite.client.game.WorldService worldService;
    private static final long WORLD_PING_SECONDS = 5;
    private java.util.concurrent.ScheduledExecutorService pinger;
    private DroRecorderCapture capture;
    private volatile int pingWorldId;
    private DroRecorderSession focusSession;
    private Canvas focusCanvas;
    private Window focusWindow;
    private final FocusAdapter canvasFocusListener = new FocusAdapter()
    {
        @Override
        public void focusGained(FocusEvent event) { recordFocus("canvas", true, "change", event.isTemporary()); }
        @Override
        public void focusLost(FocusEvent event) { recordFocus("canvas", false, "change", event.isTemporary()); }
    };
    private final WindowAdapter windowFocusListener = new WindowAdapter()
    {
        @Override
        public void windowGainedFocus(WindowEvent event) { recordFocus("window", true, "change", false); }
        @Override
        public void windowLostFocus(WindowEvent event) { recordFocus("window", false, "change", false); }
    };

    /** Off the client thread: the world list and the ping itself both block. */
    private void pingWorld()
    {
        try
        {
            DroRecorderSession current = session;
            int worldId = pingWorldId;
            if (current == null || worldId == 0) return;
            var worlds = worldService.getWorlds();
            var world = worlds == null ? null : worlds.findWorld(worldId);
            if (world == null) return;
            current.recordWorldPing(world.getId(), net.runelite.client.plugins.worldhopper.ping.Ping.ping(world));
        }
        catch (RuntimeException unavailable)
        {
            // A ping is evidence only; a failure never affects recording or input.
        }
    }

    private void recordFocus(String scope, boolean focused, String reason, boolean temporary)
    {
        DroRecorderSession current = session;
        if (current != null) current.recordFocus(scope, focused, reason, temporary);
    }

    // AWT owns focus. Attach on its thread, and reattach if RuneLite replaces the canvas.
    private void attachFocusListeners(Canvas canvas, DroRecorderSession expected)
    {
        SwingUtilities.invokeLater(() ->
        {
            if (session != expected || expected == null) return;
            boolean newSession = focusSession != expected;
            focusSession = expected;
            if (focusCanvas != canvas)
            {
                if (focusCanvas != null) focusCanvas.removeFocusListener(canvasFocusListener);
                focusCanvas = canvas;
                if (canvas != null)
                {
                    canvas.addFocusListener(canvasFocusListener);
                    recordFocus("canvas", canvas.isFocusOwner(), "baseline", false);
                }
            }
            else if (newSession && canvas != null)
                recordFocus("canvas", canvas.isFocusOwner(), "baseline", false);
            Window window = ClientUI.getFrame();
            if (focusWindow != window)
            {
                if (focusWindow != null) focusWindow.removeWindowFocusListener(windowFocusListener);
                focusWindow = window;
                if (window != null)
                {
                    window.addWindowFocusListener(windowFocusListener);
                    recordFocus("window", window.isFocused(), "baseline", false);
                }
            }
            else if (newSession && window != null)
                recordFocus("window", window.isFocused(), "baseline", false);
        });
    }

    private void detachFocusListeners()
    {
        SwingUtilities.invokeLater(() ->
        {
            // A rapid restart may already have reused the listeners.
            if (session != null) return;
            if (focusCanvas != null) focusCanvas.removeFocusListener(canvasFocusListener);
            if (focusWindow != null) focusWindow.removeWindowFocusListener(windowFocusListener);
            focusCanvas = null;
            focusWindow = null;
            focusSession = null;
        });
    }

    private final HotkeyListener importantHotkey = new HotkeyListener(() -> config.importantHotkey())
    {
        @Override
        public void hotkeyPressed()
        {
            annotate("IMPORTANT");
        }
    };

    private final HotkeyListener safespotHotkey = new HotkeyListener(() -> config.safespotHotkey())
    {
        @Override
        public void hotkeyPressed()
        {
            annotate("SAFESPOT");
        }
    };

    private final HotkeyListener mistakeHotkey = new HotkeyListener(() -> config.mistakeHotkey())
    {
        @Override
        public void hotkeyPressed()
        {
            annotate("MISTAKE");
        }
    };

    private final HotkeyListener pauseHotkey = new HotkeyListener(() -> config.pauseHotkey())
    {
        @Override
        public void hotkeyPressed()
        {
            clientThread.invokeLater(() ->
            {
                DroRecorderSession current = session;
                if (current != null)
                {
                    current.togglePaused();
                }
            });
        }
    };

    @Provides
    DroRecorderConfig provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(DroRecorderConfig.class);
    }

    public boolean isRecording() { return session != null; }

    /** Explicit stop: saves the current recording; the next recording starts when the plugin is turned on again. */
    public void requestStopRecording()
    {
        if (!running) return;
        long expected = generation;
        clientThread.invokeLater(() -> {
            if (!running || generation != expected) return;
            stopSession();
        });
    }

    /** The plugin records for as long as it is enabled. */
    @Override
    protected void startUp()
    {
        running = true;
        long expected = ++generation;
        keyManager.registerKeyListener(importantHotkey);
        keyManager.registerKeyListener(safespotHotkey);
        keyManager.registerKeyListener(mistakeHotkey);
        keyManager.registerKeyListener(pauseHotkey);
        clientThread.invokeLater(() -> {
            if (!running || generation != expected) return;
            stopSession();
            startSession();
        });
        pinger = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "dro-recorder-ping"); t.setDaemon(true); return t; });
        pinger.scheduleWithFixedDelay(this::pingWorld, WORLD_PING_SECONDS, WORLD_PING_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** Client thread only. External scripts never own this session. */
    private synchronized void startSession()
    {
        if (!running || session != null) return;
        try
        {
            session = new DroRecorderSession(client, gson, config);
            session.start();
            attachFocusListeners(client.getCanvas(), session);
            capture = new DroRecorderCapture(session, eventBus, mouseManager, () -> attachFocusListeners(client.getCanvas(), session));
            capture.start();
            if (config.showOverlay() && overlayManager != null && overlay != null)
            {
                overlayManager.add(overlay);
            }
            log.info("DroRecorder started: {}", session.getOutputDirectory());
        }
        catch (RuntimeException failed)
        {
            stopSession();
            log.warn("DroRecorder could not start: {}", failed.getClass().getSimpleName());
        }
    }

    private synchronized void stopSession()
    {
        if (overlayManager != null && overlay != null)
        {
            overlayManager.remove(overlay);
        }
        if (capture != null) { capture.close(); capture = null; }
        DroRecorderSession stopping = session;
        session = null;
        pingWorldId = 0;
        if (stopping != null) { log.info("DroRecorder stopping: {}", stopping.getOutputDirectory()); stopping.stop(); }
        detachFocusListeners();
    }

    @Subscribe public void onClientTick(ClientTick event)
    {
        pingWorldId = session != null && client.getGameState() == net.runelite.api.GameState.LOGGED_IN ? client.getWorld() : 0;
    }

    @Override
    protected void shutDown()
    {
        running = false; generation++;
        keyManager.unregisterKeyListener(importantHotkey);
        keyManager.unregisterKeyListener(safespotHotkey);
        keyManager.unregisterKeyListener(mistakeHotkey);
        keyManager.unregisterKeyListener(pauseHotkey);
        if (pinger != null) { pinger.shutdownNow(); pinger = null; }
        stopSession();
    }

    @Subscribe
    public void onClientShutdown(net.runelite.client.events.ClientShutdown event)
    {
        DroRecorderSession closing = session;
        shutDown();
        // Let the existing writer drain off-thread before the process exits.
        if (closing != null) event.waitFor(closing.getCompletion());
    }

    @Inject
    void registerSettingsActions(EventBus bus, PluginManager pluginManager)
    {
        if (bus == null)
        {
            return;
        }
        bus.register(new SettingsActions(
            bus,
            () -> pluginManager == null || pluginManager.getPlugins().contains(this),
            SwingUtilities::isEventDispatchThread,
            DroRecorderPlugin::openOutputFolder));
    }

    static final class SettingsActions
    {
        private final EventBus eventBus;
        private final BooleanSupplier installed;
        private final BooleanSupplier onUserThread;
        private final Runnable openAction;

        SettingsActions(EventBus eventBus, BooleanSupplier installed, BooleanSupplier onUserThread, Runnable openAction)
        {
            this.eventBus = eventBus;
            this.installed = installed;
            this.onUserThread = onUserThread;
            this.openAction = openAction;
        }

        @Subscribe
        public void onExternalPluginsChanged(ExternalPluginsChanged event)
        {
            if (!installed.getAsBoolean())
            {
                eventBus.unregister(this);
            }
        }

        @Subscribe
        public void onConfigChanged(ConfigChanged event)
        {
            if (!DroRecorderConfig.GROUP.equals(event.getGroup()) || !"openOutputFolder".equals(event.getKey()))
            {
                return;
            }
            if (!installed.getAsBoolean())
            {
                eventBus.unregister(this);
                return;
            }
            if (!isButtonClick(event, onUserThread))
            {
                return;
            }
            openAction.run();
        }
    }

    static boolean isButtonClick(ConfigChanged event, BooleanSupplier onUserThread)
    {
        if (event == null || event.getProfile() != null)
        {
            return false;
        }
        if (event.getOldValue() == null || event.getNewValue() == null)
        {
            return false;
        }
        if (event.getNewValue().equals(event.getOldValue()))
        {
            return false;
        }
        return onUserThread.getAsBoolean();
    }

    @Subscribe
    public void onConfigChanged(ConfigChanged event)
    {
        if (!DroRecorderConfig.GROUP.equals(event.getGroup()))
        {
            return;
        }

        if ("showOverlay".equals(event.getKey()))
        {
            if (config.showOverlay() && isRecording() && overlayManager != null && overlay != null)
            {
                overlayManager.add(overlay);
            }
            else if (overlayManager != null && overlay != null)
            {
                overlayManager.remove(overlay);
            }
        }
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

    public static void openOutputFolder()
    {
        Thread opener = new Thread(() ->
        {
            String os = System.getProperty("os.name", "");
            boolean opened = openFolder(
                OUTPUT_ROOT,
                os,
                DroRecorderPlugin::openWithDesktop,
                DroRecorderPlugin::runOpenCommand);
            if (!opened)
            {
                String abs = OUTPUT_ROOT.toAbsolutePath().normalize().toString();
                log.warn("Failed to open [Dro] Recorder output folder {}. Manual path: {}", OUTPUT_ROOT, abs);
                showCopyPathFallback(abs);
            }
        }, "DroRecorder-OpenFolder");
        opener.setDaemon(true);
        opener.start();
    }

    static boolean openFolder(Path folder, String osName, DesktopOpener desktopOpener, CommandRunner commandRunner)
    {
        Path normalized;
        try
        {
            Files.createDirectories(folder);
            normalized = folder.toAbsolutePath().normalize();
        }
        catch (IOException | SecurityException e)
        {
            log.warn("Failed to create [Dro] Recorder output folder {}: {}", folder, e.getMessage());
            return false;
        }

        String absolutePath = normalized.toString();
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        log.info("[Dro] Recorder opening output folder: {}", absolutePath);

        if (os.contains("mac"))
        {
            if (commandRunner.run(Arrays.asList("/usr/bin/open", absolutePath), false))
            {
                return true;
            }
            if (tryDesktopOpen(normalized, desktopOpener))
            {
                return true;
            }
            if (commandRunner.run(Arrays.asList("/usr/bin/open", "-R", absolutePath), false))
            {
                return true;
            }
            String escaped = absolutePath.replace("\\", "\\\\").replace("\"", "\\\"");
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
            if (commandRunner.run(Arrays.asList("explorer.exe", absolutePath), true))
            {
                return true;
            }
            return commandRunner.run(Arrays.asList("cmd.exe", "/c", "start", "", absolutePath), true);
        }

        if (commandRunner.run(Arrays.asList("xdg-open", absolutePath), false))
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
            log.debug("[Dro] Recorder Desktop.open failed for {}: {}", folder, e.getMessage());
            return false;
        }
    }

    private static boolean runOpenCommand(List<String> command, boolean allowDetachedWindowsLaunch)
    {
        try
        {
            ProcessBuilder processBuilder = new ProcessBuilder(command).redirectErrorStream(true);
            Process process = processBuilder.start();
            if (!process.waitFor(allowDetachedWindowsLaunch ? 2 : 3, TimeUnit.SECONDS))
            {
                if (allowDetachedWindowsLaunch)
                {
                    log.info("[Dro] Recorder launched folder command: {}", command);
                    return true;
                }
                process.destroy();
                log.warn("[Dro] Recorder output-folder command timed out: {}", command);
                return false;
            }

            int exit = process.exitValue();
            if (exit == 0 || (allowDetachedWindowsLaunch && exit == 1))
            {
                log.info("[Dro] Recorder output-folder command succeeded (exit {}): {}", exit, command);
                return true;
            }

            log.warn("[Dro] Recorder output-folder command failed with exit {}: {}", exit, command);
            return false;
        }
        catch (IOException e)
        {
            log.warn("[Dro] Recorder could not start output-folder command: {}", command, e);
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
        if (GraphicsEnvironment.isHeadless())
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
                    "[Dro] Recorder Output Folder",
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

    private void annotate(String label)
    {
        clientThread.invokeLater(() ->
        {
            DroRecorderSession current = session;
            if (current != null)
            {
                current.annotate(label);
            }
        });
    }

    boolean hasSession()
    {
        return session != null;
    }

    boolean isPaused()
    {
        return session == null || session.isPaused();
    }

    long getEventCount()
    {
        return session == null ? 0 : session.getEventCount();
    }

    long getTickCount()
    {
        return session == null ? 0 : session.getTickCount();
    }

    long getDroppedLines()
    {
        return session == null ? 0 : session.getDroppedLines();
    }

    String getRuntimeText()
    {
        if (session == null)
        {
            return "00:00:00";
        }

        Duration d = Duration.ofMillis(System.currentTimeMillis() - session.getStartedAtMs());
        long hours = d.toHours();
        long minutes = d.minusHours(hours).toMinutes();
        long seconds = d.minusHours(hours).minusMinutes(minutes).getSeconds();
        return String.format("%02d:%02d:%02d", hours, minutes, seconds);
    }
}
