



package net.runelite.client.plugins.microbot.blastoisefurnace;

import net.runelite.client.config.*;
import net.runelite.client.plugins.microbot.blastoisefurnace.enums.Bars;

@ConfigGroup("blastoisefurnace")
@ConfigInformation("Must have Ice Gloves or smiths gloves (i) equiped<br /><br />If not doing gold bars coal bag is required. <br /><br /> Must have stamina and energy potions in bank<br /><br /> Handles Foreman for < 60 Smithing.<br /><br /> If doing gold bars you must have Goldsmiths Gauntlet and bank your coal bag<br /><br />At 60+ Smithing the script fills the coffer with 72,000 coins (1 hour). If BreakHandler is on, it fills enough to last until your next break (72,000 coins per hour, so 216,000 for 3 hours). Keep the coins in your bank or inventory. If you have too few, it keeps going until the coffer is empty, then stops.<br /><br />")
public interface BlastoiseFurnaceConfig extends Config {
    @ConfigSection(
            name = "Blast Furnace Settings",
            description = "Blast Furnace Settings",
            position = 0,
            closedByDefault = false
    )
    String bFSettingsSection = "bFSettings";

    default boolean useStamina() {
        return true;
    }


    @ConfigItem(
            keyName = "Bars",
            name = "Bars",
            description = "Bars",
            position = 1,
            section = "bFSettings"
    )
    default Bars getBars() {
        return Bars.STEEL_BAR;
    }
    @ConfigSection(
            name = "Credits",
            description = "Credits",
            position = 2,
            closedByDefault = false
    )
    String Credits = "Credits";
    @ConfigItem(
            keyName = "Credits",
            name = "Credits",
            description = "Credits",
            position = 3,
            section = "Credits"
    )
    default String Credits() {
        return "Created by: Fishy \n\nUpdated by: Acun, Wassuppzzz";
    }
}