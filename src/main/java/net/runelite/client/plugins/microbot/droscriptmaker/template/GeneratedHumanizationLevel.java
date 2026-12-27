package net.runelite.client.plugins.microbot.droscriptmaker.template;

/**
 * Simple one-dropdown humanization preset bundled inside every generated standalone JAR.
 */
public enum GeneratedHumanizationLevel
{
    NATURAL("Natural (Recommended)", 1.0, 1.0, 2),
    LIGHT("Light", 0.78, 0.35, 1),
    AFK_RELAXED("AFK Relaxed", 1.35, 1.35, 2),
    OFF("Off", 0.5, 0.0, 0);

    private final String displayName;
    private final double delayScale;
    private final double offscreenScale;
    private final int tileJitterRadius;

    GeneratedHumanizationLevel(String displayName, double delayScale, double offscreenScale, int tileJitterRadius)
    {
        this.displayName = displayName;
        this.delayScale = delayScale;
        this.offscreenScale = offscreenScale;
        this.tileJitterRadius = tileJitterRadius;
    }

    public double getDelayScale()
    {
        return delayScale;
    }

    public double getOffscreenScale()
    {
        return offscreenScale;
    }

    public int getTileJitterRadius()
    {
        return tileJitterRadius;
    }

    @Override
    public String toString()
    {
        return displayName;
    }
}
