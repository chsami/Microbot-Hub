package net.runelite.client.plugins.microbot.droscriptmaker.builder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.SpellAndPrayerCatalog;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.WaitCondition;

/**
 * Generates clean, human-readable 3-phase Microbot Java source files matching the blueprint.
 */
public final class JavaSourceGenerator
{
    private JavaSourceGenerator()
    {
    }

    public static Map<String, String> generateAll(ScriptBlueprint bp)
    {
        String slug = SlugUtil.toPackageSlug(bp.pluginName);
        String prefix = SlugUtil.toClassPrefix(bp.pluginName);
        String pkg = "net.runelite.client.plugins.microbot.generated." + slug;

        Map<String, String> files = new LinkedHashMap<>();
        files.put(prefix + "Plugin.java", generatePluginSource(pkg, prefix, bp));
        files.put(prefix + "Config.java", generateConfigSource(pkg, slug, prefix, bp));
        files.put(prefix + "Script.java", generateScriptSource(pkg, prefix, bp));
        files.put(prefix + "Overlay.java", generateOverlaySource(pkg, prefix, bp));
        return files;
    }

    private static String generatePluginSource(String pkg, String prefix, ScriptBlueprint bp)
    {
        StringBuilder tags = new StringBuilder();
        List<String> tagList = bp.tags;
        for (int i = 0; i < tagList.size(); i++)
        {
            if (i > 0) tags.append(", ");
            tags.append('"').append(esc(tagList.get(i))).append('"');
        }
        return "package " + pkg + ";\n\n"
                + "import com.google.inject.Provides;\n"
                + "import javax.inject.Inject;\n"
                + "import net.runelite.client.config.ConfigManager;\n"
                + "import net.runelite.client.plugins.Plugin;\n"
                + "import net.runelite.client.plugins.PluginDescriptor;\n"
                + "import net.runelite.client.ui.overlay.OverlayManager;\n\n"
                + "@PluginDescriptor(\n"
                + "    name = \"" + esc(bp.fullDisplayName()) + "\",\n"
                + "    description = \"" + esc(bp.description) + "\",\n"
                + "    authors = {\"" + esc(bp.author) + "\"},\n"
                + "    version = \"" + esc(SlugUtil.sanitizeVersion(bp.version)) + "\",\n"
                + "    minClientVersion = \"" + esc(bp.minClientVersion) + "\",\n"
                + "    tags = {" + tags + "},\n"
                + "    enabledByDefault = false,\n"
                + "    isExternal = true\n"
                + ")\n"
                + "public class " + prefix + "Plugin extends Plugin\n"
                + "{\n"
                + "    @Inject private " + prefix + "Config config;\n"
                + "    @Inject private OverlayManager overlayManager;\n"
                + "    @Inject private " + prefix + "Overlay overlay;\n"
                + "    @Inject private " + prefix + "Script script;\n\n"
                + "    @Provides\n"
                + "    " + prefix + "Config provideConfig(ConfigManager configManager)\n"
                + "    {\n"
                + "        return configManager.getConfig(" + prefix + "Config.class);\n"
                + "    }\n\n"
                + "    @Override\n"
                + "    protected void startUp()\n"
                + "    {\n"
                + "        overlayManager.add(overlay);\n"
                + "        script.run(config);\n"
                + "    }\n\n"
                + "    @Override\n"
                + "    protected void shutDown()\n"
                + "    {\n"
                + "        script.shutdown();\n"
                + "        overlayManager.remove(overlay);\n"
                + "    }\n"
                + "}\n";
    }

    private static String generateConfigSource(String pkg, String slug, String prefix, ScriptBlueprint bp)
    {
        String bankEnum = bp.defaults.bankLocationName == null || "NEAREST".equalsIgnoreCase(bp.defaults.bankLocationName)
                ? "GRAND_EXCHANGE" : bp.defaults.bankLocationName;
        return "package " + pkg + ";\n\n"
                + "import net.runelite.client.config.*;\n"
                + "import net.runelite.client.plugins.microbot.inventorysetups.InventorySetup;\n"
                + "import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;\n\n"
                + "@ConfigGroup(\"sm_" + slug + "\")\n"
                + "@ConfigInformation(\"<b>" + esc(bp.fullDisplayName()) + "</b><br>" + esc(bp.description) + "\")\n"
                + "public interface " + prefix + "Config extends Config\n"
                + "{\n"
                + "    @ConfigItem(keyName = \"useInventorySetup\", name = \"Use Inventory Setup\", description = \"Checked = gear up & resupply with Inventory Setup. Unchecked = use worn gear.\", position = 0)\n"
                + "    default boolean useInventorySetup() { return " + bp.defaults.useInventorySetup + "; }\n\n"
                + "    @ConfigItem(keyName = \"inventorySetup\", name = \"Inventory Setup\", description = \"Saved Inventory Setup\", position = 1)\n"
                + "    default InventorySetup inventorySetup() { return null; }\n\n"
                + "    @ConfigItem(keyName = \"useNearestBank\", name = \"Use nearest bank\", description = \"Automatically use nearest bank\", position = 2)\n"
                + "    default boolean useNearestBank() { return " + bp.defaults.useNearestBank + "; }\n\n"
                + "    @ConfigItem(keyName = \"bankLocation\", name = \"Bank\", description = \"Specific bank when nearest bank is unchecked\", position = 3)\n"
                + "    default BankLocation bankLocation() { return BankLocation." + bankEnum + "; }\n\n"
                + "    @ConfigItem(keyName = \"useEfficientWalker\", name = \"Use Efficient Walker\", description = \"Use [Dro] Efficient Walker if installed; Rs2Walker fallback\", position = 4)\n"
                + "    default boolean useEfficientWalker() { return " + bp.defaults.useEfficientWalker + "; }\n\n"
                + "    @ConfigItem(keyName = \"enableAutoEat\", name = \"Eat food\", description = \"Eat below HP threshold\", position = 5)\n"
                + "    default boolean enableAutoEat() { return " + bp.defaults.enableAutoEat + "; }\n\n"
                + "    @ConfigItem(keyName = \"foodName\", name = \"Food name\", description = \"Food to eat\", position = 6)\n"
                + "    default String foodName() { return \"" + esc(bp.defaults.foodName) + "\"; }\n\n"
                + "    @ConfigItem(keyName = \"lootItemNames\", name = \"Loot items\", description = \"Items to loot\", position = 7)\n"
                + "    default String lootItemNames() { return \"" + esc(bp.defaults.lootItemNames) + "\"; }\n"
                + "}\n";
    }

    private static String generateScriptSource(String pkg, String prefix, ScriptBlueprint bp)
    {
        StringBuilder sb = new StringBuilder();
        sb.append("package ").append(pkg).append(";\n\n");
        sb.append("import net.runelite.api.coords.WorldPoint;\n");
        sb.append("import net.runelite.client.plugins.microbot.Microbot;\n");
        sb.append("import net.runelite.client.plugins.microbot.Script;\n");
        sb.append("import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;\n");
        sb.append("import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;\n");
        sb.append("import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;\n");
        sb.append("import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;\n");
        sb.append("import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;\n\n");
        sb.append("/**\n * Condition-driven State Machine (")
                .append(bp.stateMachine == null ? "SEQUENTIAL_ROUTE" : bp.stateMachine.archetype.getLabel())
                .append(") generated by [Dro] Script Maker (").append(esc(bp.sourceRecordingName)).append(").\n */\n");
        sb.append("public class ").append(prefix).append("Script extends Script\n{\n");
        sb.append("    public enum State { GEAR_UP, START_ONCE, RETURN_TO_BANK, BANK_AND_RESUPPLY, TRAVEL_TO_WORK, LOOT, DROP_INVENTORY, WORK }\n\n");

        appendPhaseMethod(sb, "runBeforeStarting", bp.onStartSteps);
        appendPhaseMethod(sb, "runTravelToWork", bp.stateMachine == null ? List.of() : bp.stateMachine.travelToWorkSteps);
        appendPhaseMethod(sb, "runMainLoop", bp.steps);
        appendPhaseMethod(sb, "runReturnToBank", bp.stateMachine == null ? List.of() : bp.stateMachine.returnToBankSteps);
        appendPhaseMethod(sb, "runWhenFullOrLowSupplies", bp.stateMachine != null && !bp.stateMachine.bankSteps.isEmpty()
                ? bp.stateMachine.bankSteps : bp.whenFullSteps);

        sb.append("}\n");
        return sb.toString();
    }

    private static void appendPhaseMethod(StringBuilder sb, String methodName, List<ScriptStep> list)
    {
        sb.append("    private void ").append(methodName).append("()\n    {\n");
        if (list == null || list.isEmpty())
        {
            sb.append("        // (No steps configured in this phase)\n");
        }
        else
        {
            int n = 1;
            for (ScriptStep step : list)
            {
                if (step == null || !step.enabled) continue;
                sb.append("        // ").append(n++).append(". ").append(step.summaryText());
                if (step.expectedGainedItem != null && !step.expectedGainedItem.isEmpty())
                {
                    sb.append(" [skip if has ").append(esc(step.expectedGainedItem)).append("]");
                }
                else if (step.expectedEquippedItem != null && !step.expectedEquippedItem.isEmpty())
                {
                    sb.append(" [skip if wearing ").append(esc(step.expectedEquippedItem)).append("]");
                }
                sb.append("\n");
                sb.append("        ").append(renderStepSnippet(step)).append("\n");
                if (step.drainsDialogue || (step.dialogueOptions != null && !step.dialogueOptions.isEmpty()))
                {
                    sb.append("        // Drain dialogue");
                    if (step.dialogueOptions != null && !step.dialogueOptions.isEmpty())
                    {
                        sb.append(" -> options: ").append(joinQuoted(step.dialogueOptions));
                    }
                    sb.append("\n");
                }
                if (step.waitCondition != null && step.waitCondition != WaitCondition.NONE)
                {
                    sb.append("        // Wait: ").append(step.waitCondition.getDescription()).append("\n");
                }
            }
        }
        sb.append("    }\n\n");
    }

    private static String generateOverlaySource(String pkg, String prefix, ScriptBlueprint bp)
    {
        return "package " + pkg + ";\n\n"
                + "import java.awt.Dimension;\n"
                + "import java.awt.Graphics2D;\n"
                + "import javax.inject.Inject;\n"
                + "import net.runelite.client.ui.overlay.OverlayPanel;\n"
                + "import net.runelite.client.ui.overlay.components.TitleComponent;\n\n"
                + "public class " + prefix + "Overlay extends OverlayPanel\n"
                + "{\n"
                + "    private final " + prefix + "Config config;\n\n"
                + "    @Inject\n"
                + "    public " + prefix + "Overlay(" + prefix + "Plugin plugin, " + prefix + "Config config)\n"
                + "    {\n"
                + "        super(plugin);\n"
                + "        this.config = config;\n"
                + "    }\n\n"
                + "    @Override\n"
                + "    public Dimension render(Graphics2D graphics)\n"
                + "    {\n"
                + "        panelComponent.getChildren().add(TitleComponent.builder().text(\"" + esc(bp.pluginName) + "\").build());\n"
                + "        return super.render(graphics);\n"
                + "    }\n"
                + "}\n";
    }

    public static String renderStepSnippet(ScriptStep s)
    {
        if (s == null || s.type == null) return "sleep(400);";
        switch (s.type)
        {
            case GEAR_UP_INVENTORY_SETUP:
                return "new Rs2InventorySetup(\"" + esc(s.inventorySetupName) + "\", mainScheduledFuture).loadEquipment(); /* + loadInventory() */";
            case BANK_AT_LOCATION:
                return "/* EfficientWalker -> */ Rs2Bank.walkToBankAndUseBank(); Rs2Bank.depositAll();";
            case BANK_WITHDRAW_LIST:
                return "/* Withdraw recipe: " + esc(s.withdrawRecipe) + " */ Rs2Bank.openBank();";
            case LOOT_AREA:
                return "Microbot.getRs2TileItemCache().query().within(" + s.searchRadius + ").nearest().pickup(); // " + esc(s.lootItemNames);
            case DRINK_POTION:
                return "/* Rs2Potion(" + esc(s.potionType) + ") -> */ Rs2Inventory.interact(\"" + esc(s.potionType) + "\", \"Drink\");";
            case SMART_TELEPORT:
                return "/* Teleport: " + esc(s.teleportTarget) + " -> " + esc(s.teleportAction) + " */";
            case HOP_WORLD_IF_CROWDED:
                return "if (Microbot.getRs2PlayerCache().query().within(" + s.searchRadius + ").count() >= " + s.maxPlayersNearby + ") Microbot.hopToWorld(Login.getRandomWorld(true));";
            case SAFE_BREAK_CHECKPOINT:
                return "BreakHandlerScript.setLockState(false);";
            case WALK_TO:
                return "/* EfficientWalker / */ Rs2Walker.walkTo(new WorldPoint(" + s.worldX + ", " + s.worldY + ", " + s.worldPlane + "), " + s.walkTolerance + ");";
            case BANK_OPEN:
                return "Rs2Bank.openBank();";
            case BANK_DEPOSIT_ALL:
                return "Rs2Bank.depositAll();";
            case BANK_DEPOSIT_ALL_EXCEPT:
                return "Rs2Bank.depositAllExcept(" + joinQuoted(s.keepItemNames) + ");";
            case BANK_DEPOSIT_EQUIPMENT:
                return "Rs2Bank.depositEquipment();";
            case BANK_DEPOSIT_ITEM:
                if (s.quantity == -1) return "Rs2Bank.depositAll(\"" + esc(s.targetName) + "\");";
                if (s.quantity == 1) return "Rs2Bank.depositOne(\"" + esc(s.targetName) + "\");";
                return "Rs2Bank.depositX(\"" + esc(s.targetName) + "\", " + s.quantity + ");";
            case BANK_WITHDRAW:
                if (s.quantity == -1) return "Rs2Bank.withdrawAll(\"" + esc(s.targetName) + "\");";
                if (s.quantity == -2) return "Rs2Bank.withdrawAllButOne(\"" + esc(s.targetName) + "\");";
                if (s.quantity == 1) return "Rs2Bank.withdrawOne(\"" + esc(s.targetName) + "\");";
                return "Rs2Bank.withdrawX(\"" + esc(s.targetName) + "\", " + s.quantity + ");";
            case BANK_CLOSE:
                return "Rs2Bank.closeBank();";
            case DEPOSIT_BOX_OPEN:
                return "Rs2DepositBox.openDepositBox();";
            case DEPOSIT_BOX_DEPOSIT_ALL:
                return "Rs2DepositBox.depositAll();";
            case DEPOSIT_BOX_CLOSE:
                return "Rs2DepositBox.closeDepositBox();";
            case INTERACT_OBJECT:
                return "Microbot.getRs2TileObjectCache().query().withName(\"" + esc(s.targetName) + "\").nearest().click(\"" + esc(s.action) + "\");";
            case USE_ITEM_ON_OBJECT:
                return "Rs2Inventory.use(\"" + esc(s.secondaryItemName) + "\"); Microbot.getRs2TileObjectCache().query().withName(\"" + esc(s.targetName) + "\").nearest().click();";
            case INTERACT_NPC:
                return "Microbot.getRs2NpcCache().query().withName(\"" + esc(s.targetName) + "\").nearest().click(\"" + esc(s.action) + "\");";
            case USE_ITEM_ON_NPC:
                return "Rs2Inventory.use(\"" + esc(s.secondaryItemName) + "\"); Microbot.getRs2NpcCache().query().withName(\"" + esc(s.targetName) + "\").nearest().click();";
            case LOOT_GROUND_ITEM:
                return "Microbot.getRs2TileItemCache().query().withName(\"" + esc(s.targetName) + "\").nearest().pickup();";
            case INVENTORY_INTERACT:
                return "Rs2Inventory.interact(\"" + esc(s.targetName) + "\", \"" + esc(s.action) + "\");";
            case INVENTORY_DROP:
                return "Rs2Inventory.drop(\"" + esc(s.targetName) + "\");";
            case INVENTORY_DROP_ALL:
                return "Rs2Inventory.dropAll(\"" + esc(s.targetName) + "\");";
            case COMBINE_ITEMS:
                return "Rs2Inventory.combine(\"" + esc(s.targetName) + "\", \"" + esc(s.secondaryItemName) + "\");";
            case MAKE_ALL_DIALOG:
                return "Rs2Keyboard.keyPress(java.awt.event.KeyEvent.VK_SPACE);";
            case DIALOGUE_CONTINUE:
                return "Rs2Dialogue.clickContinue();";
            case DIALOGUE_OPTION:
                return s.dialogueText.isEmpty()
                        ? "Rs2Dialogue.keyPressForDialogueOption(" + s.widgetIndex + ");"
                        : "Rs2Dialogue.clickOption(\"" + esc(s.dialogueText) + "\");";
            case ALCH_ITEM:
                return "Rs2Magic.alch(\"" + esc(s.targetName) + "\");";
            case CAST_SPELL:
                return "Rs2Magic.cast(" + renderSpellRef(s.spellName) + ");";
            case CAST_SPELL_ON_ITEM:
                return "Rs2Magic.cast(" + renderSpellRef(s.spellName) + "); Rs2Inventory.interact(\"" + esc(s.targetName) + "\");";
            case CAST_SPELL_ON_NPC:
                return "Rs2Magic.cast(" + renderSpellRef(s.spellName) + "); Microbot.getRs2NpcCache().query().withName(\"" + esc(s.targetName) + "\").nearest().click();";
            case TOGGLE_PRAYER:
                return "Rs2Prayer.toggle(Rs2PrayerEnum." + esc(s.prayerName) + ", " + s.toggleOn + ");";
            case TOGGLE_QUICK_PRAYER:
                return "Rs2Prayer.toggleQuickPrayer(" + s.toggleOn + ");";
            case EQUIPMENT_INTERACT:
                return "Rs2Equipment.interact(\"" + esc(s.targetName) + "\", \"" + esc(s.action) + "\");";
            case WIDGET_CLICK:
                return "Rs2Widget.clickWidget(" + s.widgetGroup + ", " + s.widgetChild + ");";
            case WAIT:
            default:
                return "sleep(" + s.delayAfterMs + ");";
        }
    }

    private static String renderSpellRef(String spellName)
    {
        if (spellName == null || spellName.trim().isEmpty())
        {
            return "Rs2Spells.HIGH_LEVEL_ALCHEMY";
        }
        String normalized = spellName.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
        return (SpellAndPrayerCatalog.isCombatSpell(normalized) ? "Rs2CombatSpells." : "Rs2Spells.") + normalized;
    }

    private static String joinQuoted(List<String> list)
    {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++)
        {
            if (i > 0) sb.append(", ");
            sb.append('"').append(esc(list.get(i))).append('"');
        }
        return sb.toString();
    }

    private static String esc(String s)
    {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "");
    }
}
