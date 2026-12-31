package net.runelite.client.plugins.microbot.droscriptmaker;

import com.google.inject.Provides;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.swing.JFileChooser;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import net.runelite.client.config.ConfigDescriptor;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ExternalPluginsChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.RecordingAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.UserInstructionAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.AsmPluginJarBuilder;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.SettingsBlueprintAssembler;
import net.runelite.client.plugins.microbot.droscriptmaker.catalog.LocationCatalog;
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
import net.runelite.client.ui.ClientUI;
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
    public static final String VERSION = "1.0.2";
    private static final Logger log = LoggerFactory.getLogger(DroScriptMakerPlugin.class);
    private static final String MICROBOT_CONFIG_PANEL_CLASS = "net.runelite.client.plugins.microbot.ui.MicrobotConfigPanel";
    private static final String RUNELITE_CONFIG_PANEL_CLASS = "net.runelite.client.plugins.config.ConfigPanel";

    @Inject
    private DroScriptMakerConfig config;

    @Inject
    private ConfigManager configManager;

    @Inject
    private PluginManager pluginManager;

    @Inject
    @Nullable
    private LivePluginManager livePluginManager;

    private final Object workerLock = new Object();
    private ExecutorService worker;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final AtomicBoolean refreshPending = new AtomicBoolean(false);
    private volatile String lastLoadedSignature = "";

    @Provides
    DroScriptMakerConfig provideConfig(ConfigManager cm)
    {
        return cm.getConfig(DroScriptMakerConfig.class);
    }

    @Inject
    void registerSettingsActions(EventBus bus, PluginManager pm)
    {
        if (bus == null)
        {
            return;
        }
        bus.register(new SettingsActions(
                bus,
                () -> pm == null || pm.getPlugins().contains(this),
                SwingUtilities::isEventDispatchThread,
                this::handleButtonAction,
                this::shutdownWorker));
    }

    @Override
    protected void startUp()
    {
        // Settings actions remain live whether the plugin is toggled ON or OFF.
    }

    @Override
    protected void shutDown()
    {
        // Keep the daemon worker available while installed so settings buttons continue to work
        // when the plugin is toggled OFF. shutdownWorker() runs if the plugin is unloaded/reloaded.
    }

    static final class SettingsActions
    {
        private final EventBus eventBus;
        private final BooleanSupplier installed;
        private final BooleanSupplier onUserThread;
        private final Consumer<String> buttonHandler;
        private final Runnable onUninstalled;

        SettingsActions(
                EventBus eventBus,
                BooleanSupplier installed,
                BooleanSupplier onUserThread,
                Consumer<String> buttonHandler,
                Runnable onUninstalled)
        {
            this.eventBus = eventBus;
            this.installed = installed;
            this.onUserThread = onUserThread;
            this.buttonHandler = buttonHandler;
            this.onUninstalled = onUninstalled;
        }

        @Subscribe
        public void onExternalPluginsChanged(ExternalPluginsChanged event)
        {
            if (!installed.getAsBoolean())
            {
                eventBus.unregister(this);
                onUninstalled.run();
            }
        }

        @Subscribe
        public void onConfigChanged(ConfigChanged event)
        {
            if (!DroScriptMakerConfig.GROUP.equals(event.getGroup()))
            {
                return;
            }
            if (!installed.getAsBoolean())
            {
                eventBus.unregister(this);
                onUninstalled.run();
                return;
            }
            if (!isButtonClick(event, onUserThread))
            {
                return;
            }
            buttonHandler.accept(event.getKey());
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

    void handleButtonAction(String key)
    {
        if (key == null)
        {
            return;
        }
        switch (key)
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
            case "previewPlan":
                previewPlanAsync();
                break;
            case "addStackedRecording":
                addRecordingToStackFromFolder();
                break;
            case "removeLastStackedRecording":
                removeLastStackedRecording();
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
            case "stackRole1":
            case "stackRole2":
            case "stackRole3":
            case "stackRole4":
            case "stackRole5":
                updateStackOverview();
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
        Path folder = getRecordingsFolder();
        DroRecordingDiscovery.openFolderAsync(
                folder,
                err -> failStatus("Could not open recordings folder (" + folder.toAbsolutePath().normalize() + "): " + err));
    }

    public void openBuildsFolder()
    {
        Path folder = getBuildsFolder();
        DroRecordingDiscovery.openFolderAsync(
                folder,
                err -> failStatus("Could not open builds folder (" + folder.toAbsolutePath().normalize() + "): " + err));
    }

    private void chooseSingleRecordingFromFolder()
    {
        chooseFileInRecordingsFolder("Select a [Dro] Recorder folder or .jsonl(.gz) file", picked ->
        {
            String displayRef = DroRecordingDiscovery.toDisplayReference(picked, getRecordingsFolder());
            setConfigValue("useStackedRecordings", false);
            setConfigValue("selectedRecording", displayRef);
            inspectCurrentSelectionAsync();
        });
    }

    private void addRecordingToStackFromFolder()
    {
        // If Clip 1 is empty and user already has a single Recording selected, preserve it as Clip 1!
        int nextEmpty = findNextEmptyStackSlot();
        if (nextEmpty == 1 && config.selectedRecording() != null && !config.selectedRecording().trim().isEmpty())
        {
            Path existing = resolveExistingPath(config.selectedRecording());
            if (existing != null)
            {
                String firstRef = DroRecordingDiscovery.toDisplayReference(existing, getRecordingsFolder());
                setConfigValue("stackRecording1", firstRef);
                setConfigValue("stackRole1", RecordingRole.AUTO);
                nextEmpty = 2;
            }
        }
        if (nextEmpty < 0)
        {
            setStatus("All 5 clip slots are full — remove or clear clips first.");
            return;
        }
        final int targetSlot = nextEmpty;
        chooseFileInRecordingsFolder("Add Clip #" + targetSlot + " to Multi-Recording Order", picked ->
        {
            String displayRef = DroRecordingDiscovery.toDisplayReference(picked, getRecordingsFolder());
            setConfigValue("stackRecording" + targetSlot, displayRef);
            setConfigValue("useStackedRecordings", true);
            updateStackOverview();
            inspectCurrentSelectionAsync();
        });
    }

    private void removeLastStackedRecording()
    {
        int lastFilled = -1;
        for (int i = 5; i >= 1; i--)
        {
            String v = getStackPath(i);
            if (v != null && !v.trim().isEmpty())
            {
                lastFilled = i;
                break;
            }
        }
        if (lastFilled < 0)
        {
            setStatus("No stacked clips to remove.");
            return;
        }
        setConfigValue("stackRecording" + lastFilled, "");
        setConfigValue("stackRole" + lastFilled, RecordingRole.AUTO);
        if (lastFilled == 1)
        {
            setConfigValue("useStackedRecordings", false);
        }
        updateStackOverview();
        setStatus("Removed Clip #" + lastFilled + ".");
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
        updateStackOverview();
        setStatus("Moved Clip #" + slotA + " -> #" + slotB);
    }

    private void clearRecordingStack()
    {
        for (int i = 1; i <= 5; i++)
        {
            setConfigValue("stackRecording" + i, "");
            setConfigValue("stackRole" + i, RecordingRole.AUTO);
        }
        setConfigValue("useStackedRecordings", false);
        updateStackOverview();
        setStatus("Cleared all stacked clips.");
    }

    private void updateStackOverview()
    {
        List<String> labels = new ArrayList<>();
        List<RecordingRole> roles = new ArrayList<>();
        for (int i = 1; i <= 5; i++)
        {
            String v = getStackPath(i);
            if (v != null && !v.trim().isEmpty())
            {
                labels.add(DroRecordingDiscovery.shortDisplayLabel(v));
                roles.add(getStackRole(i));
            }
        }
        setConfigValue("stackOverview", formatStackOverview(labels, roles));
    }

    static String formatStackOverview(List<String> shortLabels, List<RecordingRole> roles)
    {
        if (shortLabels == null || shortLabels.isEmpty())
        {
            return "No stacked clips — click Add Clip to combine recordings";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < shortLabels.size(); i++)
        {
            if (i > 0) sb.append(" -> ");
            sb.append(i + 1).append(". ").append(shortLabels.get(i));
            RecordingRole role = (roles != null && i < roles.size() && roles.get(i) != null)
                    ? roles.get(i)
                    : RecordingRole.AUTO;
            if (role != RecordingRole.AUTO)
            {
                sb.append(" (").append(role).append(')');
            }
        }
        return sb.toString();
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
            JFileChooser chooser = createRecordingChooser(root, title);
            Component parent = resolveDialogParent();
            if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null)
            {
                onPicked.accept(chooser.getSelectedFile().toPath());
            }
        });
    }

    static JFileChooser createRecordingChooser(Path root, String title)
    {
        JFileChooser chooser = new JFileChooser();
        // ~/.runelite is hidden on macOS/Linux; keep hidden folders navigable if the user browses up.
        chooser.setFileHidingEnabled(false);
        if (root != null)
        {
            chooser.setCurrentDirectory(root.toFile());
        }
        chooser.setDialogTitle(title);
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setApproveButtonText("Select Recording");
        return chooser;
    }

    private static Component resolveDialogParent()
    {
        try
        {
            Window frame = ClientUI.getFrame();
            if (frame != null && frame.isShowing())
            {
                return frame;
            }
        }
        catch (Throwable ignored)
        {
        }
        return null;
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
                setConfigValue("selectedRecording", DroRecordingDiscovery.toDisplayReference(latest, getRecordingsFolder()));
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

    private void previewPlanAsync()
    {
        if (!busy.compareAndSet(false, true)) return;
        setStatus("Analyzing recording & instructions...");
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
                UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse(config.userInstructions());
                ScriptBlueprint bp = compileBlueprint(targets, intent);
                String summary = buildPlanSummary(targets, bp, intent);
                setStatus(summary);
                logNotice("[Dro] Script Maker: " + summary);
            }
            catch (Exception ex)
            {
                failStatus("Preview failed: " + rootMessage(ex));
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
        populateFromBlueprint(inputs, res.blueprint);
    }

    void populateFromBlueprint(List<PathWithRole> inputs, ScriptBlueprint bp)
    {
        // 1. Populate only genuinely recording-detected fields; leave the player's own
        //    eat %, loop limit, loot value, and auto-bank preferences untouched.
        SettingsBlueprintAssembler.UserOptions recordingOpt = optionsFromRecordingDefaults(bp);
        setConfigValue("scriptName", bp.pluginName);
        setConfigValue("enableAutoEat", recordingOpt.enableAutoEat);
        if (recordingOpt.foodName != null && !recordingOpt.foodName.isEmpty())
        {
            setConfigValue("foodName", recordingOpt.foodName);
        }
        setConfigValue("lootItemNames", recordingOpt.lootItemNames == null ? "" : recordingOpt.lootItemNames);
        setConfigValue("enableAutoPotions", recordingOpt.enableAutoPotions);
        setConfigValue("enableAutoPrayer", recordingOpt.enableAutoPrayer);

        if (!recordingOpt.useNearestBank && recordingOpt.bankLocation != null)
        {
            setConfigValue("useNearestBank", false);
            setConfigValue("bankLocation", recordingOpt.bankLocation);
        }
        else
        {
            setConfigValue("useNearestBank", true);
        }
        lastLoadedSignature = signatureOf(inputs);

        // 2. Layer any current plain-English Instructions in-memory for the exact Status plan preview.
        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse(config.userInstructions());
        assembleWithIntent(bp, recordingOpt, intent);

        String summary = buildPlanSummary(inputs, bp, intent);
        setStatus(summary);
        logNotice("[Dro] Script Maker: " + summary);
    }

    private SettingsBlueprintAssembler.UserOptions optionsFromRecordingDefaults(ScriptBlueprint bp)
    {
        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        opt.scriptName = bp.pluginName;
        opt.author = config.defaultAuthor();
        opt.useInventorySetup = config.useInventorySetup();
        InventorySetup chosenSetup = config.inventorySetup();
        opt.inventorySetupName = chosenSetup == null || chosenSetup.getName() == null ? "" : chosenSetup.getName().trim();
        BankLocation detectedBank = GeneratedWalkerCoordinator.parseBankLocation(bp.detectedBankLocation);
        opt.useNearestBank = (detectedBank == null);
        opt.bankLocation = detectedBank != null ? detectedBank : config.bankLocation();
        opt.useEfficientWalker = config.useEfficientWalker();
        opt.humanLikeBehavior = config.humanLikeBehavior();
        opt.enableAutoEat = bp.defaults.enableAutoEat;
        opt.foodName = bp.defaults.foodName;
        opt.eatAtHpPercent = config.eatAtHpPercent();
        opt.lootItemNames = bp.defaults.lootItemNames == null ? "" : bp.defaults.lootItemNames;
        opt.minLootGeValue = config.minLootGeValue();
        opt.autoBankWhenFull = config.autoBankWhenFull();
        opt.enableAutoPotions = bp.defaults.enableAutoPotions;
        opt.enableAutoPrayer = bp.defaults.enableAutoPrayer;
        opt.loopLimit = config.loopLimit();
        return opt;
    }

    private SettingsBlueprintAssembler.UserOptions mergeRecordingDefaultsWithExplicitConfig(ScriptBlueprint bp)
    {
        SettingsBlueprintAssembler.UserOptions opt = optionsFromRecordingDefaults(bp);
        if (config.scriptName() != null && !config.scriptName().trim().isEmpty())
        {
            opt.scriptName = config.scriptName().trim();
        }
        if (!config.useNearestBank())
        {
            opt.useNearestBank = false;
            opt.bankLocation = config.bankLocation();
        }
        if (config.enableAutoEat())
        {
            opt.enableAutoEat = true;
            if (config.foodName() != null && !config.foodName().trim().isEmpty())
            {
                opt.foodName = config.foodName().trim();
            }
            opt.eatAtHpPercent = config.eatAtHpPercent();
        }
        if (config.lootItemNames() != null && !config.lootItemNames().trim().isEmpty())
        {
            opt.lootItemNames = config.lootItemNames().trim();
        }
        if (config.minLootGeValue() > 0)
        {
            opt.minLootGeValue = config.minLootGeValue();
        }
        if (!config.autoBankWhenFull())
        {
            opt.autoBankWhenFull = false;
        }
        if (config.enableAutoPotions())
        {
            opt.enableAutoPotions = true;
        }
        if (config.enableAutoPrayer())
        {
            opt.enableAutoPrayer = true;
        }
        if (config.loopLimit() > 0)
        {
            opt.loopLimit = config.loopLimit();
        }
        return opt;
    }

    private ScriptBlueprint compileBlueprint(List<PathWithRole> targets) throws IOException
    {
        return compileBlueprint(targets, UserInstructionAnalyzer.parse(config.userInstructions()));
    }

    ScriptBlueprint compileBlueprint(
            List<PathWithRole> targets,
            UserInstructionAnalyzer.ParsedIntent intent) throws IOException
    {
        AnalysisResult res = readAndAnalyze(targets);
        boolean hasLoadedSelection = !lastLoadedSignature.isEmpty()
                || config.useStackedRecordings()
                || (config.selectedRecording() != null && !config.selectedRecording().trim().isEmpty());
        SettingsBlueprintAssembler.UserOptions opt = hasLoadedSelection
                ? captureUserOptions()
                : mergeRecordingDefaultsWithExplicitConfig(res.blueprint);
        return assembleWithIntent(res.blueprint, opt, intent);
    }

    static ScriptBlueprint assembleWithIntent(
            ScriptBlueprint analyzed,
            SettingsBlueprintAssembler.UserOptions opt,
            UserInstructionAnalyzer.ParsedIntent intent)
    {
        UserInstructionAnalyzer.applyToOptions(intent, opt);
        UserInstructionAnalyzer.prepareBlueprintBeforeAssembly(intent, analyzed);
        ScriptBlueprint bp = SettingsBlueprintAssembler.apply(analyzed, opt);
        UserInstructionAnalyzer.applyToBlueprint(intent, bp);
        return bp;
    }

    private static String signatureOf(List<PathWithRole> inputs)
    {
        if (inputs == null || inputs.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (PathWithRole p : inputs)
        {
            sb.append(p.path.toAbsolutePath().normalize()).append('|').append(p.role).append(';');
        }
        return sb.toString();
    }

    static String buildPlanSummary(
            List<PathWithRole> inputs,
            ScriptBlueprint bp,
            UserInstructionAnalyzer.ParsedIntent intent)
    {
        StringBuilder sb = new StringBuilder();
        if (intent != null && intent.scriptName != null && !intent.scriptName.isEmpty())
        {
            sb.append(bp.pluginName);
        }
        else if (inputs != null && inputs.size() == 1)
        {
            sb.append(DroRecordingDiscovery.shortDisplayLabel(inputs.get(0).path.toString()));
        }
        else if (inputs != null && inputs.size() > 1)
        {
            sb.append(inputs.size()).append(" clips");
        }
        if (sb.length() > 0) sb.append(" · ");
        sb.append(bp.stateMachine.archetype.getLabel())
                .append(" (").append(bp.steps.size()).append(" work)");
        if (bp.defaults.enableAutoEat)
        {
            sb.append(" · Eat ").append(bp.defaults.foodName.isEmpty() ? "food" : bp.defaults.foodName)
                    .append(" <").append(bp.defaults.eatAtHpPercent).append('%');
        }
        if (bp.stateMachine.hasLooting)
        {
            if (bp.defaults.lootItemNames != null && !bp.defaults.lootItemNames.isEmpty())
            {
                sb.append(" · Loot: ").append(bp.defaults.lootItemNames);
            }
            if (bp.defaults.minLootGeValue > 0)
            {
                sb.append(" · >=").append(bp.defaults.minLootGeValue).append("gp");
            }
        }
        if (!bp.stateMachine.dropItemNames.isEmpty())
        {
            sb.append(" · Drop: ").append(String.join(", ", bp.stateMachine.dropItemNames));
        }
        if (bp.stateMachine.hasBanking)
        {
            sb.append(" · Bank: ").append(LocationCatalog.formatBankName(bp.defaults.bankLocationName));
        }
        else
        {
            sb.append(" · No bank");
        }
        if (intent != null && !intent.summaryNotes.isEmpty())
        {
            sb.append(" · Prompt: ").append(String.join("; ", intent.summaryNotes));
        }
        return sb.toString();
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

        setStatus(sideload ? "Compiling & sideloading..." : "Compiling standalone JAR...");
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

                ScriptBlueprint bp = compileBlueprint(targets);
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
        setStatus("Exporting Java source...");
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
                ScriptBlueprint bp = compileBlueprint(targets);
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
        String trimmed = raw.trim();
        try
        {
            Path candidate = Path.of(trimmed);
            if (!candidate.isAbsolute())
            {
                Path underRoot = getRecordingsFolder().resolve(candidate);
                if (Files.exists(underRoot)) return underRoot;
            }
            if (Files.exists(candidate)) return candidate;
            Path underRoot = getRecordingsFolder().resolve(trimmed);
            return Files.exists(underRoot) ? underRoot : null;
        }
        catch (InvalidPathException ignored)
        {
            return null;
        }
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

    private ExecutorService getOrCreateWorker()
    {
        synchronized (workerLock)
        {
            if (worker == null || worker.isShutdown())
            {
                worker = Executors.newSingleThreadExecutor(r ->
                {
                    Thread t = new Thread(r, "DroScriptMaker-Worker");
                    t.setDaemon(true);
                    return t;
                });
            }
            return worker;
        }
    }

    void shutdownWorker()
    {
        ExecutorService exec;
        synchronized (workerLock)
        {
            exec = worker;
            worker = null;
        }
        if (exec != null)
        {
            exec.shutdownNow();
        }
    }

    private void submitWorker(Runnable task)
    {
        try
        {
            getOrCreateWorker().submit(task);
        }
        catch (RuntimeException rejected)
        {
            busy.set(false);
        }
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
            requestSettingsPanelRefresh();
        }
    }

    /**
     * Microbot's MicrobotConfigPanel only populates fields inside rebuild() and does not listen to
     * ConfigChanged. Coalesce a safe EDT rebuild of the open [Dro] Script Maker settings panel so
     * Selected recording, Script name, auto-detected options, stack slots, and Status update live.
     */
    private void requestSettingsPanelRefresh()
    {
        if (GraphicsEnvironment.isHeadless())
        {
            return;
        }
        if (!refreshPending.compareAndSet(false, true))
        {
            return;
        }
        SwingUtilities.invokeLater(() ->
        {
            refreshPending.set(false);
            refreshOpenConfigPanels();
        });
    }

    private void refreshOpenConfigPanels()
    {
        try
        {
            for (Window window : Window.getWindows())
            {
                if (window != null && window.isShowing())
                {
                    refreshMatchingConfigPanels(window);
                }
            }
        }
        catch (Throwable ignored)
        {
        }
    }

    private void refreshMatchingConfigPanels(Container container)
    {
        if (isMatchingConfigPanel(container))
        {
            rebuildConfigPanelPreservingScroll(container);
            return;
        }
        for (Component child : container.getComponents())
        {
            if (child instanceof Container && child.isShowing())
            {
                refreshMatchingConfigPanels((Container) child);
            }
        }
    }

    boolean isMatchingConfigPanel(Component component)
    {
        if (component == null)
        {
            return false;
        }
        String className = component.getClass().getName();
        if (!MICROBOT_CONFIG_PANEL_CLASS.equals(className) && !RUNELITE_CONFIG_PANEL_CLASS.equals(className))
        {
            return false;
        }
        try
        {
            Field field = component.getClass().getDeclaredField("pluginConfig");
            field.setAccessible(true);
            Object descriptor = field.get(component);
            if (descriptor == null)
            {
                return false;
            }
            Method getPlugin = descriptor.getClass().getMethod("getPlugin");
            if (getPlugin.invoke(descriptor) == this)
            {
                return true;
            }
            Method getConfigDescriptor = descriptor.getClass().getMethod("getConfigDescriptor");
            Object cd = getConfigDescriptor.invoke(descriptor);
            if (cd instanceof ConfigDescriptor)
            {
                ConfigGroup group = ((ConfigDescriptor) cd).getGroup();
                return group != null && DroScriptMakerConfig.GROUP.equals(group.value());
            }
        }
        catch (Throwable ignored)
        {
        }
        return false;
    }

    static boolean rebuildConfigPanelPreservingScroll(Container panel)
    {
        if (panel == null)
        {
            return false;
        }
        try
        {
            JScrollPane scrollPane = findScrollPane(panel);
            int scrollValue = scrollPane != null && scrollPane.getVerticalScrollBar() != null
                    ? scrollPane.getVerticalScrollBar().getValue()
                    : -1;

            Method rebuild = panel.getClass().getDeclaredMethod("rebuild");
            rebuild.setAccessible(true);
            rebuild.invoke(panel);
            panel.revalidate();
            panel.repaint();

            if (scrollPane != null && scrollValue >= 0)
            {
                final int saved = scrollValue;
                SwingUtilities.invokeLater(() ->
                {
                    JScrollBar bar = scrollPane.getVerticalScrollBar();
                    if (bar != null)
                    {
                        bar.setValue(Math.min(saved, bar.getMaximum()));
                    }
                });
            }
            return true;
        }
        catch (Throwable ignored)
        {
            return false;
        }
    }

    private static JScrollPane findScrollPane(Container container)
    {
        for (Component child : container.getComponents())
        {
            if (child instanceof JScrollPane)
            {
                return (JScrollPane) child;
            }
        }
        Container parent = container.getParent();
        while (parent != null)
        {
            if (parent instanceof JScrollPane)
            {
                return (JScrollPane) parent;
            }
            parent = parent.getParent();
        }
        return null;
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

    static final class PathWithRole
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
