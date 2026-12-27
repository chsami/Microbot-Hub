package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * Clean Microbot / DRO-aligned overlay theme options for generated standalone plugins.
 */
public enum OverlayStyle
{
    DRO_BRASS("DRO Obsidian & Brass"),
    DRO_SLATE("DRO Classic Slate"),
    MICROBOT_DARK("Microbot Dark"),
    RUNELITE_STANDARD("RuneLite Standard");

    private final String displayName;

    OverlayStyle(String displayName)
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
