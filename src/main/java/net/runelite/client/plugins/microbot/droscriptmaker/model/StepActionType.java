package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * High-level Microbot API action categories mapped from [Dro] Recorder sessions and everyday presets.
 */
public enum StepActionType
{
    // High-level preset blocks
    GEAR_UP_INVENTORY_SETUP("Gear Up (Setup)", "Setup", "Rs2InventorySetup.load"),
    BANK_AT_LOCATION("Bank & Deposit", "Bank", "EfficientWalker + Rs2Bank"),
    BANK_WITHDRAW_LIST("Withdraw Supplies", "Bank", "Rs2Bank.withdrawX"),
    LOOT_AREA("Loot Area", "Loot", "Rs2TileItemCache.pickup"),
    DRINK_POTION("Potions / Eat", "Supply", "Rs2Potion / Rs2Food"),
    SMART_TELEPORT("Teleport Out", "Travel", "Rs2Magic / Rs2Equipment"),
    HOP_WORLD_IF_CROWDED("Hop if Crowded", "Flow", "Rs2PlayerCache + Hop"),
    SAFE_BREAK_CHECKPOINT("Safe Break Point", "Flow", "BreakHandlerScript"),

    // Core Microbot API steps
    WALK_TO("Walk To", "Travel", "EfficientWalker / Rs2Walker"),
    BANK_OPEN("Open Bank", "Bank", "Rs2Bank.openBank"),
    BANK_DEPOSIT_ALL("Deposit All", "Bank", "Rs2Bank.depositAll"),
    BANK_DEPOSIT_ALL_EXCEPT("Deposit Except", "Bank", "Rs2Bank.depositAllExcept"),
    BANK_DEPOSIT_ITEM("Deposit Item", "Bank", "Rs2Bank.depositX/All"),
    BANK_DEPOSIT_EQUIPMENT("Deposit Worn", "Bank", "Rs2Bank.depositEquipment"),
    BANK_WITHDRAW("Withdraw Item", "Bank", "Rs2Bank.withdrawX/All"),
    BANK_CLOSE("Close Bank", "Bank", "Rs2Bank.closeBank"),
    DEPOSIT_BOX_OPEN("Open Deposit Box", "Bank", "Rs2DepositBox.openDepositBox"),
    DEPOSIT_BOX_DEPOSIT_ALL("Deposit Box All", "Bank", "Rs2DepositBox.depositAll"),
    DEPOSIT_BOX_CLOSE("Close Deposit Box", "Bank", "Rs2DepositBox.closeDepositBox"),
    INTERACT_OBJECT("Object", "World", "Rs2TileObjectCache.query().click"),
    USE_ITEM_ON_OBJECT("Item -> Object", "World", "Rs2Inventory.use + Object.click"),
    INTERACT_NPC("NPC", "NPC", "Rs2NpcCache.query().click"),
    USE_ITEM_ON_NPC("Item -> NPC", "NPC", "Rs2Inventory.use + NPC.click"),
    LOOT_GROUND_ITEM("Loot Item", "Loot", "Rs2TileItemCache.query().pickup"),
    INVENTORY_INTERACT("Inventory", "Item", "Rs2Inventory.interact"),
    INVENTORY_DROP("Drop Item", "Item", "Rs2Inventory.drop"),
    INVENTORY_DROP_ALL("Drop All", "Item", "Rs2Inventory.dropAll"),
    COMBINE_ITEMS("Combine Items", "Item", "Rs2Inventory.combine"),
    MAKE_ALL_DIALOG("Make / Produce", "Craft", "Rs2Widget / Rs2Keyboard.SPACE"),
    DIALOGUE_CONTINUE("Dialogue Next", "Chat", "Rs2Dialogue.clickContinue"),
    DIALOGUE_OPTION("Dialogue Option", "Chat", "Rs2Dialogue.clickOption"),
    CAST_SPELL("Cast Spell", "Magic", "Rs2Magic.cast"),
    ALCH_ITEM("High/Low Alch", "Magic", "Rs2Magic.alch"),
    CAST_SPELL_ON_ITEM("Spell -> Item", "Magic", "Rs2Magic.castOn"),
    CAST_SPELL_ON_NPC("Spell -> NPC", "Magic", "Rs2Magic.castOn"),
    TOGGLE_PRAYER("Prayer", "Prayer", "Rs2Prayer.toggle"),
    TOGGLE_QUICK_PRAYER("Quick Prayers", "Prayer", "Rs2Prayer.toggleQuickPrayer"),
    EQUIPMENT_INTERACT("Equipment", "Gear", "Rs2Equipment.interact"),
    WIDGET_CLICK("Widget Click", "UI", "Rs2Widget.clickWidget"),
    WAIT("Wait / Pause", "Flow", "Global.sleep");

    private final String label;
    private final String category;
    private final String apiHint;

    StepActionType(String label, String category, String apiHint)
    {
        this.label = label;
        this.category = category;
        this.apiHint = apiHint;
    }

    public String getLabel()
    {
        return label;
    }

    public String getCategory()
    {
        return category;
    }

    public String getApiHint()
    {
        return apiHint;
    }
}
