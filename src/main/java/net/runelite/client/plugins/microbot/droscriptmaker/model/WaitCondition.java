package net.runelite.client.plugins.microbot.droscriptmaker.model;

/**
 * Post-action completion and loop-repeat semantics inferred from recorded ticks.
 */
public enum WaitCondition
{
    NONE("No wait (short human delay)"),
    WAIT_WHILE_ANIMATING("Wait while animating / busy"),
    WAIT_FOR_INVENTORY_CHANGE("Wait until inventory changes"),
    WAIT_FOR_BANK_OPEN("Wait until bank opens"),
    WAIT_FOR_BANK_CLOSED("Wait until bank closes"),
    WAIT_FOR_DIALOGUE("Wait for dialogue / make menu"),
    WAIT_UNTIL_NEAR_TILE("Wait until at destination"),
    WAIT_FOR_PLANE_CHANGE("Wait for floor / area change"),
    REPEAT_UNTIL_INVENTORY_FULL("Repeat until inventory is full"),
    REPEAT_UNTIL_ITEM_DEPLETED("Repeat until input item depleted"),
    WAIT_FOR_COMBAT_END("Wait until combat target dies"),
    FIXED_DELAY("Fixed delay (ms)");

    private final String description;

    WaitCondition(String description)
    {
        this.description = description;
    }

    public String getDescription()
    {
        return description;
    }
}
