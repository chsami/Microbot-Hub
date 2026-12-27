package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * Simple one-dropdown humanization preset exposed in generated plugin configs.
 */
public enum HumanizationLevel
{
    NATURAL("Natural (Recommended)"),
    LIGHT("Light"),
    AFK_RELAXED("AFK Relaxed"),
    OFF("Off");

    private final String displayName;

    HumanizationLevel(String displayName)
    {
        this.displayName = displayName;
    }

    public String getDisplayName()
    {
        return displayName;
    }

    @Override
    public String toString()
    {
        return displayName;
    }
}
