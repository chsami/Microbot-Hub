package net.runelite.client.plugins.microbot.droscriptmaker.catalog;

import java.util.List;
import java.util.function.Supplier;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptLane;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.droscriptmaker.model.WaitCondition;

/**
 * Only the 4 self-explanatory add-ins that complement a [Dro] Recorder loop.
 * Walking (Rs2Walker / Efficient Walker), banking, combat, skilling, eating,
 * and humanization are handled automatically from the recording itself.
 */
public final class PresetBlockLibrary
{
    public static final class PresetBlock
    {
        public final String id;
        public final String title;
        public final String subtitle;
        public final ScriptLane defaultLane;
        private final Supplier<ScriptStep> factory;

        PresetBlock(String id, String title, String subtitle, ScriptLane defaultLane, Supplier<ScriptStep> factory)
        {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.defaultLane = defaultLane;
            this.factory = factory;
        }

        public ScriptStep createStep()
        {
            ScriptStep s = factory.get();
            s.sourceTag = "ADD-IN";
            s.enabled = true;
            return s;
        }
    }

    private static final List<PresetBlock> PRESETS = List.of(
            new PresetBlock(
                    "gear_up_setup",
                    "Gear Up (Inventory Setup)",
                    "Equip & load a saved Inventory Setup",
                    ScriptLane.BEFORE_START,
                    () ->
                    {
                        ScriptStep s = new ScriptStep();
                        s.type = StepActionType.GEAR_UP_INVENTORY_SETUP;
                        s.label = "Gear Up (Inventory Setup)";
                        s.bankLocationName = "NEAREST";
                        s.waitCondition = WaitCondition.NONE;
                        return s;
                    }),
            new PresetBlock(
                    "walk_to_location",
                    "Walk To Location",
                    "Uses Rs2Walker (or Efficient Walker)",
                    ScriptLane.BEFORE_START,
                    () ->
                    {
                        ScriptStep s = new ScriptStep();
                        s.type = StepActionType.WALK_TO;
                        s.label = "Walk To Location";
                        s.walkTolerance = 3;
                        s.waitCondition = WaitCondition.WAIT_UNTIL_NEAR_TILE;
                        return s;
                    }),
            new PresetBlock(
                    "bank_and_deposit",
                    "Bank At Location",
                    "Deposit loot & reload Inventory Setup",
                    ScriptLane.WHEN_FULL,
                    () ->
                    {
                        ScriptStep s = new ScriptStep();
                        s.type = StepActionType.BANK_AT_LOCATION;
                        s.label = "Bank At Nearest Bank";
                        s.bankLocationName = "NEAREST";
                        s.reloadInventorySetupAtBank = true;
                        s.waitCondition = WaitCondition.NONE;
                        return s;
                    }),
            new PresetBlock(
                    "loot_area",
                    "Loot Drops",
                    "Pick up bones, hides, or drops >= GP",
                    ScriptLane.MAIN_LOOP,
                    () ->
                    {
                        ScriptStep s = new ScriptStep();
                        s.type = StepActionType.LOOT_AREA;
                        s.label = "Loot Dragon bones, Green dragonhide";
                        s.lootItemNames = "Dragon bones, Green dragonhide";
                        s.minLootGeValue = 2000;
                        s.searchRadius = 12;
                        s.waitCondition = WaitCondition.NONE;
                        return s;
                    })
    );

    private PresetBlockLibrary()
    {
    }

    public static List<PresetBlock> all()
    {
        return PRESETS;
    }

    public static PresetBlock findById(String id)
    {
        for (PresetBlock b : PRESETS)
        {
            if (b.id.equals(id))
            {
                return b;
            }
        }
        return null;
    }
}
