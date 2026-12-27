package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * High-level runtime state machine archetype inferred from the recording(s).
 */
public enum ScriptArchetype
{
    COMBAT_LOOT_BANK("Combat, Loot & Bank"),
    GATHER_BANK("Gather & Bank"),
    GATHER_DROP("Gather & Power-Drop"),
    PROCESS_BANK("Process & Bank"),
    STAGE_PROGRESSION("Multi-Stage / Quest Progression"),
    SEQUENTIAL_ROUTE("Sequential Route");

    private final String label;

    ScriptArchetype(String label)
    {
        this.label = label;
    }

    public String getLabel()
    {
        return label;
    }
}
