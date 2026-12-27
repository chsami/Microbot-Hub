package net.runelite.client.plugins.microbot.droscriptmaker.template;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;

/**
 * Simple, plain-English Config panel relocated by ASM into every generated plugin JAR.
 * Intentionally omits @ConfigGroup here; AsmPluginJarBuilder synthesizes a unique
 * @ConfigGroup, @ConfigInformation, and tailored defaults at JAR build time.
 */
public interface GeneratedConfigTemplate extends Config
{
    @ConfigSection(
        name = "Setup",
        description = "Inventory Setup, Bank, and Walker settings.",
        position = 0
    )
    String setupSection = "setup";

    @ConfigSection(
        name = "Food & Loot",
        description = "Auto-eat, potions, and ground loot settings.",
        position = 1
    )
    String survivalSection = "survival";

    @ConfigSection(
        name = "General",
        description = "Mouse/timing humanization and status overlay.",
        position = 2
    )
    String generalSection = "general";

    // ---- Setup ----

    @ConfigItem(
        keyName = "useInventorySetup",
        name = "Use Inventory Setup",
        description = "Checked = gear up & resupply using the Inventory Setup below. Unchecked = use your currently worn gear.",
        position = 0,
        section = setupSection
    )
    default boolean useInventorySetup()
    {
        return false;
    }

    @ConfigItem(
        keyName = "inventorySetup",
        name = "Inventory Setup",
        description = "Saved Microbot Inventory Setup (only used when 'Use Inventory Setup' is checked).",
        position = 1,
        section = setupSection
    )
    default InventorySetup inventorySetup()
    {
        return null;
    }

    @ConfigItem(
        keyName = "inventorySetupFallback",
        name = "Default Setup Name",
        description = "Setup chosen in Script Maker (used if dropdown above is blank).",
        position = 2,
        section = setupSection,
        hidden = true
    )
    default String inventorySetupFallback()
    {
        return "";
    }

    @ConfigItem(
        keyName = "useNearestBank",
        name = "Use nearest bank",
        description = "Automatically use the nearest bank. Uncheck to force the specific Bank below.",
        position = 3,
        section = setupSection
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
        section = setupSection
    )
    default BankLocation bankLocation()
    {
        return BankLocation.GRAND_EXCHANGE;
    }

    @ConfigItem(
        keyName = "useEfficientWalker",
        name = "Use Efficient Walker",
        description = "Uses [Dro] Efficient Walker if installed; automatically uses built-in Rs2Walker otherwise.",
        position = 5,
        section = setupSection
    )
    default boolean useEfficientWalker()
    {
        return true;
    }

    @Range(min = 0, max = 100000)
    @ConfigItem(
        keyName = "loopLimit",
        name = "Stop after loops (0 = forever)",
        description = "Stop automatically after this many loops.",
        position = 6,
        section = setupSection
    )
    default int loopLimit()
    {
        return 0;
    }

    @ConfigItem(
        keyName = "stopOnMissingSupplies",
        name = "Stop if bank runs out",
        description = "Stop cleanly when required supplies run out.",
        position = 7,
        section = setupSection
    )
    default boolean stopOnMissingSupplies()
    {
        return true;
    }

    // ---- Food & Loot ----

    @ConfigItem(
        keyName = "enableAutoEat",
        name = "Eat food",
        description = "Automatically eat food below the HP percentage.",
        position = 0,
        section = survivalSection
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
        section = survivalSection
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
        section = survivalSection
    )
    default int eatAtHpPercent()
    {
        return 55;
    }

    @ConfigItem(
        keyName = "enableAutoPotions",
        name = "Drink potions",
        description = "Automatically drink antifire, boost, or stamina potions when needed.",
        position = 3,
        section = survivalSection
    )
    default boolean enableAutoPotions()
    {
        return false;
    }

    @ConfigItem(
        keyName = "enableAutoPrayer",
        name = "Drink prayer potions",
        description = "Drink prayer or super restore potions when prayer gets low.",
        position = 4,
        section = survivalSection
    )
    default boolean enableAutoPrayer()
    {
        return false;
    }

    @ConfigItem(
        keyName = "prayerPotionName",
        name = "Prayer potion",
        description = "Matches all doses (e.g. Prayer potion or Super restore).",
        position = 5,
        section = survivalSection,
        hidden = true
    )
    default String prayerPotionName()
    {
        return "Prayer potion";
    }

    @Range(min = 5, max = 90)
    @ConfigItem(
        keyName = "drinkPrayerAtPercent",
        name = "Drink prayer below %",
        description = "Drink prayer potion below this percentage.",
        position = 6,
        section = survivalSection
    )
    default int drinkPrayerAtPercent()
    {
        return 30;
    }

    @ConfigItem(
        keyName = "lootItemNames",
        name = "Loot items",
        description = "Comma-separated drops to pick up (e.g. Dragon bones, Green dragonhide).",
        position = 7,
        section = survivalSection
    )
    default String lootItemNames()
    {
        return "";
    }

    @Range(min = 0, max = 10000000)
    @ConfigItem(
        keyName = "minLootGeValue",
        name = "Loot anything worth (gp)",
        description = "Also pick up any drop worth at least this much (0 = named items only).",
        position = 8,
        section = survivalSection
    )
    default int minLootGeValue()
    {
        return 2000;
    }

    // ---- General ----

    @ConfigItem(
        keyName = "humanLikeBehavior",
        name = "Human-like mouse & timing",
        description = "Enables NaturalMouse, natural delays, off-screen idle rests, tile variation, and BreakHandler safety.",
        position = 0,
        section = generalSection
    )
    default boolean humanLikeBehavior()
    {
        return true;
    }

    @ConfigItem(
        keyName = "showOverlay",
        name = "Show overlay",
        description = "Display the compact status overlay.",
        position = 1,
        section = generalSection
    )
    default boolean showOverlay()
    {
        return true;
    }

    @ConfigItem(
        keyName = "overlayStyle",
        name = "Overlay style",
        description = "Visual style of the status overlay.",
        position = 2,
        section = generalSection,
        hidden = true
    )
    default GeneratedOverlayStyle overlayStyle()
    {
        return GeneratedOverlayStyle.DRO_BRASS;
    }

    @ConfigItem(
        keyName = "showTargetTileOverlay",
        name = "Highlight target tile",
        description = "Highlight the active target tile in the world.",
        position = 3,
        section = generalSection
    )
    default boolean showTargetTileOverlay()
    {
        return false;
    }
}
