package net.runelite.client.plugins.microbot.hellrathunter;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigInformation;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

@ConfigGroup("sm_hellrathunter")
@ConfigInformation("Start near Edgeville with your cat and raw karambwanji in your bank or ready to use. Requires completion of the Evil Dave subquest.")
public interface HellratHunterConfig extends Config
{
    enum Spice
    {
        RED("Red", ItemID.HUNDRED_DAVE_SPICE_RED_4),
        ORANGE("Orange", ItemID.HUNDRED_DAVE_SPICE_ORANGE_4),
        YELLOW("Yellow", ItemID.HUNDRED_DAVE_SPICE_YELLOW_4),
        BROWN("Brown", ItemID.HUNDRED_DAVE_SPICE_BROWN_4);

        final String label;
        final int rewardId;

        Spice(String label, int rewardId)
        {
            this.label = label;
            this.rewardId = rewardId;
        }
    }

    enum Pen
    {
        NORTH("Red (N)", 3078, 9899),
        NORTHWEST("Orange (NW)", 3072, 9896),
        SOUTHWEST("Yellow (SW)", 3073, 9882),
        SOUTH("Brown (S)", 3082, 9878);

        final WorldPoint curtain;
        private final String label;

        Pen(String label, int x, int y)
        {
            this.label = label;
            curtain = new WorldPoint(x, y, 0);
        }

        @Override
        public String toString()
        {
            return label;
        }
    }

    enum CatType
    {
        CAT("Cat", 6),
        HELLCAT("Hellcat", 6),
        WILY("Wily", 12),
        OVERGROWN("Overgrown", 10),
        LAZY("Lazy", 14);

        private final String label;
        final int maxHitpoints;

        CatType(String label, int maxHitpoints)
        {
            this.label = label;
            this.maxHitpoints = maxHitpoints;
        }

        boolean matches(String name)
        {
            if (name == null)
            {
                return false;
            }
            String normalized = name.replace("-", "").replace(" ", "");
            return label.equalsIgnoreCase(normalized)
                || (label + "cat").equalsIgnoreCase(normalized)
                || (label + "hellcat").equalsIgnoreCase(normalized);
        }

        boolean matchesItem(int id)
        {
            switch (this)
            {
                case CAT:
                    return id >= ItemID.GROWNCATOBJECT && id <= ItemID.GROWNCATOBJECT_BLUEGREY;
                case HELLCAT:
                    return id == ItemID.GROWNCATOBJECT_HELL;
                case WILY:
                    return id == ItemID.WILEYCATOBJECT_HELL
                        || (id >= ItemID.WILEYCATOBJECT_LIGHT && id <= ItemID.WILEYCATOBJECT_BLUEGREY);
                case OVERGROWN:
                    return id == ItemID.OVERGROWNCATOBJECT_HELL
                        || (id >= ItemID.OVERGROWNCATOBJECT && id <= ItemID.OVERGROWNCATOBJECT_BLUEGREY);
                case LAZY:
                    return id == ItemID.LAZYCATOBJECT_HELL
                        || (id >= ItemID.LAZYCATOBJECT_LIGHT && id <= ItemID.LAZYCATOBJECT_BLUEGREY);
                default:
                    return false;
            }
        }

        @Override
        public String toString()
        {
            return label;
        }
    }

    @ConfigItem(keyName = "pen", name = "Pen", description = "Which Behemoth curtain to use", position = 0)
    default Pen pen()
    {
        return Pen.NORTH;
    }

    @ConfigItem(keyName = "catType", name = "Cat type", description = "Match your follower. Wily, Overgrown, and Lazy include their hellcat variants.", position = 1)
    default CatType catType()
    {
        return CatType.HELLCAT;
    }

    @ConfigItem(keyName = "singleFight", name = "One fight",
        description = "Turn on during a run to stop after the next spice. At startup, a spice target takes priority.", position = 2)
    default boolean singleFight()
    {
        return false;
    }

    @Range(min = 0)
    @ConfigItem(keyName = "targetSpices", name = "Target spices",
        description = "Bank and stop after collecting this many four-dose spices this run. 0 means no target.", position = 3)
    default int targetSpices()
    {
        return 0;
    }
}
