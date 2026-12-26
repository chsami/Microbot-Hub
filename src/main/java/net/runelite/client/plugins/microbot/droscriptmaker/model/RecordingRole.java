package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * Optional role assigned to each recording when stacking multiple [Dro] Recorder sessions.
 */
public enum RecordingRole
{
    AUTO("Auto-detect"),
    START_ONCE("Start once (setup)"),
    TRAVEL_TO_SPOT("Travel to spot"),
    ACTIVITY_LOOP("Activity loop"),
    BANK_AND_RETURN("Return & bank");

    private final String displayName;

    RecordingRole(String displayName)
    {
        this.displayName = displayName;
    }

    @Override
    public String toString()
    {
        return displayName;
    }
}
