package net.runelite.client.plugins.microbot.edgevillejewelryalcher;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;

@ConfigGroup("edgevillejewelryalcher")
public interface EdgevilleJewelryAlcherConfig extends Config {

    @Getter
    @RequiredArgsConstructor
    enum JewelryType {
        SAPPHIRE_AMULET(
                "Sapphire Amulet",
                ItemID.SAPPHIRE,
                "Sapphire",
                ItemID.UNSTRUNG_SAPPHIRE_AMULET,
                "Sapphire amulet (u)",
                ItemID.STRUNG_SAPPHIRE_AMULET,
                "Sapphire amulet",
                24,
                540
        ),
        EMERALD_AMULET(
                "Emerald Amulet",
                ItemID.EMERALD,
                "Emerald",
                ItemID.UNSTRUNG_EMERALD_AMULET,
                "Emerald amulet (u)",
                ItemID.STRUNG_EMERALD_AMULET,
                "Emerald amulet",
                31,
                765
        ),
        RUBY_AMULET(
                "Ruby Amulet",
                ItemID.RUBY,
                "Ruby",
                ItemID.UNSTRUNG_RUBY_AMULET,
                "Ruby amulet (u)",
                ItemID.STRUNG_RUBY_AMULET,
                "Ruby amulet",
                50,
                1215
        ),
        DIAMOND_AMULET(
                "Diamond Amulet",
                ItemID.DIAMOND,
                "Diamond",
                ItemID.UNSTRUNG_DIAMOND_AMULET,
                "Diamond amulet (u)",
                ItemID.STRUNG_DIAMOND_AMULET,
                "Diamond amulet",
                70,
                2115
        );

        private final String displayName;
        private final int cutGemId;
        private final String cutGemName;
        private final int unstrungAmuletId;
        private final String unstrungAmuletName;
        private final int strungAmuletId;
        private final String strungAmuletName;
        private final int craftingLevelRequired;
        private final int highAlchValue;

        public int getNotedStrungAmuletId() {
            return strungAmuletId + 1;
        }

        public String getCraftingWidgetName() {
            return strungAmuletName;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    @ConfigSection(
            name = "Jewelry & Mode",
            description = "Target amulet and completion behavior",
            position = 0
    )
    String generalSection = "generalSection";

    @ConfigSection(
            name = "Grand Exchange & Batch",
            description = "Automatic restocking, profit protection, and batch sizing settings",
            position = 1
    )
    String geSection = "geSection";

    @ConfigSection(
            name = "Humanized Delays",
            description = "Delay bounds between actions",
            position = 2
    )
    String delaySection = "delaySection";

    @ConfigItem(
            keyName = "jewelryType",
            name = "Jewelry Type",
            description = "Amulet tier to smelt, string, and alch/sell",
            position = 0,
            section = generalSection
    )
    default JewelryType jewelryType() {
        return JewelryType.RUBY_AMULET;
    }

    @ConfigItem(
            keyName = "alchFinished",
            name = "High Alch Finished",
            description = "If enabled, High Alchs finished strung amulets; otherwise sells them on the Grand Exchange",
            position = 1,
            section = generalSection
    )
    default boolean alchFinished() {
        return true;
    }

    @ConfigItem(
            keyName = "autoCalculateBatch",
            name = "Auto Calculate Batch",
            description = "Automatically calculates how many complete sets to buy based on available gold",
            position = 0,
            section = geSection
    )
    default boolean autoCalculateBatch() {
        return true;
    }

    @Range(min = 1, max = 20000)
    @ConfigItem(
            keyName = "manualBatchSize",
            name = "Manual Batch Size",
            description = "Fixed number of amulets per cycle when Auto Calculate Batch is disabled",
            position = 1,
            section = geSection
    )
    default int manualBatchSize() {
        return 200;
    }

    @Range(min = 0, max = 50)
    @ConfigItem(
            keyName = "geOverpayPercent",
            name = "GE Overpay (%)",
            description = "Extra percentage above base GE price to ensure instant purchases",
            position = 2,
            section = geSection
    )
    default int geOverpayPercent() {
        return 5;
    }

    @ConfigItem(
            keyName = "profitTarget",
            name = "Profit Target",
            description = "Select minimum net profit per amulet after deducting all material and rune costs (Low = faster GE fills, High = waits for cheaper gem dips)",
            position = 3,
            section = geSection
    )
    default ProfitTarget profitTarget() {
        return ProfitTarget.MEDIUM;
    }

    @ConfigItem(
            keyName = "enforceMinProfit",
            name = "Enforce Min Profit",
            description = "Caps the cut gem buy price to guarantee at least the selected profit target per amulet",
            position = 4,
            section = geSection
    )
    default boolean enforceMinProfit() {
        return true;
    }

    @ConfigItem(
            keyName = "autoStepDown",
            name = "Auto Step-Down Profit",
            description = "Automatically steps down Profit Target (High -> Medium -> Low) if a capped gem limit order gets no fills within the wait time",
            position = 5,
            section = geSection
    )
    default boolean autoStepDown() {
        return true;
    }

    @Range(min = 1, max = 60)
    @ConfigItem(
            keyName = "stepDownMinutes",
            name = "Step-Down Wait (min)",
            description = "Minutes with zero gem fills at the current cap before stepping down to the next lower Profit Target",
            position = 6,
            section = geSection
    )
    default int stepDownMinutes() {
        return 10;
    }

    @Range(min = 14, max = 2000)
    @ConfigItem(
            keyName = "maxBatchSize",
            name = "Max Batch Size",
            description = "Maximum number of amulets per cycle regardless of available GP to avoid oversized GE orders",
            position = 7,
            section = geSection
    )
    default int maxBatchSize() {
        return 500;
    }

    @Range(min = 600, max = 10000)
    @ConfigItem(
            keyName = "minDelayMs",
            name = "Min Delay (ms)",
            description = "Minimum humanized delay between actions in milliseconds",
            position = 0,
            section = delaySection
    )
    default int minDelayMs() {
        return 1800;
    }

    @Range(min = 600, max = 15000)
    @ConfigItem(
            keyName = "maxDelayMs",
            name = "Max Delay (ms)",
            description = "Maximum humanized delay between actions in milliseconds",
            position = 1,
            section = delaySection
    )
    default int maxDelayMs() {
        return 2600;
    }
}
