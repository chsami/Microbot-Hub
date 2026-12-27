package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * Clean, zero-clutter default configuration values baked into the generated plugin's @ConfigGroup.
 */
public class ScriptConfigDefaults
{
    // Setup & Travel
    public boolean useInventorySetup = false; // false = use currently worn gear; true = equip & resupply with Inventory Setup
    public String inventorySetupName = "";
    public boolean useNearestBank = true;
    public String bankLocationName = "NEAREST";
    public boolean useEfficientWalker = true;
    public int loopLimit = 0; // 0 = infinite
    public boolean stopOnMissingSupplies = true;
    public boolean autoRunEnergy = true;

    // Survival & Loot
    public boolean enableAutoEat = false;
    public String foodName = "Lobster";
    public int eatAtHpPercent = 55;
    public boolean enableAutoPrayer = false;
    public String prayerPotionName = "Prayer potion";
    public int drinkPrayerAtPercent = 30;
    public boolean enableAutoPotions = false;
    public String lootItemNames = "";
    public int minLootGeValue = 2000;
    public int maxStepRetries = 4;

    // Humanization & Overlay (single clean dropdown, rich behavior under the hood)
    public HumanizationLevel humanizationLevel = HumanizationLevel.NATURAL;
    public String speedProfile = "NORMAL"; // kept for compatibility
    public int humanizeJitterMs = 120;
    public boolean showOverlay = true;
    public OverlayStyle overlayStyle = OverlayStyle.DRO_BRASS;
    public boolean showProgressBar = true;
    public boolean showXpTracker = true;
    public boolean showNextStep = true;
    public boolean showTargetTileOverlay = true;
}
