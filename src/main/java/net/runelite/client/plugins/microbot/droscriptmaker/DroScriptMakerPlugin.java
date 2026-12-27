package net.runelite.client.plugins.microbot.droscriptmaker;

import com.google.inject.Provides;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.RecordingAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.AsmPluginJarBuilder;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.SettingsBlueprintAssembler;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingDiscovery;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingReader;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.model.AnalysisResult;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingRole;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingSummary;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedWalkerCoordinator;
import net.runelite.client.plugins.microbot.externalplugins.LivePluginManager;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Pure native Settings-driven controller for [Dro] Script Maker.
 * Zero pop-out windows, zero custom sidebars, zero overlay — supports both single recordings
 * and stacked/ordered multi-recording State Machine builds right inside Microbot Settings.
 */
@PluginDescriptor(
    name = PluginConstants.DRO + "Script Maker",
    description = "Turn [Dro] Recorder gameplay loops into standalone sideloadable Microbot plugin JARs.",
    authors = {"droplugins"},
    version = DroScriptMakerPlugin.VERSION,
    minClientVersion = "2.6.80",
    tags = {"dro", "script", "maker", "recorder", "generator", "jar", "microbot"},
    iconUrl = "https://chsami.github.io/Microbot-Hub/DroScriptMakerPlugin/assets/icon.png",
    cardUrl = "https://chsami.github.io/Microbot-Hub/DroScriptMakerPlugin/assets/card.png",
    enabledByDefault = PluginConstants.DEFAULT_ENABLED,
    isExternal = PluginConstants.IS_EXTERNAL
)
public class DroScriptMakerPlugin extends Plugin
{
    public static final String VERSION = "1.0.0";
    private static final Logger log = LoggerFactory.getLogger(DroScriptMakerPlugin.class);

    @Inject
    private DroScriptMakerConfig config;

    @Inject
    private ConfigManager configManager;

    @Inject
    private PluginManager pluginManager;

    @Inject
    @Nullable
    private LivePluginManager livePluginManager;

    private ExecutorService worker;
    private final AtomicBoolean busy = new AtomicBoolean(false);

    @Provides
    DroScriptMakerConfig provideConfig(ConfigManager cm)
    {
        return cm.getConfig(DroScriptMakerConfig.class);
    }

    @Override
    protected void startUp()
    {
        worker = Executors.newSingleThreadExecutor(r ->
        {
            Thread t = new Thread(r, "DroScriptMaker-Worker");
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    protected void shutDown()
    {
        ExecutorService exec = worker;
        worker = null;
        if (exec != null)
        {
            exec.shutdownNow();
        }
    }

    @Subscribe
    public void onConfigChanged(ConfigChanged event)
    {
        if (!DroScriptMakerConfig.GROUP.equals(event.getGroup()))
        {
            return;
        }
        if (event.getNewValue() == null || event.getNewValue().equals(event.getOldValue()))
        {
            return;
        }

        switch (event.getKey())
        {
            case "selectRecording":
                chooseSingleRecordingFromFolder();
                break;
            case "useLatestRecording":
                loadLatestRecordingAsync();
                break;
            case "openRecordingsFolder":
                openRecordingsFolder();
                break;
            case "addStackedRecording":
                addRecordingToStackFromFolder();
                break;
            case "moveStackSlotUp":
                swapStackSlots(config.reorderSlot(), config.reorderSlot() - 1);
                break;
            case "moveStackSlotDown":
                swapStackSlots(config.reorderSlot(), config.reorderSlot() + 1);
                break;
            case "clearRecordingStack":
                clearRecordingStack();
                break;
            case "buildAndSideload":
                buildFromSettingsAsync(true);
                break;
            case "buildJarOnly":
                buildFromSettingsAsync(false);
                break;
            case "openBuildsFolder":
                openBuildsFolder();
                break;
            case "exportJavaSource":
                exportJavaSourceAsync();
                break;
            default:
                break;
        }
    }

    public Path getRecordingsFolder()
    {
        return DroRecordingDiscovery.resolveRecordingsRoot(config.customRecordingsFolder());
    }

    public Path getBuildsFolder()
    {
        return DroRecordingDiscovery.defaultBuildsRoot();
    }

    public Path getSourcesFolder()
    {
        return DroRecordingDiscovery.defaultSourcesRoot();
    }

    public void openRecordingsFolder()
    {
        DroRecordingDiscovery.openFolderAsync(getRecordingsFolder());
    }

    public void openBuildsFolder()
    {
        DroRecordingDiscovery.openFolderAsync(getBuildsFolder());
    }

    private void chooseSingleRecordingFromFolder()
    {
        chooseFileInRecordingsFolder("Select a [Dro] Recorder folder or .jsonl(.gz) file", picked ->
        {
            setConfigValue("useStackedRecordings", false);
            setConfigValue("selectedRecording", picked.toAbsolutePath().toString());
            inspectCurrentSelectionAsync();
        });
    }

    private void addRecordingToStackFromFolder()
    {
        int nextEmpty = findNextEmptyStackSlot();
        if (nextEmpty < 0)
        {
            setStatus("All 5 stack slots are full — clear or replace a slot first.");
            return;
        }
        chooseFileInRecordingsFolder("Add Recording #" + nextEmpty + " to Stack", picked ->
        {
            setConfigValue("stackRecording" + nextEmpty, picked.toAbsolutePath().toString());
            setConfigValue("useStackedRecordings", true);
            inspectCurrentSelectionAsync();
        });
    }

    private void swapStackSlots(int slotA, int slotB)
    {
        if (slotA < 1 || slotA > 5 || slotB < 1 || slotB > 5 || slotA == slotB)
        {
            return;
        }
        String pathA = getStackPath(slotA);
        String pathB = getStackPath(slotB);
        RecordingRole roleA = getStackRole(slotA);
        RecordingRole roleB = getStackRole(slotB);

        setConfigValue("stackRecording" + slotA, pathB);
        setConfigValue("stackRole" + slotA, roleB);
        setConfigValue("stackRecording" + slotB, pathA);
        setConfigValue("stackRole" + slotB, roleA);
        setConfigValue("reorderSlot", slotB);
        setStatus("Moved recording from slot #" + slotA + " to #" + slotB);
    }

    private void clearRecordingStack()
    {
        for (int i = 1; i <= 5; i++)
        {
            setConfigValue("stackRecording" + i, "");
            setConfigValue("stackRole" + i, RecordingRole.AUTO);
        }
        setConfigValue("useStackedRecordings", false);
        setStatus("Cleared stacked recordings.");
    }

    private void chooseFileInRecordingsFolder(String title, java.util.function.Consumer<Path> onPicked)
    {
        Path root = getRecordingsFolder();
        SwingUtilities.invokeLater(() ->
        {
            try
            {
                Files.createDirectories(root);
            }
            catch (IOException ignored)
            {
            }
            JFileChooser chooser = new JFileChooser(root.toFile());
            chooser.setDialogTitle(title);
            chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null)
            {
                onPicked.accept(chooser.getSelectedFile().toPath());
            }
        });
    }

    private void loadLatestRecordingAsync()
    {
        if (!busy.compareAndSet(false, true)) return;
        setStatus("Scanning ~/.runelite/dro-recorder/ for latest recording...");
        submitWorker(() ->
        {
            try
            {
                Path latest = findLatestRecordingPath();
                if (latest == null)
                {
                    setStatus("No recordings found in " + getRecordingsFolder().getFileName() + " — record a loop first.");
                    return;
                }
                setConfigValue("useStackedRecordings", false);
                setConfigValue("selectedRecording", latest.toAbsolutePath().toString());
                analyzeAndPopulate(List.of(new PathWithRole(latest, RecordingRole.AUTO)));
            }
            catch (Exception ex)
            {
                failStatus("Could not read latest recording: " + rootMessage(ex));
            }
            finally
            {
                busy.set(false);
            }
        });
    }

    private void inspectCurrentSelectionAsync()
    {
        if (!busy.compareAndSet(false, true)) return;
        setStatus("Analyzing recording(s)...");
        submitWorker(() ->
        {
            try
            {
                List<PathWithRole> targets = resolveActiveRecordingInputs();
                if (targets.isEmpty())
                {
                    setStatus("No recording selected or found.");
                    return;
                }
                analyzeAndPopulate(targets);
            }
            catch (Exception ex)
            {
                failStatus("Import failed: " + rootMessage(ex));
            }
            finally
            {
                busy.set(false);
            }
        });
    }

    private AnalysisResult readAndAnalyze(List<PathWithRole> inputs) throws IOException
    {
        List<RecordingAnalyzer.StackedInput> parsedInputs = new ArrayList<>();
        for (PathWithRole pwr : inputs)
        {
            ParsedRecording parsed = DroRecordingReader.read(pwr.path);
            parsedInputs.add(new RecordingAnalyzer.StackedInput(parsed, pwr.role));
        }
        return RecordingAnalyzer.analyzeStacked(
                parsedInputs,
                config.autoDetectLoops(),
                config.filterMistakeMarkers(),
                config.defaultAuthor(),
                OverlayStyle.DRO_BRASS);
    }

    private void analyzeAndPopulate(List<PathWithRole> inputs) throws IOException
    {
        AnalysisResult res = readAndAnalyze(inputs);
        ScriptBlueprint bp = res.blueprint;

        setConfigValue("scriptName", bp.pluginName);
        setConfigValue("enableAutoEat", bp.defaults.enableAutoEat);
        if (bp.defaults.foodName != null && !bp.defaults.foodName.isEmpty())
        {
            setConfigValue("foodName", bp.defaults.foodName);
        }
        setConfigValue("lootItemNames", bp.defaults.lootItemNames == null ? "" : bp.defaults.lootItemNames);
        setConfigValue("enableAutoPotions", bp.defaults.enableAutoPotions);
        setConfigValue("enableAutoPrayer", bp.defaults.enableAutoPrayer);

        BankLocation detectedBank = GeneratedWalkerCoordinator.parseBankLocation(bp.detectedBankLocation);
        if (detectedBank != null)
        {
            setConfigValue("useNearestBank", false);
            setConfigValue("bankLocation", detectedBank);
        }
        else
        {
            setConfigValue("useNearestBank", true);
        }

        String summary = res.loopSummary
                + (detectedBank != null ? " · Bank: " + detectedBank.name() : "")
                + " — click Build & Sideload JAR";
        setStatus(summary);
        logNotice("[Dro] Script Maker: " + summary);
    }

    private void buildFromSettingsAsync(boolean sideload)
    {
        if (!busy.compareAndSet(false, true)) return;
        if (isDroRecorderRunning())
        {
            setStatus("Turn OFF [Dro] Recorder first so your recording finishes saving.");
            logNotice("[Dro] Script Maker: Disable [Dro] Recorder first so the recording finishes saving.");
            busy.set(false);
            return;
        }

        setStatus(sideload ? "Compiling State Machine & sideloading JAR..." : "Compiling standalone State Machine JAR...");
        submitWorker(() ->
        {
            try
            {
                List<PathWithRole> targets = resolveActiveRecordingInputs();
                if (targets.isEmpty())
                {
                    failStatus("No recording found in " + getRecordingsFolder() + " — record a loop first.");
                    return;
                }

                AnalysisResult res = readAndAnalyze(targets);
                ScriptBlueprint bp = SettingsBlueprintAssembler.apply(res.blueprint, captureUserOptions());
                if (bp.enabledStepCount() == 0)
                {
                    failStatus("Recording had 0 actionable steps — keep [Dro] Recorder on default settings.");
                    return;
                }

                Path buildsDir = getBuildsFolder();
                Files.createDirectories(buildsDir);
                Path jarPath = AsmPluginJarBuilder.resolveNonOverwritingJarPath(buildsDir, bp, false);
                AsmPluginJarBuilder.BuildOutput out = AsmPluginJarBuilder.buildJar(bp, jarPath, true);

                if (!sideload)
                {
                    String msg = "Built " + out.jarPath.getFileName() + " (" + bp.stateMachine.archetype.getLabel() + ")";
                    setStatus(msg);
                    logNotice("[Dro] Script Maker: " + msg + " -> " + out.jarPath);
                    return;
                }

                if (livePluginManager == null)
                {
                    String msg = "Built " + out.jarPath.getFileName() + " (add via Local Plugins -> Add JAR)";
                    setStatus(msg);
                    logNotice("[Dro] Script Maker: " + msg);
                    return;
                }

                if (isHubPluginId(out.pluginId))
                {
                    failStatus("Refused to overwrite Hub plugin '" + out.pluginId + "'. Change Script name.");
                    return;
                }

                CompletableFuture<LivePluginManager.OperationResult> fut = livePluginManager.install(out.jarPath, out.pluginId);
                LivePluginManager.OperationResult installRes = fut.join();
                if (installRes != null && installRes.isSuccess())
                {
                    String msg = "Sideloaded \"" + bp.fullDisplayName() + "\" (" + bp.stateMachine.archetype.getLabel() + ") — enable in Plugins!";
                    setStatus(msg);
                    logNotice("[Dro] Script Maker: " + msg);
                }
                else
                {
                    String detail = installRes == null ? "Unknown sideload result" : installRes.getMessage();
                    String msg = "Built " + out.jarPath.getFileName() + " (sideload: " + detail + ")";
                    setStatus(msg);
                    logNotice("[Dro] Script Maker: " + msg);
                }
            }
            catch (Exception ex)
            {
                failStatus("Build failed: " + rootMessage(ex));
            }
            finally
            {
                busy.set(false);
            }
        });
    }

    private void exportJavaSourceAsync()
    {
        if (!busy.compareAndSet(false, true)) return;
        setStatus("Exporting State Machine Java source...");
        submitWorker(() ->
        {
            try
            {
                List<PathWithRole> targets = resolveActiveRecordingInputs();
                if (targets.isEmpty())
                {
                    failStatus("No recording found to export.");
                    return;
                }
                AnalysisResult res = readAndAnalyze(targets);
                ScriptBlueprint bp = SettingsBlueprintAssembler.apply(res.blueprint, captureUserOptions());
                Path dir = AsmPluginJarBuilder.exportJavaSources(bp, getSourcesFolder());
                String msg = "Exported Java source to " + dir.getFileName();
                setStatus(msg);
                DroRecordingDiscovery.openFolderAsync(dir);
            }
            catch (Exception ex)
            {
                failStatus("Source export failed: " + rootMessage(ex));
            }
            finally
            {
                busy.set(false);
            }
        });
    }

    private List<PathWithRole> resolveActiveRecordingInputs()
    {
        List<PathWithRole> list = new ArrayList<>();
        if (config.useStackedRecordings())
        {
            for (int i = 1; i <= 5; i++)
            {
                Path p = resolveExistingPath(getStackPath(i));
                if (p != null)
                {
                    list.add(new PathWithRole(p, getStackRole(i)));
                }
            }
            if (!list.isEmpty())
            {
                return list;
            }
        }
        Path single = resolveExistingPath(config.selectedRecording());
        if (single == null)
        {
            single = findLatestRecordingPath();
        }
        if (single != null)
        {
            list.add(new PathWithRole(single, RecordingRole.AUTO));
        }
        return list;
    }

    private Path resolveExistingPath(String raw)
    {
        if (raw == null || raw.trim().isEmpty()) return null;
        Path direct = Path.of(raw.trim());
        if (Files.exists(direct)) return direct;
        Path underRoot = getRecordingsFolder().resolve(raw.trim());
        return Files.exists(underRoot) ? underRoot : null;
    }

    private int findNextEmptyStackSlot()
    {
        for (int i = 1; i <= 5; i++)
        {
            String v = getStackPath(i);
            if (v == null || v.trim().isEmpty()) return i;
        }
        return -1;
    }

    private String getStackPath(int slot)
    {
        switch (slot)
        {
            case 1: return config.stackRecording1();
            case 2: return config.stackRecording2();
            case 3: return config.stackRecording3();
            case 4: return config.stackRecording4();
            case 5: return config.stackRecording5();
            default: return "";
        }
    }

    private RecordingRole getStackRole(int slot)
    {
        switch (slot)
        {
            case 1: return config.stackRole1();
            case 2: return config.stackRole2();
            case 3: return config.stackRole3();
            case 4: return config.stackRole4();
            case 5: return config.stackRole5();
            default: return RecordingRole.AUTO;
        }
    }

    private SettingsBlueprintAssembler.UserOptions captureUserOptions()
    {
        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        opt.scriptName = config.scriptName();
        opt.author = config.defaultAuthor();
        opt.useInventorySetup = config.useInventorySetup();
        InventorySetup chosenSetup = config.inventorySetup();
        opt.inventorySetupName = chosenSetup == null || chosenSetup.getName() == null ? "" : chosenSetup.getName().trim();
        opt.useNearestBank = config.useNearestBank();
        opt.bankLocation = config.bankLocation();
        opt.useEfficientWalker = config.useEfficientWalker();
        opt.humanLikeBehavior = config.humanLikeBehavior();
        opt.enableAutoEat = config.enableAutoEat();
        opt.foodName = config.foodName();
        opt.eatAtHpPercent = config.eatAtHpPercent();
        opt.lootItemNames = config.lootItemNames();
        opt.minLootGeValue = config.minLootGeValue();
        opt.autoBankWhenFull = config.autoBankWhenFull();
        opt.enableAutoPotions = config.enableAutoPotions();
        opt.enableAutoPrayer = config.enableAutoPrayer();
        opt.loopLimit = config.loopLimit();
        return opt;
    }

    private Path findLatestRecordingPath()
    {
        List<RecordingSummary> found = DroRecordingDiscovery.scanRecordings(getRecordingsFolder());
        return found.isEmpty() ? null : found.get(0).sourcePath;
    }

    private boolean isDroRecorderRunning()
    {
        if (pluginManager == null) return false;
        for (Plugin p : pluginManager.getPlugins())
        {
            if ("DroRecorderPlugin".equals(p.getClass().getSimpleName()))
            {
                return pluginManager.isPluginEnabled(p);
            }
        }
        return false;
    }

    private boolean isHubPluginId(String pluginId)
    {
        if (livePluginManager == null || pluginId == null) return false;
        for (LivePluginManager.PluginEntry entry : livePluginManager.getInstalledPlugins())
        {
            if (pluginId.equals(entry.getId()) && entry.getHubId() != null) return true;
        }
        return false;
    }

    private void submitWorker(Runnable task)
    {
        ExecutorService exec = worker;
        if (exec == null || exec.isShutdown())
        {
            busy.set(false);
            return;
        }
        exec.submit(task);
    }

    private void setStatus(String message) { setConfigValue("buildStatus", message); }

    private void failStatus(String message)
    {
        log.warn("[Dro] Script Maker: {}", message);
        setStatus(message);
        logNotice("[Dro] Script Maker: " + message);
    }

    private void setConfigValue(String key, Object value)
    {
        if (configManager != null && value != null)
        {
            configManager.setConfiguration(DroScriptMakerConfig.GROUP, key, value);
        }
    }

    private static void logNotice(String msg)
    {
        try { Microbot.log(msg); } catch (Throwable ignored) {}
    }

    private static String rootMessage(Throwable t)
    {
        Throwable cur = t;
        while (cur.getCause() != null) cur = cur.getCause();
        return cur.getMessage() == null ? cur.getClass().getSimpleName() : cur.getMessage();
    }

    private static final class PathWithRole
    {
        final Path path;
        final RecordingRole role;

        PathWithRole(Path path, RecordingRole role)
        {
            this.path = path;
            this.role = role;
        }
    }
}
