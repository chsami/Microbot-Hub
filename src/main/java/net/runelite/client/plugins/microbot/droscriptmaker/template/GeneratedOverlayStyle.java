package net.runelite.client.plugins.microbot.droscriptmaker.template;

/**
 * Clean Microbot & DRO-styled overlay themes embedded inside generated standalone plugins.
 */
public enum GeneratedOverlayStyle
{
    DRO_BRASS("DRO Obsidian & Brass"),
    DRO_SLATE("DRO Classic Slate"),
    MICROBOT_DARK("Microbot Dark"),
    RUNELITE_STANDARD("RuneLite Standard");

    private final String displayName;

    GeneratedOverlayStyle(String displayName)
    {
        this.displayName = displayName;
    }

    @Override
    public String toString()
    {
        return displayName;
    }
}
