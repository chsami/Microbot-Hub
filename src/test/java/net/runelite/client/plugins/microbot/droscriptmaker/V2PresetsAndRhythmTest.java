package net.runelite.client.plugins.microbot.droscriptmaker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.HumanRhythmExtractor;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.RecordingAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.JavaSourceGenerator;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.SettingsBlueprintAssembler;
import net.runelite.client.plugins.microbot.droscriptmaker.catalog.LocationCatalog;
import net.runelite.client.plugins.microbot.droscriptmaker.catalog.PresetBlockLibrary;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingReader;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.model.AnalysisResult;
import net.runelite.client.plugins.microbot.droscriptmaker.model.HumanRhythmProfile;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptArchetype;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class V2PresetsAndRhythmTest
{
    @TempDir
    Path tempDir;

    @Test
    void fourCoreAddInsCreateValidStepsAndCodeSnippets()
    {
        List<PresetBlockLibrary.PresetBlock> presets = PresetBlockLibrary.all();
        assertEquals(4, presets.size(), "Expected exactly 4 self-explanatory add-ins");

        for (PresetBlockLibrary.PresetBlock preset : presets)
        {
            ScriptStep step = preset.createStep();
            assertNotNull(step.type);
            assertFalse(step.summaryText().isEmpty());
            assertEquals("ADD-IN", step.sourceTag);
            String snippet = JavaSourceGenerator.renderStepSnippet(step);
            assertNotNull(snippet);
            assertFalse(snippet.trim().isEmpty(), "Empty code snippet for add-in " + preset.id);
        }
    }

    @Test
    void locationCatalogIncludesBanksAndMatchesNearestBankLocation()
    {
        assertTrue(LocationCatalog.allLocations().size() > 60);
        assertTrue(LocationCatalog.allBankChoices().contains("NEAREST"));
        assertTrue(LocationCatalog.allBankChoices().contains("GRAND_EXCHANGE"));
        assertTrue(LocationCatalog.allBankChoices().contains("VARROCK_WEST"));

        // Grand Exchange bank coords (3164, 3487, 0)
        String matched = LocationCatalog.matchNearestBankLocation(3164, 3487, 0, 18);
        assertEquals("GRAND_EXCHANGE", matched);
        assertEquals("Grand Exchange", LocationCatalog.formatBankName(matched));
    }

    @Test
    void settingsAssemblerWiresWornGearVsInventorySetupAutomatically()
    {
        // Case 1: Unchecked 'Use Inventory Setup' -> keeps worn gear, injects loot + auto-bank without Gear Up step
        ScriptBlueprint wornBp = baseCombatBlueprint();
        SettingsBlueprintAssembler.UserOptions wornOpt = new SettingsBlueprintAssembler.UserOptions();
        wornOpt.scriptName = "Green Dragons Worn";
        wornOpt.useInventorySetup = false;
        wornOpt.useNearestBank = true;
        wornOpt.useEfficientWalker = true;
        wornOpt.lootItemNames = "Dragon bones, Green dragonhide";
        wornOpt.autoBankWhenFull = true;

        SettingsBlueprintAssembler.apply(wornBp, wornOpt);
        assertFalse(wornBp.defaults.useInventorySetup);
        assertTrue(wornBp.onStartSteps.isEmpty(), "Worn gear mode must not inject Gear Up step");
        assertTrue(wornBp.stateMachine.hasLooting, "Configured loot items must activate live LOOT state");
        assertTrue(wornBp.stateMachine.hasBanking);
        assertEquals(1, wornBp.whenFullSteps.size());
        assertEquals(StepActionType.BANK_AT_LOCATION, wornBp.whenFullSteps.get(0).type);
        assertFalse(wornBp.whenFullSteps.get(0).reloadInventorySetupAtBank);

        // Case 2: Checked 'Use Inventory Setup' -> injects Start Gear Up + reloads setup at chosen bank
        ScriptBlueprint setupBp = baseCombatBlueprint();
        SettingsBlueprintAssembler.UserOptions setupOpt = new SettingsBlueprintAssembler.UserOptions();
        setupOpt.scriptName = "Green Dragons Setup";
        setupOpt.useInventorySetup = true;
        setupOpt.inventorySetupName = "Green Dragons";
        setupOpt.useNearestBank = false;
        setupOpt.bankLocation = BankLocation.FEROX_ENCLAVE;
        setupOpt.autoBankWhenFull = true;

        SettingsBlueprintAssembler.apply(setupBp, setupOpt);
        assertTrue(setupBp.defaults.useInventorySetup);
        assertEquals("Green Dragons", setupBp.defaults.inventorySetupName);
        assertFalse(setupBp.defaults.useNearestBank);
        assertEquals("FEROX_ENCLAVE", setupBp.defaults.bankLocationName);
        assertEquals(1, setupBp.onStartSteps.size());
        assertEquals(StepActionType.GEAR_UP_INVENTORY_SETUP, setupBp.onStartSteps.get(0).type);
        assertEquals(1, setupBp.whenFullSteps.size());
        assertTrue(setupBp.whenFullSteps.get(0).reloadInventorySetupAtBank);
    }

    @Test
    void addedBankTripKeepsToolsFoodAndPrayerPotions()
    {
        ScriptBlueprint bp = baseCombatBlueprint();
        bp.stateMachine.keepToolItems.add("Rune axe");
        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        opt.enableAutoEat = true;
        opt.foodName = "Shark";
        opt.enableAutoPrayer = true;

        SettingsBlueprintAssembler.apply(bp, opt);

        assertEquals(List.of("Rune axe", "Shark", "Prayer potion"), bp.whenFullSteps.get(0).keepItemNames);
    }

    @Test
    void powerDropRecordingKeepsDroppingInsteadOfBanking()
    {
        ScriptBlueprint bp = baseCombatBlueprint();
        bp.stateMachine.archetype = ScriptArchetype.GATHER_DROP;

        SettingsBlueprintAssembler.apply(bp, new SettingsBlueprintAssembler.UserOptions());

        assertFalse(bp.stateMachine.hasBanking);
        assertTrue(bp.whenFullSteps.isEmpty());
    }

    @Test
    void calibratesHumanRhythmAndDetectsGreenDragonsLootAndBank() throws IOException
    {
        Path dir = tempDir.resolve("green-dragons-clip");
        Files.createDirectories(dir);

        int invWidget = (149 << 16);
        List<String> events = List.of(
                "{\"type\":\"session_start\",\"tick\":1,\"sessionMs\":0}",
                "{\"type\":\"menu_click\",\"tick\":2,\"sessionMs\":600,\"option\":\"Drink\",\"target\":\"Extended antifire(4)\",\"action\":\"CC_OP\",\"param1\":" + invWidget + ",\"itemId\":11951,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":11951}}",
                "{\"type\":\"menu_click\",\"tick\":5,\"sessionMs\":2400,\"option\":\"Attack\",\"target\":\"Green dragon (level-79)\",\"action\":\"NPC_SECOND_OPTION\",\"identifier\":260,\"resolvedTarget\":{\"npc\":{\"id\":260,\"name\":\"Green dragon\",\"world\":{\"x\":2981,\"y\":3614,\"plane\":0}}}}",
                "{\"type\":\"mouse_exited_canvas\",\"tick\":8,\"sessionMs\":4800}",
                "{\"type\":\"menu_click\",\"tick\":14,\"sessionMs\":8400,\"option\":\"Take\",\"target\":\"Dragon bones\",\"action\":\"GROUND_ITEM_THIRD_OPTION\",\"identifier\":536,\"resolvedTarget\":{\"id\":536,\"itemName\":\"Dragon bones\",\"world\":{\"x\":2982,\"y\":3614,\"plane\":0}}}",
                "{\"type\":\"menu_click\",\"tick\":15,\"sessionMs\":9000,\"option\":\"Take\",\"target\":\"Green dragonhide\",\"action\":\"GROUND_ITEM_THIRD_OPTION\",\"identifier\":1753,\"resolvedTarget\":{\"id\":1753,\"itemName\":\"Green dragonhide\",\"world\":{\"x\":2982,\"y\":3614,\"plane\":0}}}",
                "{\"type\":\"menu_click\",\"tick\":20,\"sessionMs\":12000,\"option\":\"Bank\",\"target\":\"Bank booth\",\"action\":\"GAME_OBJECT_SECOND_OPTION\",\"identifier\":10355,\"resolvedTarget\":{\"id\":10355,\"world\":{\"x\":3164,\"y\":3487,\"plane\":0},\"objects\":[{\"id\":10355,\"name\":\"Bank booth\"}]}}",
                "{\"type\":\"menu_click\",\"tick\":21,\"sessionMs\":12600,\"option\":\"Deposit inventory\",\"target\":\"\",\"action\":\"CC_OP\",\"param1\":" + ((12 << 16) | 42) + ",\"resolvedTarget\":{\"widgetId\":" + ((12 << 16) | 42) + "}}",
                "{\"type\":\"stat_changed\",\"tick\":22,\"sessionMs\":13200,\"skill\":\"ATTACK\",\"xp\":50000,\"level\":65}",
                "{\"type\":\"stat_changed\",\"tick\":24,\"sessionMs\":14400,\"skill\":\"ATTACK\",\"xp\":50300,\"level\":65}",
                "{\"type\":\"session_stop\",\"tick\":25,\"sessionMs\":15000,\"droppedLines\":0,\"essentialRecordsLost\":0}"
        );
        List<String> ticks = List.of(
                "{\"type\":\"tick\",\"tick\":1,\"sessionMs\":0,\"player\":{\"world\":{\"x\":2981,\"y\":3614,\"plane\":0}},\"camera\":{\"pitch\":295,\"scale\":540},\"inventory\":[{\"slot\":0,\"id\":379,\"quantity\":10,\"name\":\"Lobster\"}],\"equipment\":[{\"slot\":3,\"id\":4151,\"quantity\":1,\"name\":\"Abyssal whip\"}],\"scene\":{\"instance\":false}}"
        );

        Files.writeString(dir.resolve("events.jsonl"), String.join("\n", events) + "\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("session.jsonl"), String.join("\n", ticks) + "\n", StandardCharsets.UTF_8);

        ParsedRecording parsed = DroRecordingReader.read(dir);
        assertEquals(1, parsed.mouseExitCount);
        assertTrue(parsed.startingEquipmentIds.contains(4151));

        HumanRhythmProfile rhythm = HumanRhythmExtractor.extract(parsed, "ATTACK");
        assertEquals(295, rhythm.preferredCameraPitch);
        assertEquals(540, rhythm.preferredCameraScale);
        assertTrue(rhythm.meanReactionMs >= 200 && rhythm.meanReactionMs <= 900);

        AnalysisResult result = RecordingAnalyzer.analyze(parsed, true, true, "droplugins", OverlayStyle.DRO_BRASS);
        assertEquals("Green Dragon Killer", result.blueprint.pluginName);
        assertEquals("GRAND_EXCHANGE", result.blueprint.detectedBankLocation);
        assertFalse(result.blueprint.defaults.useNearestBank);
        assertFalse(result.blueprint.defaults.useInventorySetup);
        assertTrue(result.blueprint.defaults.enableAutoPotions);
        assertTrue(result.blueprint.defaults.lootItemNames.contains("Dragon bones"));
        assertTrue(result.blueprint.defaults.lootItemNames.contains("Green dragonhide"));
    }

    private static ScriptBlueprint baseCombatBlueprint()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.pluginName = "Green Dragon Killer";
        ScriptStep atk = new ScriptStep();
        atk.id = "step_1";
        atk.type = StepActionType.INTERACT_NPC;
        atk.action = "Attack";
        atk.targetName = "Green dragon";
        atk.label = "Attack Green dragon";
        bp.steps.add(atk);
        return bp;
    }
}
