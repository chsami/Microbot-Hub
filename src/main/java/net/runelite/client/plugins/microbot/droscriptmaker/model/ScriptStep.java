package net.runelite.client.plugins.microbot.droscriptmaker.model;

import java.util.ArrayList;
import java.util.List;

/**
 * A single distilled Microbot API step or dragged everyday preset block.
 */
public class ScriptStep
{
    public String id;
    public boolean enabled = true;
    public StepActionType type = StepActionType.WAIT;
    public String label = "";
    public String sourceTag = "RECORDED"; // RECORDED, PRESET, AUTO

    // Entity / item identifiers
    public int targetId = -1;
    public String targetName = "";
    public String action = "";

    // Secondary item (for combine, use-on-object/npc, bank deposit-all-except, etc.)
    public int secondaryItemId = -1;
    public String secondaryItemName = "";
    public List<String> keepItemNames = new ArrayList<>();

    // Preset-specific structured fields (plain-English, zero scripting needed)
    public String inventorySetupName = "";
    public boolean reloadInventorySetupAtBank = false;
    public String bankLocationName = "NEAREST"; // NEAREST or BankLocation enum name
    public String presetLocationName = "";
    public String withdrawRecipe = ""; // e.g. "Shark:12, Extended antifire(4):1"
    public String lootItemNames = "";  // e.g. "Dragon bones, Green dragonhide"
    public int minLootGeValue = 2000;
    public boolean buryLootedBones = false;
    public String potionType = "ANTIFIRE"; // ANTIFIRE, COMBAT, RANGING, MAGIC, PRAYER, STAMINA, ANTIVENOM
    public String teleportTarget = ""; // e.g. "Ring of dueling", "Amulet of glory", "VARROCK_TELEPORT"
    public String teleportAction = ""; // e.g. "Ferox Enclave", "Edgeville", "Break"
    public int maxPlayersNearby = 3;
    public boolean powerDrop = false;

    // Quantities / flags
    public int quantity = 1; // -1 means ALL, -2 means ALL_BUT_ONE
    public boolean toggleOn = true;

    // Spatial anchor recorded from gameplay or picked from Location Catalog / Live Capture
    public int worldX = -1;
    public int worldY = -1;
    public int worldPlane = 0;
    public int searchRadius = 15;
    public int walkTolerance = 2;

    // UI / Dialogue / Spell / Prayer metadata
    public int widgetGroup = -1;
    public int widgetChild = -1;
    public int widgetIndex = -1;
    public String dialogueText = "";
    public boolean drainsDialogue = false;
    public List<String> dialogueOptions = new ArrayList<>();
    public String spellName = "";
    public String prayerName = "";

    // Smart completion / repetition / stage-progression idempotency rules
    public WaitCondition waitCondition = WaitCondition.NONE;
    public String conditionItemName = "";
    public int conditionItemId = -1;
    public int repeatCount = 1;
    public String expectedGainedItem = "";
    public String expectedEquippedItem = "";
    public int expectedPostX = -1;
    public int expectedPostY = -1;
    public int expectedPostPlane = -1;
    public int timeoutMs = 12000;
    public int delayAfterMs = 450;

    // Diagnostic / Studio metadata
    public int sourceTick = -1;
    public String confidence = "HIGH"; // HIGH, MEDIUM, REVIEW
    public String note = "";

    public ScriptStep copy()
    {
        ScriptStep c = new ScriptStep();
        c.id = id;
        c.enabled = enabled;
        c.type = type;
        c.label = label;
        c.sourceTag = sourceTag;
        c.targetId = targetId;
        c.targetName = targetName;
        c.action = action;
        c.secondaryItemId = secondaryItemId;
        c.secondaryItemName = secondaryItemName;
        c.keepItemNames = keepItemNames == null ? new ArrayList<>() : new ArrayList<>(keepItemNames);
        c.inventorySetupName = inventorySetupName;
        c.reloadInventorySetupAtBank = reloadInventorySetupAtBank;
        c.bankLocationName = bankLocationName;
        c.presetLocationName = presetLocationName;
        c.withdrawRecipe = withdrawRecipe;
        c.lootItemNames = lootItemNames;
        c.minLootGeValue = minLootGeValue;
        c.buryLootedBones = buryLootedBones;
        c.potionType = potionType;
        c.teleportTarget = teleportTarget;
        c.teleportAction = teleportAction;
        c.maxPlayersNearby = maxPlayersNearby;
        c.powerDrop = powerDrop;
        c.quantity = quantity;
        c.toggleOn = toggleOn;
        c.worldX = worldX;
        c.worldY = worldY;
        c.worldPlane = worldPlane;
        c.searchRadius = searchRadius;
        c.walkTolerance = walkTolerance;
        c.widgetGroup = widgetGroup;
        c.widgetChild = widgetChild;
        c.widgetIndex = widgetIndex;
        c.dialogueText = dialogueText;
        c.drainsDialogue = drainsDialogue;
        c.dialogueOptions = dialogueOptions == null ? new ArrayList<>() : new ArrayList<>(dialogueOptions);
        c.spellName = spellName;
        c.prayerName = prayerName;
        c.waitCondition = waitCondition;
        c.conditionItemName = conditionItemName;
        c.conditionItemId = conditionItemId;
        c.repeatCount = repeatCount;
        c.expectedGainedItem = expectedGainedItem;
        c.expectedEquippedItem = expectedEquippedItem;
        c.expectedPostX = expectedPostX;
        c.expectedPostY = expectedPostY;
        c.expectedPostPlane = expectedPostPlane;
        c.timeoutMs = timeoutMs;
        c.delayAfterMs = delayAfterMs;
        c.sourceTick = sourceTick;
        c.confidence = confidence;
        c.note = note;
        return c;
    }

    public boolean hasWorldAnchor()
    {
        return worldX > 0 && worldY > 0;
    }

    public String summaryText()
    {
        if (label != null && !label.trim().isEmpty())
        {
            return label.trim();
        }
        return type == null ? "Step" : type.getLabel();
    }
}
