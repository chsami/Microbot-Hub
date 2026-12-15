package net.runelite.client.plugins.microbot.salamanders;

import net.runelite.client.config.*;

@ConfigInformation("<html>"
        + "Salamander script by Bee & TaF"
        + "<p>This plugin automates salamander hunting all over Gielinor.</p>\n"
        + "<p>Requirements:</p>\n"
        + "<ol>\n"
        + "    <li>Appropriate Hunter level for your chosen salamander type</li>\n"
        + "    <li>Net traps in bank or inventory</li>\n"
        + "</ol>\n"
        + "<p>Configure sleep timings and salamander type in the settings for optimal performance.</p>\n"
        + "<p>Use the overlay option to display trap status and hunter information on screen.</p>"
        + "</html>")
@ConfigGroup("Salamander")
public interface SalamanderConfig extends Config {

    @ConfigItem(
            position = 0,
            keyName = "salamanderHunting",
            name = "Salamander to hunt",
            description = "Select which salamander to hunt"
    )
    default SalamanderHunting salamanderHunting() {
        return SalamanderHunting.GREEN;
    }

    @ConfigItem(
            position = 1,
            keyName = "progressiveHunting",
            name = "Automatically select best salamander to hunt.",
            description = "This will override the selected salamander. Furthermore, it will move you to the next location when you meet the requirements."
    )
    default boolean progressiveHunting() {
        return false;
    }

    @ConfigItem(
            position = 2,
            keyName = "showOverlay",
            name = "Show Overlay",
            description = "Displays overlay with traps and status"
    )
    default boolean showOverlay() {
        return true;
    }

    @ConfigItem(
            position = 3,
            keyName = "withdrawNumber",
            name = "Number of net traps to withdraw",
            description = "Number of net traps to withdraw from bank. With no net traps in the bank, this many ropes and small fishing nets are withdrawn and combined into net traps"
    )
    @Range(
            min = 3,
            max = 13
    )
    default int withdrawNumber() {
        return 8;
    }

    @ConfigItem(
            position = 4,
            keyName = "MinSleepAfterCatch",
            name = "Min. Sleep After Trap Reset - Recommended minimum 7500ms",
            description = "Min sleep after resetting a trap (caught or failed)"
    )
    default int minSleepAfterCatch() {
        return 7500;
    }

    @ConfigItem(
            position = 5,
            keyName = "MaxSleepAfterCatch",
            name = "Max. Sleep After Trap Reset",
            description = "Max sleep after resetting a trap (caught or failed)"
    )
    default int maxSleepAfterCatch() {
        return 8400;
    }

    @ConfigItem(
            position = 6,
            keyName = "MinSleepAfterLay",
            name = "Min. Sleep After Lay - Recommended minimum 4000ms",
            description = "Min sleep after lay"
    )
    default int minSleepAfterLay() {
        return 4000;
    }

    @ConfigItem(
            position = 7,
            keyName = "MaxSleepAfterLay",
            name = "Max. Sleep After Lay",
            description = "Max sleep after lay"
    )
    default int maxSleepAfterLay() {
        return 5400;
    }


}