package net.runelite.client.plugins.microbot.droscriptmaker;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigButton;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigInformation;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingRole;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;

/**
 * Pure native Microbot settings panel for [Dro] Script Maker — no pop-out windows,
 * matching the standard [Dro] Hub plugin workflow. Supports single recordings AND
 * stacking/ordering multiple recordings inside the collapsible Stack Recordings section.
 */
@ConfigGroup(DroScriptMakerConfig.GROUP)
@ConfigInformation(
    "<b>[Dro] Script Maker</b> compiles one or more <b>[Dro] Recorder</b> sessions into a standalone, condition-driven State Machine plugin JAR.<br><br>"
    + "<b>How to use (keep settings simple!):</b><br>"
    + "1. Enable <b>[Dro] Recorder</b> on its <b>default settings</b> (no crazy settings).<br>"
    + "2. Play <b>1–3 clean loops</b> (e.g. bank → spot → loot → bank) or record separate clips to stack. Press <b>Ctrl+F8</b> right after any misclick.<br>"
    + "3. Disable <b>[Dro] Recorder</b> so it saves cleanly to <code>~/.runelite/dro-recorder/</code>.<br>"
    + "4. Turn ON <b>[Dro] Script Maker</b>, pick your recording below (or leave blank for your latest), and click <b>Build &amp; Sideload JAR</b>.<br><br>"
    + "<b>Automatic:</b> Builds a live State Machine (travel, work, loot, return &amp; bank), uses built-in <code>Rs2Walker</code> (or <code>[Dro] Efficient Walker</code> if installed), and applies <code>NaturalMouse</code> &amp; <code>Rs2Antiban</code>."
)
public interface DroScriptMakerConfig extends Config
{
    String GROUP = "droscriptmaker";

    @ConfigSection(
        name = "Recording",
        description = "Pick a [Dro] Recorder session or leave blank to use your latest recording.",
        position = 0,
        closedByDefault = false
    )
    String recordingSection = "recording";

    @ConfigSection(
        name = "Stack & Order Recordings",
        description = "Optional: chain multiple recordings in order (e.g. Travel -> Loop -> Bank).",
        position = 1,
        closedByDefault = true
    )
    String stackSection = "stack";

    @ConfigSection(
        name = "Output Script",
        description = "Name, gear/Inventory Setup, bank, walker, and humanization for the generated plugin JAR.",
        position = 2,
        closedByDefault = false
    )
    String outputSection = "output";

    @ConfigSection(
        name = "Food & Loot",
        description = "Optional auto-eat and ground loot settings (auto-filled when detected in your recording).",
        position = 3,
        closedByDefault = false
    )
    String foodLootSection = "foodLoot";

    @ConfigSection(
        name = "Build",
        description = "Generate a standalone sideloadable Microbot plugin JAR.",
        position = 4,
        closedByDefault = false
    )
    String buildSection = "build";

    @ConfigSection(
        name = "Advanced",
        description = "Optional loop extraction, folder override, and Java source export.",
        position = 5,
        closedByDefault = true
    )
    String advancedSection = "advanced";

    // =====================
    // 1. Recording
    // =====================

    @ConfigItem(
        keyName = "selectRecording",
        name = "Select Recording",
        description = "Browse ~/.runelite/dro-recorder/ to pick a recording and auto-fill script settings.",
        position = 0,
        section = recordingSection
    )
    default ConfigButton selectRecording()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "useLatestRecording",
        name = "Use Latest Recording",
        description = "Automatically load your newest [Dro] Recorder session and auto-fill settings below.",
        position = 1,
        section = recordingSection
    )
    default ConfigButton useLatestRecording()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "selectedRecording",
        name = "Selected recording",
        description = "Leave blank to automatically use the newest recording in ~/.runelite/dro-recorder/.",
        position = 2,
        section = recordingSection
    )
    default String selectedRecording()
    {
        return "";
    }

    @ConfigItem(
        keyName = "openRecordingsFolder",
        name = "Open Recordings Folder",
        description = "Open ~/.runelite/dro-recorder/ in Finder / File Explorer.",
        position = 3,
        section = recordingSection
    )
    default ConfigButton openRecordingsFolder()
    {
        return new ConfigButton();
    }

    // =====================
    // 2. Stack & Order Recordings (Optional)
    // =====================

    @ConfigItem(
        keyName = "useStackedRecordings",
        name = "Use stacked recordings",
        description = "Checked = compile Recordings #1-#5 below in order instead of the single recording above.",
        position = 0,
        section = stackSection
    )
    default boolean useStackedRecordings()
    {
        return false;
    }

    @ConfigItem(
        keyName = "addStackedRecording",
        name = "Add Recording to Stack",
        description = "Pick another [Dro] Recorder session and append it to the next empty slot below.",
        position = 1,
        section = stackSection
    )
    default ConfigButton addStackedRecording()
    {
        return new ConfigButton();
    }

    @Range(min = 1, max = 5)
    @ConfigItem(
        keyName = "reorderSlot",
        name = "Slot # to move",
        description = "Choose which stacked slot (1-5) to move up or down.",
        position = 2,
        section = stackSection
    )
    default int reorderSlot()
    {
        return 2;
    }

    @ConfigItem(
        keyName = "moveStackSlotUp",
        name = "Move Slot Up",
        description = "Swap the chosen slot with the slot above it.",
        position = 3,
        section = stackSection
    )
    default ConfigButton moveStackSlotUp()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "moveStackSlotDown",
        name = "Move Slot Down",
        description = "Swap the chosen slot with the slot below it.",
        position = 4,
        section = stackSection
    )
    default ConfigButton moveStackSlotDown()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "clearRecordingStack",
        name = "Clear Stack",
        description = "Clear all 5 stacked recording slots.",
        position = 5,
        section = stackSection
    )
    default ConfigButton clearRecordingStack()
    {
        return new ConfigButton();
    }

    @ConfigItem(keyName = "stackRecording1", name = "1. Recording", description = "First recording in order.", position = 10, section = stackSection)
    default String stackRecording1() { return ""; }

    @ConfigItem(keyName = "stackRole1", name = "1. Role", description = "Auto-detect or force this recording's state role.", position = 11, section = stackSection)
    default RecordingRole stackRole1() { return RecordingRole.AUTO; }

    @ConfigItem(keyName = "stackRecording2", name = "2. Recording", description = "Second recording in order.", position = 12, section = stackSection)
    default String stackRecording2() { return ""; }

    @ConfigItem(keyName = "stackRole2", name = "2. Role", description = "Auto-detect or force this recording's state role.", position = 13, section = stackSection)
    default RecordingRole stackRole2() { return RecordingRole.AUTO; }

    @ConfigItem(keyName = "stackRecording3", name = "3. Recording", description = "Third recording in order.", position = 14, section = stackSection)
    default String stackRecording3() { return ""; }

    @ConfigItem(keyName = "stackRole3", name = "3. Role", description = "Auto-detect or force this recording's state role.", position = 15, section = stackSection)
    default RecordingRole stackRole3() { return RecordingRole.AUTO; }

    @ConfigItem(keyName = "stackRecording4", name = "4. Recording", description = "Fourth recording in order.", position = 16, section = stackSection)
    default String stackRecording4() { return ""; }

    @ConfigItem(keyName = "stackRole4", name = "4. Role", description = "Auto-detect or force this recording's state role.", position = 17, section = stackSection)
    default RecordingRole stackRole4() { return RecordingRole.AUTO; }

    @ConfigItem(keyName = "stackRecording5", name = "5. Recording", description = "Fifth recording in order.", position = 18, section = stackSection)
    default String stackRecording5() { return ""; }

    @ConfigItem(keyName = "stackRole5", name = "5. Role", description = "Auto-detect or force this recording's state role.", position = 19, section = stackSection)
    default RecordingRole stackRole5() { return RecordingRole.AUTO; }

    // =====================
    // 3. Output Script
    // =====================

    @ConfigItem(
        keyName = "scriptName",
        name = "Script name",
        description = "Name of the generated plugin (prefixed with [Dro]). Leave blank to auto-name from the recording.",
        position = 0,
        section = outputSection
    )
    default String scriptName()
    {
        return "";
    }

    @ConfigItem(
        keyName = "useInventorySetup",
        name = "Use Inventory Setup",
        description = "Checked = gear up & resupply using the Inventory Setup below. Unchecked = use your currently worn gear.",
        position = 1,
        section = outputSection
    )
    default boolean useInventorySetup()
    {
        return false;
    }

    @ConfigItem(
        keyName = "inventorySetup",
        name = "Inventory Setup",
        description = "Saved Microbot Inventory Setup (used only when 'Use Inventory Setup' is checked).",
        position = 2,
        section = outputSection
    )
    default InventorySetup inventorySetup()
    {
        return null;
    }

    @ConfigItem(
        keyName = "useNearestBank",
        name = "Use nearest bank",
        description = "Automatically use the closest bank. Uncheck to force the specific Bank below.",
        position = 3,
        section = outputSection
    )
    default boolean useNearestBank()
    {
        return true;
    }

    @ConfigItem(
        keyName = "bankLocation",
        name = "Bank",
        description = "Specific bank to use when 'Use nearest bank' is unchecked.",
        position = 4,
        section = outputSection
    )
    default BankLocation bankLocation()
    {
        return BankLocation.GRAND_EXCHANGE;
    }

    @ConfigItem(
        keyName = "useEfficientWalker",
        name = "Use Efficient Walker",
        description = "Uses [Dro] Efficient Walker if installed; otherwise automatically uses built-in Rs2Walker for all walking.",
        position = 5,
        section = outputSection
    )
    default boolean useEfficientWalker()
    {
        return true;
    }

    @ConfigItem(
        keyName = "humanLikeBehavior",
        name = "Human-like mouse & timing",
        description = "Automatically uses NaturalMouse, recording-calibrated delays, off-screen idle rests, tile variation, and BreakHandler safety.",
        position = 6,
        section = outputSection
    )
    default boolean humanLikeBehavior()
    {
        return true;
    }

    // =====================
    // 4. Food & Loot
    // =====================

    @ConfigItem(
        keyName = "enableAutoEat",
        name = "Eat food",
        description = "Automatically eat food below the HP percentage.",
        position = 0,
        section = foodLootSection
    )
    default boolean enableAutoEat()
    {
        return false;
    }

    @ConfigItem(
        keyName = "foodName",
        name = "Food name",
        description = "Food to eat (blank = any food in inventory).",
        position = 1,
        section = foodLootSection
    )
    default String foodName()
    {
        return "Lobster";
    }

    @Range(min = 10, max = 95)
    @ConfigItem(
        keyName = "eatAtHpPercent",
        name = "Eat below HP %",
        description = "Eat when HP drops below this percentage.",
        position = 2,
        section = foodLootSection
    )
    default int eatAtHpPercent()
    {
        return 55;
    }

    @ConfigItem(
        keyName = "lootItemNames",
        name = "Loot items",
        description = "Comma-separated drops to pick up (e.g. Dragon bones, Green dragonhide). Leave blank if not looting.",
        position = 3,
        section = foodLootSection
    )
    default String lootItemNames()
    {
        return "";
    }

    @Range(min = 0, max = 10000000)
    @ConfigItem(
        keyName = "minLootGeValue",
        name = "Loot worth (gp)",
        description = "Also pick up any drop worth at least this much (0 = named items only).",
        position = 4,
        section = foodLootSection
    )
    default int minLootGeValue()
    {
        return 0;
    }

    // =====================
    // 5. Build
    // =====================

    @ConfigItem(
        keyName = "buildAndSideload",
        name = "Build & Sideload JAR",
        description = "Compile the State Machine into a standalone Java 11 plugin JAR and hot-load it into Microbot.",
        position = 0,
        section = buildSection
    )
    default ConfigButton buildAndSideload()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "buildJarOnly",
        name = "Build JAR Only",
        description = "Build the standalone plugin JAR into ~/.runelite/dro-script-maker/builds/ without sideloading.",
        position = 1,
        section = buildSection
    )
    default ConfigButton buildJarOnly()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "openBuildsFolder",
        name = "Open Built JARs Folder",
        description = "Open ~/.runelite/dro-script-maker/builds/ in Finder / File Explorer.",
        position = 2,
        section = buildSection
    )
    default ConfigButton openBuildsFolder()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "buildStatus",
        name = "Status",
        description = "Latest import and build status.",
        position = 3,
        section = buildSection
    )
    default String buildStatus()
    {
        return "Ready — click Use Latest Recording or Build & Sideload JAR";
    }

    // =====================
    // 6. Advanced
    // =====================

    @ConfigItem(keyName = "defaultAuthor", name = "Author", description = "Author name stamped into generated plugin JARs.", position = 0, section = advancedSection)
    default String defaultAuthor() { return "droplugins"; }

    @ConfigItem(keyName = "autoDetectLoops", name = "Auto-extract single loop", description = "Automatically separate non-loop startup/travel from repeating loops.", position = 1, section = advancedSection)
    default boolean autoDetectLoops() { return true; }

    @ConfigItem(keyName = "filterMistakeMarkers", name = "Trim Ctrl+F8 mistakes", description = "Drop clicks immediately before a [Dro] Recorder Mistake marker (Ctrl+F8).", position = 2, section = advancedSection)
    default boolean filterMistakeMarkers() { return true; }

    @ConfigItem(keyName = "autoBankWhenFull", name = "Auto-bank when full", description = "Add automatic banking when inventory fills if the recording didn't already bank.", position = 3, section = advancedSection)
    default boolean autoBankWhenFull() { return true; }

    @ConfigItem(keyName = "enableAutoPotions", name = "Drink potions", description = "Automatically drink antifire, combat, or stamina potions when needed.", position = 4, section = advancedSection)
    default boolean enableAutoPotions() { return false; }

    @ConfigItem(keyName = "enableAutoPrayer", name = "Drink prayer potions", description = "Automatically drink prayer or super restore potions when prayer gets low.", position = 5, section = advancedSection)
    default boolean enableAutoPrayer() { return false; }

    @Range(min = 0, max = 100000)
    @ConfigItem(keyName = "loopLimit", name = "Stop after loops (0 = forever)", description = "Default loop limit baked into the generated plugin (0 = run until stopped).", position = 6, section = advancedSection)
    default int loopLimit() { return 0; }

    @ConfigItem(keyName = "customRecordingsFolder", name = "Recordings folder (optional)", description = "Leave blank to read [Dro] Recorder's default folder (~/.runelite/dro-recorder/).", position = 7, section = advancedSection)
    default String customRecordingsFolder() { return ""; }

    @ConfigItem(keyName = "exportJavaSource", name = "Export Java Source", description = "Export readable State Machine Java source files into ~/.runelite/dro-script-maker/sources/.", position = 8, section = advancedSection)
    default ConfigButton exportJavaSource() { return new ConfigButton(); }
}
