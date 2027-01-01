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
 * Native Microbot settings panel for [Dro] Script Maker.
 * Keeps the main workflow minimal (Recording + optional plain-English Instructions + Build),
 * auto-detects gear/bank/food/loot/walking/humanization from the recording, and tucks
 * multi-recording stacking and manual overrides into clean collapsible drawers.
 */
@ConfigGroup(DroScriptMakerConfig.GROUP)
@ConfigInformation(
    "<b>[Dro] Script Maker</b> builds standalone Microbot plugins from <b>[Dro] Recorder</b>.<br><br>"
    + "1. Record 1–3 loops with <b>[Dro] Recorder</b>, then turn Recorder <b>OFF</b>.<br>"
    + "2. Click <b>Use Latest Recording</b> or <b>Select Recording</b>.<br>"
    + "3. Optionally type what you want in <b>Instructions</b>, then click <b>Build &amp; Sideload</b>.<br>"
    + "<i>Walking, banking, looting, eating, and humanization are auto-detected.</i>"
)
public interface DroScriptMakerConfig extends Config
{
    String GROUP = "droscriptmaker";

    @ConfigSection(
        name = "Recording",
        description = "Pick a [Dro] Recorder session (blank = latest recording).",
        position = 0,
        closedByDefault = false
    )
    String recordingSection = "recording";

    @ConfigSection(
        name = "Build Script",
        description = "Optional plain-English instructions, name, and one-click build.",
        position = 1,
        closedByDefault = false
    )
    String buildSection = "build";

    @ConfigSection(
        name = "Combine Multiple Recordings",
        description = "Optional: chain up to 5 clips in order (e.g. Travel -> Loop -> Bank).",
        position = 2,
        closedByDefault = true
    )
    String stackSection = "stack";

    @ConfigSection(
        name = "Gear, Bank, Food & Loot (Auto)",
        description = "Auto-filled from your recording and Instructions. Open only to override.",
        position = 3,
        closedByDefault = true
    )
    String outputSection = "output";

    @ConfigSection(
        name = "Advanced",
        description = "Export options, walker/humanization toggles, loop limits, and folder override.",
        position = 4,
        closedByDefault = true
    )
    String advancedSection = "advanced";

    // =====================
    // 1. Recording
    // =====================

    @ConfigItem(
        keyName = "useLatestRecording",
        name = "Use Latest Recording",
        description = "Load your newest [Dro] Recorder session automatically.",
        position = 0,
        section = recordingSection
    )
    default ConfigButton useLatestRecording()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "selectRecording",
        name = "Select Recording",
        description = "Browse for a recording folder (or either .jsonl.gz file inside it).",
        position = 1,
        section = recordingSection
    )
    default ConfigButton selectRecording()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "selectedRecording",
        name = "Recording",
        description = "Selected recording name (blank = auto-use newest recording).",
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
        description = "Open the [Dro] Recorder folder in Finder / File Explorer.",
        position = 3,
        section = recordingSection
    )
    default ConfigButton openRecordingsFolder()
    {
        return new ConfigButton();
    }

    // =====================
    // 2. Build Script
    // =====================

    @ConfigItem(
        keyName = "userInstructions",
        name = "Instructions (optional)",
        description = "Tell Script Maker what you want in plain English — e.g. \"only kill cows, loot cowhides and drops over 5k, eat lobster below 60%, drop bones, bank at lumbridge\" or \"power drop, no bank\". Click Preview Plan or Build & Sideload.",
        position = 0,
        section = buildSection
    )
    default String userInstructions()
    {
        return "";
    }

    @ConfigItem(
        keyName = "scriptName",
        name = "Script name",
        description = "Plugin name (prefixed with [Dro]). Leave blank to auto-name.",
        position = 1,
        section = buildSection
    )
    default String scriptName()
    {
        return "";
    }

    @ConfigItem(
        keyName = "previewPlan",
        name = "Preview Plan",
        description = "Analyze your recording + Instructions and show the exact plan in Status.",
        position = 2,
        section = buildSection
    )
    default ConfigButton previewPlan()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "buildAndSideload",
        name = "Build & Sideload",
        description = "Compile your script into a standalone plugin JAR and hot-load it into Microbot.",
        position = 3,
        section = buildSection
    )
    default ConfigButton buildAndSideload()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "buildStatus",
        name = "Status",
        description = "Loaded recording, understood instructions, and build status.",
        position = 4,
        section = buildSection
    )
    default String buildStatus()
    {
        return "Ready — click Use Latest Recording or Build & Sideload";
    }

    // =====================
    // 3. Combine Multiple Recordings (Optional)
    // =====================

    @ConfigItem(
        keyName = "addStackedRecording",
        name = "Add Clip",
        description = "Pick another recording and append it to the order below.",
        position = 0,
        section = stackSection
    )
    default ConfigButton addStackedRecording()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "removeLastStackedRecording",
        name = "Remove Last Clip",
        description = "Remove the last recording from the clip list.",
        position = 1,
        section = stackSection
    )
    default ConfigButton removeLastStackedRecording()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "clearRecordingStack",
        name = "Clear All Clips",
        description = "Clear all multi-recording slots and return to single-recording mode.",
        position = 2,
        section = stackSection
    )
    default ConfigButton clearRecordingStack()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "stackOverview",
        name = "Clip Order",
        description = "Summary of clips in the order they will be combined.",
        position = 3,
        section = stackSection
    )
    default String stackOverview()
    {
        return "No stacked clips — click Add Clip to combine recordings";
    }

    @ConfigItem(
        keyName = "useStackedRecordings",
        name = "Combine clips below",
        description = "Auto-enabled when you add clips. Uncheck to build from the single Recording above instead.",
        position = 4,
        section = stackSection
    )
    default boolean useStackedRecordings()
    {
        return false;
    }

    @Range(min = 1, max = 5)
    @ConfigItem(
        keyName = "reorderSlot",
        name = "Clip # to move",
        description = "Choose which clip (1–5) to move up or down.",
        position = 5,
        section = stackSection
    )
    default int reorderSlot()
    {
        return 2;
    }

    @ConfigItem(
        keyName = "moveStackSlotUp",
        name = "Move Up",
        description = "Swap the chosen clip with the clip above it.",
        position = 6,
        section = stackSection
    )
    default ConfigButton moveStackSlotUp()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "moveStackSlotDown",
        name = "Move Down",
        description = "Swap the chosen clip with the clip below it.",
        position = 7,
        section = stackSection
    )
    default ConfigButton moveStackSlotDown()
    {
        return new ConfigButton();
    }

    @ConfigItem(keyName = "stackRecording1", name = "Clip 1", description = "First clip in order.", position = 10, section = stackSection)
    default String stackRecording1() { return ""; }

    @ConfigItem(keyName = "stackRole1", name = "Role 1", description = "Auto-detect or force Clip 1's role.", position = 11, section = stackSection)
    default RecordingRole stackRole1() { return RecordingRole.AUTO; }

    @ConfigItem(keyName = "stackRecording2", name = "Clip 2", description = "Second clip in order.", position = 12, section = stackSection)
    default String stackRecording2() { return ""; }

    @ConfigItem(keyName = "stackRole2", name = "Role 2", description = "Auto-detect or force Clip 2's role.", position = 13, section = stackSection)
    default RecordingRole stackRole2() { return RecordingRole.AUTO; }

    @ConfigItem(keyName = "stackRecording3", name = "Clip 3", description = "Third clip in order.", position = 14, section = stackSection)
    default String stackRecording3() { return ""; }

    @ConfigItem(keyName = "stackRole3", name = "Role 3", description = "Auto-detect or force Clip 3's role.", position = 15, section = stackSection)
    default RecordingRole stackRole3() { return RecordingRole.AUTO; }

    @ConfigItem(keyName = "stackRecording4", name = "Clip 4", description = "Fourth clip in order.", position = 16, section = stackSection)
    default String stackRecording4() { return ""; }

    @ConfigItem(keyName = "stackRole4", name = "Role 4", description = "Auto-detect or force Clip 4's role.", position = 17, section = stackSection)
    default RecordingRole stackRole4() { return RecordingRole.AUTO; }

    @ConfigItem(keyName = "stackRecording5", name = "Clip 5", description = "Fifth clip in order.", position = 18, section = stackSection)
    default String stackRecording5() { return ""; }

    @ConfigItem(keyName = "stackRole5", name = "Role 5", description = "Auto-detect or force Clip 5's role.", position = 19, section = stackSection)
    default RecordingRole stackRole5() { return RecordingRole.AUTO; }

    // =====================
    // 4. Gear, Bank, Food & Loot (Auto-filled)
    // =====================

    @ConfigItem(
        keyName = "useInventorySetup",
        name = "Use Inventory Setup",
        description = "Checked = gear up & resupply with the Inventory Setup below. Unchecked = keep worn gear.",
        position = 0,
        section = outputSection
    )
    default boolean useInventorySetup()
    {
        return false;
    }

    @ConfigItem(
        keyName = "inventorySetup",
        name = "Inventory Setup",
        description = "Saved Microbot Inventory Setup (used when 'Use Inventory Setup' is checked).",
        position = 1,
        section = outputSection
    )
    default InventorySetup inventorySetup()
    {
        return null;
    }

    @ConfigItem(
        keyName = "useNearestBank",
        name = "Use nearest bank",
        description = "Use the closest bank. Uncheck to force the specific Bank below.",
        position = 2,
        section = outputSection
    )
    default boolean useNearestBank()
    {
        return true;
    }

    @ConfigItem(
        keyName = "bankLocation",
        name = "Bank",
        description = "Specific bank used when 'Use nearest bank' is unchecked.",
        position = 3,
        section = outputSection
    )
    default BankLocation bankLocation()
    {
        return BankLocation.GRAND_EXCHANGE;
    }

    @ConfigItem(
        keyName = "enableAutoEat",
        name = "Eat food",
        description = "Auto-detected if you ate in the recording. Eat food below HP %.",
        position = 4,
        section = outputSection
    )
    default boolean enableAutoEat()
    {
        return false;
    }

    @ConfigItem(
        keyName = "foodName",
        name = "Food name",
        description = "Food to eat (blank = any food in inventory).",
        position = 5,
        section = outputSection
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
        position = 6,
        section = outputSection
    )
    default int eatAtHpPercent()
    {
        return 55;
    }

    @ConfigItem(
        keyName = "lootItemNames",
        name = "Loot items",
        description = "Auto-filled from drops you picked up. Comma-separated names (blank = no named loot).",
        position = 7,
        section = outputSection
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
        position = 8,
        section = outputSection
    )
    default int minLootGeValue()
    {
        return 0;
    }

    // =====================
    // 5. Advanced
    // =====================

    @ConfigItem(
        keyName = "buildJarOnly",
        name = "Build JAR Only",
        description = "Save the plugin JAR to ~/.runelite/dro-script-maker/builds/ without sideloading.",
        position = 0,
        section = advancedSection
    )
    default ConfigButton buildJarOnly()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "openBuildsFolder",
        name = "Open Built JARs Folder",
        description = "Open ~/.runelite/dro-script-maker/builds/ in Finder / File Explorer.",
        position = 1,
        section = advancedSection
    )
    default ConfigButton openBuildsFolder()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "exportJavaSource",
        name = "Export Java Source",
        description = "Export readable Java source files into ~/.runelite/dro-script-maker/sources/.",
        position = 2,
        section = advancedSection
    )
    default ConfigButton exportJavaSource()
    {
        return new ConfigButton();
    }

    @ConfigItem(
        keyName = "useEfficientWalker",
        name = "Use Efficient Walker",
        description = "Uses [Dro] Efficient Walker if installed; otherwise built-in Rs2Walker.",
        position = 3,
        section = advancedSection
    )
    default boolean useEfficientWalker()
    {
        return true;
    }

    @ConfigItem(
        keyName = "humanLikeBehavior",
        name = "Human-like mouse & timing",
        description = "Applies NaturalMouse, recording-calibrated delays, idle rests, and BreakHandler safety.",
        position = 4,
        section = advancedSection
    )
    default boolean humanLikeBehavior()
    {
        return true;
    }

    @ConfigItem(keyName = "autoBankWhenFull", name = "Auto-bank when full", description = "Automatically bank when inventory fills if the recording didn't already bank.", position = 5, section = advancedSection)
    default boolean autoBankWhenFull() { return true; }

    @ConfigItem(keyName = "enableAutoPotions", name = "Drink potions", description = "Automatically drink antifire, combat, or stamina potions when needed.", position = 6, section = advancedSection)
    default boolean enableAutoPotions() { return false; }

    @ConfigItem(keyName = "enableAutoPrayer", name = "Drink prayer potions", description = "Automatically drink prayer or super restore potions when prayer gets low.", position = 7, section = advancedSection)
    default boolean enableAutoPrayer() { return false; }

    @Range(min = 0, max = 100000)
    @ConfigItem(keyName = "loopLimit", name = "Stop after loops (0 = forever)", description = "Default loop limit baked into the generated plugin (0 = run until stopped).", position = 8, section = advancedSection)
    default int loopLimit() { return 0; }

    @ConfigItem(keyName = "autoDetectLoops", name = "Auto-extract single loop", description = "Automatically separate non-loop startup/travel from repeating loops.", position = 9, section = advancedSection)
    default boolean autoDetectLoops() { return true; }

    @ConfigItem(keyName = "filterMistakeMarkers", name = "Trim Ctrl+F8 mistakes", description = "Drop clicks right before a [Dro] Recorder Mistake marker (Ctrl+F8).", position = 10, section = advancedSection)
    default boolean filterMistakeMarkers() { return true; }

    @ConfigItem(keyName = "defaultAuthor", name = "Author", description = "Author name stamped into generated plugin JARs.", position = 11, section = advancedSection)
    default String defaultAuthor() { return "droplugins"; }

    @ConfigItem(keyName = "customRecordingsFolder", name = "Recordings folder (optional)", description = "Leave blank to use [Dro] Recorder's default folder (~/.runelite/dro-recorder/).", position = 12, section = advancedSection)
    default String customRecordingsFolder() { return ""; }
}
