package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * The three plain-English parts of a script.
 */
public enum ScriptLane
{
    BEFORE_START("Start", "Runs once when turned on"),
    MAIN_LOOP("Loop", "Your recording — repeats"),
    WHEN_FULL("Bank Trip", "Runs when full or out of food");

    private final String title;
    private final String subtitle;

    ScriptLane(String title, String subtitle)
    {
        this.title = title;
        this.subtitle = subtitle;
    }

    public String getTitle()
    {
        return title;
    }

    public String getSubtitle()
    {
        return subtitle;
    }
}
