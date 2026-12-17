package net.runelite.client.plugins.microbot.moonsofperil;

import net.runelite.client.config.*;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;

@ConfigGroup("perilousMoons")
@ConfigInformation("Check Guide on Discord \n-QoL plugin recommended as a backup (covers jaguar and clone phases) \n-Start with empty Inventory besides gear")
public interface MoonsOfPerilConfig extends Config {

    @ConfigSection(
            name     = "General",
            description = "Global settings for the plugin",
            position = 0
    )
    String generalSection = "General";

    @ConfigSection(
            name = "Resupply",
            description = "Configure your resupply settings at the end of each run",
            position = 1
    )
    String resupplySection = "Resupply Settings";

    @ConfigSection(
            name = "Eclipse Moon",
            description = "Eclipse Moon",
            position = 2
    )
    String eclipseMoonSection = "Eclipse Moon";

    @ConfigSection(
            name = "Blue Moon",
            description = "Blue Moon",
            position = 3
    )
    String blueMoonSection = "Blue Moon";

    @ConfigSection(
            name = "Blood Moon",
            description = "Blood Moon",
            position = 4
    )
    String bloodMoonSection = "Blood Moon";

    @ConfigSection(
            name = "Extra Options",
            description = "Additional options",
            position = 5
    )
    String ExtraOptionSection = "Extra Options";

    @ConfigItem(
            keyName  = "debugLogging",
            name     = "Debug logging",
            description = "Logs to the Microbot console",
            position = 0,
            section  = generalSection
    )
    default boolean debugLogging() { return false; }

    @ConfigItem(
            keyName  = "shutdownOnDeath",
            name     = "Shutdown on death",
            description = "Automatically stop the script after a death event",
            position = 1,
            section  = generalSection
    )
    default boolean shutdownOnDeath() { return false; }

    @ConfigItem(
            keyName  = "healthPercentage",
            name     = "Health % topup",
            description = "Eat when HP is below this % during the boss fight (not during the Blood Moon jaguar phase, only at the start of the Eclipse clone phase). Lower = more DPS, higher = safer. If no food is left below this %, the script leaves the fight through the Quick-escape stairs to restock.",
            position = 2,
            section  = generalSection
    )
    default int healthPercentage() { return 70; }

    @ConfigItem(
            keyName  = "prayerPercentage",
            name     = "Prayer % topup",
            description = "Drink a prayer or moonlight potion when prayer is below this % during the boss fight (not during the Blood Moon jaguar phase, only at the start of the Eclipse clone phase).",
            position = 2,
            section  = generalSection
    )
    default int prayerPercentage() { return 70; }

    @ConfigItem(
            keyName = "moonlightPotionsQuantum",
            name = "Moonlight Potions Resupply",
            description = "Choose how many moonlight potions to have in inventory post resupply",
            position = 0,
            section = resupplySection
    )
    default int moonlightPotionsQuantum()
    {
        return 4;
    }

    @ConfigItem(
            keyName = "moonlightPotionsMinimum",
            name = "Moonlight Potions Minimum",
            description = "The minimum moonlight potions to hold in inventory before bossing",
            position = 1,
            section = resupplySection
    )
    default int moonlightPotionsMinimum()
    {
        return 2;
    }

    @ConfigItem(
            keyName = "cookedBreamMinimum",
            name = "Cooked Bream Minimum",
            description = "The minimum cooked bream to hold in inventory before bossing",
            position = 2,
            section = resupplySection
    )
    default int cookedBreamMinimum()
    {
        return 10;
    }

    @ConfigItem(
            keyName  = "enableEclipse",
            name     = "Fight Eclipse Moon",
            description = "Untick to skip Eclipse Moon runs",
            position = 0,
            section  = eclipseMoonSection
    )
    default boolean enableEclipse() { return true; }

    @ConfigItem(
            keyName = "eclipseEquipmentNormal",
            name = "Eclipse - Normal Setup",
            description = "The InventorySetup to use during the Eclipse Moon normal attack sequence",
            position = 1,
            section = eclipseMoonSection
    )
    default InventorySetup eclipseEquipmentNormal()
    {
        return null;
    }

    @ConfigItem(
            keyName = "eclipseEquipmentClones",
            name = "Eclipse - Clones Setup",
            description = "The InventorySetup to use during the Eclipse Moon Clones attack sequence",
            position = 2,
            section = eclipseMoonSection
    )

    default InventorySetup eclipseEquipmentClones()
    {
        return null;
    }

    @ConfigItem(
            keyName  = "eclipseCloneRandomDelay",
            name     = "Eclipse Clones - Add Random Click Delay",
            description = "Tick to add a short random delay before each Eclipse clone parry click",
            position = 0,
            section  = ExtraOptionSection
    )
    default boolean enableEclipseRandomDelay() { return true; }

    @ConfigItem(
            keyName  = "enableBlue",
            name     = "Fight Blue Moon",
            description = "Untick to skip Blue Moon runs",
            position = 0,
            section  = blueMoonSection
    )
    default boolean enableBlue() { return true; }

    @ConfigItem(
            keyName = "blueEquipmentNormal",
            name = "Blue - Normal Setup",
            description = "The InventorySetup to use during the Blue Moon normal attack sequence",
            position = 1,
            section = blueMoonSection
    )
    default InventorySetup blueEquipmentNormal()
    {
        return null;
    }

    @ConfigItem(
            keyName = "blueIceDodge",
            name = "Ignore Glacier Special Event",
            description = "Enabling this will ignore interacting with the glacier event",
            position = 1,
            section = ExtraOptionSection
    )
    default boolean DisableGlacierDodge()
    {
        return true;
    }

    @ConfigItem(
            keyName  = "enableBlood",
            name     = "Fight Blood Moon",
            description = "Untick to skip Blood Moon runs",
            position = 0,
            section  = bloodMoonSection
    )
    default boolean enableBlood() { return true; }

    @ConfigItem(
            keyName = "bloodEquipmentNormal",
            name = "Blood - Normal Setup",
            description = "The InventorySetup to use during the Blood Moon normal attack sequence",
            position = 1,
            section = bloodMoonSection
    )
    default InventorySetup bloodEquipmentNormal()
    {
        return null;
    }

    @ConfigItem(
            keyName  = "bloodDisableGroundCancelClick",
            name     = "Blood Moon - Disable cancel clicks",
            description = "Tick to disable ground clicking to avoid attack cancellations which may not be needed",
            position = 2,
            section  = ExtraOptionSection
    )
    default boolean DisableGroundCancelClick() { return true; }


}
