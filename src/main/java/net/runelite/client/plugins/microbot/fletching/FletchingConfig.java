package net.runelite.client.plugins.microbot.fletching;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.plugins.microbot.fletching.enums.FletchingItem;
import net.runelite.client.plugins.microbot.fletching.enums.FletchingMaterial;
import net.runelite.client.plugins.microbot.fletching.enums.FletchingMode;

@ConfigGroup(FletchingConfig.GROUP)
public interface FletchingConfig extends Config {

    String GROUP = "Fletching";

    @ConfigItem(
            keyName = "guide",
            name = "How to use",
            description = "How to use this plugin",
            position = 1
    )
    default String GUIDE() {
        return "Start the script at any bank (grand exchange preferably)\n" +
                "Make sure to have a bank and all the logs in your bank";
    }

    @ConfigSection(
            name = "General",
            description = "General",
            position = 0,
            closedByDefault = false
    )
    String generalSection = "general";

    @ConfigItem(
            keyName = "Mode",
            name = "Mode",
            description = "Choose your mode of fletching. You can change this while the script is running: it finishes the current inventory first, then switches and deposits your inventory on the next bank trip.",
            position = 0,
            section = generalSection
    )
    default FletchingMode fletchingMode()
    {
        return FletchingMode.UNSTRUNG;
    }
    @ConfigItem(
            keyName = "Material",
            name = "Material",
            description = "Choose your material",
            position = 1,
            section = generalSection
    )
    default FletchingMaterial fletchingMaterial()
    {
        return FletchingMaterial.LOG;
    }
    @ConfigItem(
            keyName = "Item",
            name = "Item",
            description = "Choose your item",
            position = 2,
            section = generalSection
    )
    default FletchingItem fletchingItem()
    {
        return FletchingItem.SHORT;
    }
    @ConfigItem(
            keyName = "UseBowStringSpool",
            name = "Use bow string spool",
            description = "Stringing modes only: if a bow string spool with string on it is in your bank or inventory, string 27 bows per trip with it instead of 14 bow strings. An empty spool is refilled from your banked bow strings. Turn off to always use loose bow strings.",
            position = 3,
            section = generalSection
    )
    default boolean useBowStringSpool()
    {
        return true;
    }
    @ConfigSection(
            name = "Antiban",
            description = "Configure antiban measures",
            position = 1,
            closedByDefault = false
    )
    String antibanSection = "antiban";
    @ConfigItem(
            keyName = "Afk",
            name = "Afk randomly",
            description = "Randomy afks between 3 and 60 seconds",
            position = 0,
            section = antibanSection
    )
    default boolean Afk()
    {
        return false;
    }
}
