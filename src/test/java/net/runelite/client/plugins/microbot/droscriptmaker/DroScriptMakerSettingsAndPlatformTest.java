package net.runelite.client.plugins.microbot.droscriptmaker;

import com.google.gson.Gson;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ExternalPluginsChanged;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.MicrobotApiMatcher;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.RecordingAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.SpellAndPrayerCatalog;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.UserInstructionAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.JavaSourceGenerator;
import net.runelite.client.plugins.microbot.droscriptmaker.builder.SettingsBlueprintAssembler;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingDiscovery;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.io.RecordedEvent;
import net.runelite.client.plugins.microbot.droscriptmaker.model.AnalysisResult;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingRole;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptArchetype;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.droscriptmaker.model.WaitCondition;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedBlueprintModels;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedDropSafety;
import net.runelite.client.plugins.microbot.droscriptmaker.template.GeneratedStepExecutor;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.*;

class DroScriptMakerSettingsAndPlatformTest
{
    @Test
    void settingsButtonsDispatchWhilePluginIsDisabledAndStopAfterUninstall()
    {
        EventBus bus = new EventBus();
        AtomicBoolean installed = new AtomicBoolean(true);
        AtomicBoolean edt = new AtomicBoolean(true);
        List<String> dispatched = new ArrayList<>();
        AtomicInteger uninstalledCalls = new AtomicInteger();

        var actions = new DroScriptMakerPlugin.SettingsActions(
                bus,
                installed::get,
                edt::get,
                dispatched::add,
                uninstalledCalls::incrementAndGet);
        bus.register(actions);

        bus.post(buttonEvent("selectRecording", "uuid-0", "uuid-1"));
        bus.post(buttonEvent("openRecordingsFolder", "uuid-0", "uuid-2"));
        bus.post(buttonEvent("useLatestRecording", "uuid-0", "uuid-3"));
        assertEquals(List.of("selectRecording", "openRecordingsFolder", "useLatestRecording"), dispatched);

        // Ignored events: startup defaults (oldValue == null), reset unset (newValue == null), unchanged, scoped, non-EDT
        bus.post(buttonEvent("openRecordingsFolder", null, "default-uuid"));
        bus.post(buttonEvent("openRecordingsFolder", "uuid-2", null));
        bus.post(buttonEvent("openRecordingsFolder", "uuid-2", "uuid-2"));
        ConfigChanged scoped = buttonEvent("openRecordingsFolder", "uuid-2", "uuid-3");
        scoped.setProfile("rsprofile.xyz");
        bus.post(scoped);
        edt.set(false);
        bus.post(buttonEvent("buildAndSideload", "uuid-0", "uuid-4"));
        assertEquals(3, dispatched.size());

        // Uninstall cleanly unregisters and disposes worker
        edt.set(true);
        installed.set(false);
        bus.post(new ExternalPluginsChanged());
        bus.post(buttonEvent("openBuildsFolder", "uuid-0", "uuid-5"));
        assertEquals(1, uninstalledCalls.get());
        assertEquals(3, dispatched.size());
    }

    @Test
    void normalizeSelectedRecordingPathMapsSessionFilesToSessionDirectory(@TempDir Path tempDir) throws IOException
    {
        Path sessionDir = tempDir.resolve("20261228-181152-080");
        Files.createDirectories(sessionDir);
        Path eventsGz = sessionDir.resolve("events.jsonl.gz");
        Path sessionGz = sessionDir.resolve("session.jsonl.gz");
        Files.write(eventsGz, new byte[]{1});
        Files.write(sessionGz, new byte[]{1});

        assertEquals(sessionDir.toAbsolutePath().normalize(),
                DroRecordingDiscovery.normalizeSelectedRecordingPath(eventsGz));
        assertEquals(sessionDir.toAbsolutePath().normalize(),
                DroRecordingDiscovery.normalizeSelectedRecordingPath(sessionGz));
        assertEquals(sessionDir.toAbsolutePath().normalize(),
                DroRecordingDiscovery.normalizeSelectedRecordingPath(sessionDir));

        // Standalone custom file outside a session directory stays as-is
        Path standalone = tempDir.resolve("custom-capture.jsonl.gz");
        Files.write(standalone, new byte[]{1});
        assertEquals(standalone.toAbsolutePath().normalize(),
                DroRecordingDiscovery.normalizeSelectedRecordingPath(standalone));
    }

    @Test
    void fileChooserShowsHiddenDotDirectoriesLikeRunelite(@TempDir Path tempDir)
    {
        JFileChooser chooser = DroScriptMakerPlugin.createRecordingChooser(tempDir, "Pick recording");
        assertFalse(chooser.isFileHidingEnabled(), "Hidden folders like ~/.runelite must stay navigable");
        assertEquals(JFileChooser.FILES_AND_DIRECTORIES, chooser.getFileSelectionMode());
        assertEquals("Select Recording", chooser.getApproveButtonText());
    }

    @Test
    void rebuildConfigPanelPreservingScrollInvokesRebuildOnPanel()
    {
        AtomicInteger rebuildCount = new AtomicInteger();
        JPanel fakeConfigPanel = new JPanel()
        {
            @SuppressWarnings("unused")
            private void rebuild()
            {
                rebuildCount.incrementAndGet();
            }
        };

        assertTrue(DroScriptMakerPlugin.rebuildConfigPanelPreservingScroll(fakeConfigPanel));
        assertEquals(1, rebuildCount.get());
    }

    @Test
    void equipmentTabNonItemButtonBecomesWidgetClickNotEquipmentInteract()
    {
        ParsedRecording rec = new ParsedRecording();
        RecordedEvent click = new RecordedEvent();
        click.type = "menu_click";
        click.tick = 100;
        click.action = "CC_OP";
        click.option = "View equipment stats";
        click.target = "";
        click.cleanTarget = "";
        click.param1 = (387 << 16) | 1; // Equipment tab interface 387, child 1
        click.itemId = -1;
        rec.events.add(click);

        MicrobotApiMatcher.MatchOutput out = MicrobotApiMatcher.match(rec, false);
        assertEquals(1, out.steps.size());
        ScriptStep step = out.steps.get(0);
        assertEquals(StepActionType.WIDGET_CLICK, step.type);
        assertEquals(387, step.widgetGroup);
        assertEquals(1, step.widgetChild);
        assertEquals(WaitCondition.NONE, step.waitCondition);
    }

    @Test
    void combatSpellOnNpcResolvesToRs2CombatSpellsWithWidgetFallbackAndCleanJavaSource()
    {
        assertEquals("WIND_STRIKE", SpellAndPrayerCatalog.matchRs2Spell("Wind Strike"));
        assertTrue(SpellAndPrayerCatalog.isCombatSpell("WIND_STRIKE"));

        ParsedRecording rec = new ParsedRecording();

        RecordedEvent castSelect = new RecordedEvent();
        castSelect.type = "menu_click";
        castSelect.tick = 200;
        castSelect.action = "WIDGET_TARGET";
        castSelect.option = "Cast";
        castSelect.target = "<col=00ff00>Wind Strike</col>";
        castSelect.cleanTarget = "Wind Strike";
        castSelect.param1 = (218 << 16) | 11; // Spellbook widget 218:11
        rec.events.add(castSelect);

        RecordedEvent castNpc = new RecordedEvent();
        castNpc.type = "menu_click";
        castNpc.tick = 201;
        castNpc.action = "WIDGET_TARGET_ON_NPC";
        castNpc.option = "Cast";
        castNpc.target = "Wind Strike -> Chicken";
        castNpc.cleanTarget = "Wind Strike -> Chicken";
        castNpc.resolvedNpcId = 3316;
        castNpc.resolvedNpcName = "Chicken";
        rec.events.add(castNpc);

        MicrobotApiMatcher.MatchOutput out = MicrobotApiMatcher.match(rec, false);
        assertEquals(1, out.steps.size());
        ScriptStep step = out.steps.get(0);
        assertEquals(StepActionType.CAST_SPELL_ON_NPC, step.type);
        assertEquals("WIND_STRIKE", step.spellName);
        assertEquals(218, step.widgetGroup);
        assertEquals(11, step.widgetChild);

        String snippet = JavaSourceGenerator.renderStepSnippet(step);
        assertTrue(snippet.contains("Rs2CombatSpells.WIND_STRIKE"), "Expected Rs2CombatSpells enum, got: " + snippet);
        assertFalse(snippet.contains("Wind Strike"), "Generated Java enum must not contain spaces: " + snippet);
    }

    @Test
    void matchesLootNameToleratesUserTypedPluralsAndSubstrings()
    {
        List<String> wants = List.of("feathers", "raw chicken", "cowhides");
        assertTrue(GeneratedStepExecutor.matchesLootName("Feather", wants));
        assertTrue(GeneratedStepExecutor.matchesLootName("Raw chicken", wants));
        assertTrue(GeneratedStepExecutor.matchesLootName("Cowhide", wants));
        assertFalse(GeneratedStepExecutor.matchesLootName("Bones", wants));
        assertFalse(GeneratedStepExecutor.matchesLootName("", wants));
    }

    @Test
    void wideCombatCookingRecordingBoundsWorkZoneStripsNoiseCollapsesVariantsAndWaitsForMakeAll()
    {
        ParsedRecording rec = new ParsedRecording();
        rec.sessionName = "chickens-and-cows";

        // Chicken kill + Feather (15) loot + Auto retaliate toggle + Cooking pot -> Make-All + interleaved Cows & Cow calves + All Settings noise
        rec.events.add(npcAttack(10, "Chicken", 1173, 3233, 3296));
        rec.events.add(groundTake(15, "Feather (15)", 314, 3233, 3296));
        rec.events.add(widgetClick(18, 593, 32, "Auto retaliate"));
        rec.events.add(itemTarget(22, "Raw chicken", 2138));
        rec.events.add(itemOnObject(23, "Raw chicken", "Cooking pot", 26180, 3225, 3290));
        rec.events.add(widgetClick(26, 270, 14, "Cook"));
        rec.events.add(npcAttack(40, "Cow", 2790, 3254, 3269));
        rec.events.add(npcAttack(50, "Cow calf", 2794, 3261, 3270));
        rec.events.add(npcAttack(60, "Cow", 2790, 3258, 3265));
        rec.events.add(npcAttack(70, "Cow calf", 2794, 3260, 3273));
        rec.events.add(npcAttack(80, "Cow", 2793, 3262, 3277));
        rec.events.add(widgetClick(90, 134, 11, "Search"));

        AnalysisResult res = RecordingAnalyzer.analyze(rec, true, true, "droplugins", OverlayStyle.DRO_BRASS);
        ScriptBlueprint bp = res.blueprint;

        assertEquals(ScriptArchetype.COMBAT_LOOT_BANK, bp.stateMachine.archetype);
        // Work zone bounding circle must cover both Chicken coop (3233, 3296) and Cow pen (3262, 3277)
        int distChicken = Math.max(Math.abs(3233 - bp.stateMachine.workAnchorX), Math.abs(3296 - bp.stateMachine.workAnchorY));
        int distCow = Math.max(Math.abs(3262 - bp.stateMachine.workAnchorX), Math.abs(3277 - bp.stateMachine.workAnchorY));
        assertTrue(bp.stateMachine.workRadius >= distChicken, "workRadius must cover chickens");
        assertTrue(bp.stateMachine.workRadius >= distCow, "workRadius must cover cows");

        // Auto retaliate (593:32) and All Settings (134:11) must NOT appear in work steps
        assertTrue(bp.steps.stream().noneMatch(s -> s.type == StepActionType.WIDGET_CLICK),
                "Combat options & settings noise clicks must be stripped from repeating work steps");

        // Feather (15) must normalize cleanly to Feather
        assertTrue(bp.defaults.lootItemNames.contains("Feather"));
        assertFalse(bp.defaults.lootItemNames.contains("(15)"));

        // Interleaved Cow / Cow calf attacks collapse from 5 down to 2
        long cowAttacks = bp.steps.stream()
                .filter(s -> s.type == StepActionType.INTERACT_NPC && s.targetName.toLowerCase().startsWith("cow"))
                .count();
        assertEquals(2, cowAttacks, "Alternating Cow / Cow calf run should collapse to 1 Cow + 1 Cow calf");

        // Use Raw chicken on Cooking pot before Make-All must wait for dialogue
        ScriptStep cookUse = bp.steps.stream()
                .filter(s -> s.type == StepActionType.USE_ITEM_ON_OBJECT)
                .findFirst().orElseThrow();
        assertEquals(WaitCondition.WAIT_FOR_DIALOGUE, cookUse.waitCondition);
    }

    @Test
    void stageProgressionDoesNotGetHijackedByAutoBankWhenFull()
    {
        ScriptBlueprint bp = new ScriptBlueprint();
        bp.pluginName = "Tutorial Run";
        bp.stateMachine.archetype = ScriptArchetype.STAGE_PROGRESSION;
        bp.stateMachine.hasBanking = false;
        bp.stateMachine.stopOnCompletion = true;
        ScriptStep step = new ScriptStep();
        step.type = StepActionType.INTERACT_NPC;
        step.targetName = "Gielinor Guide";
        step.action = "Talk-to";
        bp.steps.add(step);

        SettingsBlueprintAssembler.UserOptions opt = new SettingsBlueprintAssembler.UserOptions();
        opt.autoBankWhenFull = true;
        SettingsBlueprintAssembler.apply(bp, opt);

        assertFalse(bp.stateMachine.hasBanking, "STAGE_PROGRESSION must never auto-add bank trips");
        assertTrue(bp.whenFullSteps.isEmpty());
    }

    @Test
    void loadingRecordingPreservesPlayerEatPercentLoopLimitLootValueAndAutoBank(@TempDir Path tempDir) throws Exception
    {
        DroScriptMakerConfig cfg = Mockito.mock(DroScriptMakerConfig.class);
        Mockito.when(cfg.defaultAuthor()).thenReturn("droplugins");
        Mockito.when(cfg.useInventorySetup()).thenReturn(false);
        Mockito.when(cfg.inventorySetup()).thenReturn(null);
        Mockito.when(cfg.bankLocation()).thenReturn(BankLocation.GRAND_EXCHANGE);
        Mockito.when(cfg.useEfficientWalker()).thenReturn(true);
        Mockito.when(cfg.humanLikeBehavior()).thenReturn(true);
        Mockito.when(cfg.eatAtHpPercent()).thenReturn(72);
        Mockito.when(cfg.minLootGeValue()).thenReturn(7500);
        Mockito.when(cfg.autoBankWhenFull()).thenReturn(false);
        Mockito.when(cfg.loopLimit()).thenReturn(15);
        Mockito.when(cfg.userInstructions()).thenReturn("");

        Map<String, Object> written = new HashMap<>();
        ConfigManager cm = Mockito.mock(ConfigManager.class);
        Mockito.doAnswer(inv ->
        {
            written.put(inv.getArgument(1, String.class), inv.getArgument(2));
            return null;
        }).when(cm).setConfiguration(Mockito.eq(DroScriptMakerConfig.GROUP), Mockito.anyString(), Mockito.any());

        DroScriptMakerPlugin plugin = new DroScriptMakerPlugin();
        setField(plugin, "config", cfg);
        setField(plugin, "configManager", cm);

        ScriptBlueprint bp = new ScriptBlueprint();
        bp.pluginName = "Cow Killer";
        bp.stateMachine.archetype = ScriptArchetype.COMBAT_LOOT_BANK;
        bp.stateMachine.hasBanking = false;
        bp.defaults.enableAutoEat = true;
        bp.defaults.foodName = "Lobster";
        bp.defaults.minLootGeValue = 2000;
        bp.defaults.lootItemNames = "Cowhide";
        ScriptStep atk = new ScriptStep();
        atk.type = StepActionType.INTERACT_NPC;
        atk.action = "Attack";
        atk.targetName = "Cow";
        bp.steps.add(atk);

        Path recDir = tempDir.resolve("20261231-120000-001");
        plugin.populateFromBlueprint(List.of(new DroScriptMakerPlugin.PathWithRole(recDir, RecordingRole.AUTO)), bp);

        // Must NOT overwrite the player's eat %, loop limit, loot value, or auto-bank settings
        assertFalse(written.containsKey("eatAtHpPercent"), "Must not overwrite player's eatAtHpPercent");
        assertFalse(written.containsKey("loopLimit"), "Must not overwrite player's loopLimit");
        assertFalse(written.containsKey("minLootGeValue"), "Must not overwrite player's minLootGeValue");
        assertFalse(written.containsKey("autoBankWhenFull"), "Must not overwrite player's autoBankWhenFull");

        // Preview/compiled blueprint must preserve the player's values
        assertEquals(72, bp.defaults.eatAtHpPercent);
        assertEquals(15, bp.defaults.loopLimit);
        assertEquals(7500, bp.defaults.minLootGeValue);
        assertFalse(bp.stateMachine.hasBanking, "autoBankWhenFull=false must not auto-enable banking");
    }

    @Test
    void fullCompilePathDontPowerDropBankAtLumbridgeClearsRecordedDropsAndAddsBankTrip(@TempDir Path tempDir) throws Exception
    {
        Path recDir = tempDir.resolve("power-drop-oaks");
        Files.createDirectories(recDir);
        int invWidget = (149 << 16);
        Files.writeString(recDir.resolve("events.jsonl"), String.join("\n", List.of(
                "{\"type\":\"session_start\",\"tick\":1}",
                objJson(5, "Chop down", "Oak tree", 10820, 3190, 3240),
                "{\"type\":\"menu_click\",\"tick\":12,\"option\":\"Drop\",\"target\":\"Oak logs\",\"action\":\"CC_OP\",\"param1\":" + invWidget + ",\"itemId\":1521}",
                "{\"type\":\"session_stop\",\"tick\":20}"
        )) + "\n", StandardCharsets.UTF_8);

        DroScriptMakerConfig cfg = defaultMockConfig("don't power drop, bank at lumbridge", true);
        DroScriptMakerPlugin plugin = pluginWithMockConfig(cfg, Mockito.mock(ConfigManager.class));
        List<DroScriptMakerPlugin.PathWithRole> targets = List.of(new DroScriptMakerPlugin.PathWithRole(recDir, RecordingRole.AUTO));

        // 1. Full compileBlueprint path
        UserInstructionAnalyzer.ParsedIntent intent = UserInstructionAnalyzer.parse(cfg.userInstructions());
        ScriptBlueprint compiled = plugin.compileBlueprint(targets, intent);
        assertNotEquals(ScriptArchetype.GATHER_DROP, compiled.stateMachine.archetype);
        assertTrue(compiled.stateMachine.dropItemNames.isEmpty(), "Recorded Oak logs drop must be cleared");
        assertTrue(compiled.stateMachine.hasBanking, "Bank trip must be added when power-drop is disabled");
        assertTrue(compiled.whenFullSteps.stream().anyMatch(s ->
                        s.type == StepActionType.BANK_AT_LOCATION && s.bankLocationName.contains("LUMBRIDGE")),
                "Expected Lumbridge bank step in whenFullSteps");

        // 2. Full populateFromBlueprint path (second SettingsBlueprintAssembler.apply call site)
        ScriptBlueprint previewBp = RecordingAnalyzer.analyze(
                net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingReader.read(recDir),
                true, true, "droplugins", OverlayStyle.DRO_BRASS).blueprint;
        assertEquals(ScriptArchetype.GATHER_DROP, previewBp.stateMachine.archetype);
        assertTrue(previewBp.stateMachine.dropItemNames.contains("Oak logs"));

        plugin.populateFromBlueprint(targets, previewBp);
        assertNotEquals(ScriptArchetype.GATHER_DROP, previewBp.stateMachine.archetype);
        assertTrue(previewBp.stateMachine.dropItemNames.isEmpty());
        assertTrue(previewBp.stateMachine.hasBanking);
        assertTrue(previewBp.whenFullSteps.stream().anyMatch(s ->
                s.type == StepActionType.BANK_AT_LOCATION && s.bankLocationName.contains("LUMBRIDGE")));
    }

    @Test
    void fullCompilePathPowerDropDontDropCoalProtectsCoalInKeepToolItemsAndRuntime(@TempDir Path tempDir) throws Exception
    {
        Path recDir = tempDir.resolve("mine-iron-and-coal");
        Files.createDirectories(recDir);
        int bankDepAll = (12 << 16) | 42;
        Files.writeString(recDir.resolve("events.jsonl"), String.join("\n", List.of(
                "{\"type\":\"session_start\",\"tick\":1}",
                objJson(5, "Mine", "Iron rocks", 11364, 3032, 9737),
                objJson(15, "Mine", "Coal rocks", 11366, 3034, 9738),
                objJson(30, "Bank", "Bank chest", 26707, 3013, 9718),
                "{\"type\":\"menu_click\",\"tick\":34,\"option\":\"Deposit inventory\",\"target\":\"\",\"action\":\"CC_OP\",\"param1\":" + bankDepAll + ",\"resolvedTarget\":{\"widgetId\":" + bankDepAll + "}}",
                "{\"type\":\"session_stop\",\"tick\":40}"
        )) + "\n", StandardCharsets.UTF_8);

        DroScriptMakerConfig cfg = defaultMockConfig("power drop, don't drop coal", true);
        DroScriptMakerPlugin plugin = pluginWithMockConfig(cfg, Mockito.mock(ConfigManager.class));
        List<DroScriptMakerPlugin.PathWithRole> targets = List.of(new DroScriptMakerPlugin.PathWithRole(recDir, RecordingRole.AUTO));

        ScriptBlueprint compiled = plugin.compileBlueprint(targets, UserInstructionAnalyzer.parse(cfg.userInstructions()));
        assertEquals(ScriptArchetype.GATHER_DROP, compiled.stateMachine.archetype);
        assertTrue(compiled.stateMachine.keepToolItems.contains("Coal"), "Coal must be added to keepToolItems");
        assertFalse(compiled.stateMachine.gatheredItemNames.contains("Coal"));
        assertTrue(compiled.stateMachine.gatheredItemNames.contains("Iron ore"));

        // Verify runtime power-drop eligibility protects Coal while still dropping Iron ore
        GeneratedBlueprintModels.Blueprint runtimeBp = new Gson().fromJson(
                new Gson().toJson(compiled), GeneratedBlueprintModels.Blueprint.class);
        assertFalse(GeneratedDropSafety.isEligiblePowerDropItemName(
                "Coal",
                runtimeBp.stateMachine.dropItemNames,
                runtimeBp.stateMachine.gatheredItemNames,
                List.of(),
                runtimeBp.steps,
                "", "",
                runtimeBp.stateMachine.keepToolItems,
                runtimeBp.stateMachine.requiredInputItems,
                runtimeBp.stateMachine.bankWithdrawnItems,
                false), "Coal must NOT be dropped by GATHER_DROP");
        assertTrue(GeneratedDropSafety.isEligiblePowerDropItemName(
                "Iron ore",
                runtimeBp.stateMachine.dropItemNames,
                runtimeBp.stateMachine.gatheredItemNames,
                List.of(),
                runtimeBp.steps,
                "", "",
                runtimeBp.stateMachine.keepToolItems,
                runtimeBp.stateMachine.requiredInputItems,
                runtimeBp.stateMachine.bankWithdrawnItems,
                false), "Iron ore should still be power-dropped");
    }

    @Test
    void fullCompilePathGatherOnlyStopsWhenFullWithoutBankWhileChopThenFletchKeepsRunning(@TempDir Path tempDir) throws Exception
    {
        // 1. Gather-only recording (no bank, no drop -> compiles to SEQUENTIAL_ROUTE)
        Path gatherOnlyDir = tempDir.resolve("gather-only-oaks");
        Files.createDirectories(gatherOnlyDir);
        Files.writeString(gatherOnlyDir.resolve("events.jsonl"), String.join("\n", List.of(
                "{\"type\":\"session_start\",\"tick\":1}",
                objJson(5, "Chop down", "Oak tree", 10820, 3190, 3240),
                "{\"type\":\"session_stop\",\"tick\":20}"
        )) + "\n", StandardCharsets.UTF_8);

        List<DroScriptMakerPlugin.PathWithRole> gatherTargets = List.of(
                new DroScriptMakerPlugin.PathWithRole(gatherOnlyDir, RecordingRole.AUTO));

        // 1a. "no bank" prompt on gather-only recording sets stopWhenInventoryFull
        DroScriptMakerConfig noBankCfg = defaultMockConfig("no bank", true);
        DroScriptMakerPlugin plugin1 = pluginWithMockConfig(noBankCfg, Mockito.mock(ConfigManager.class));
        ScriptBlueprint bpNoBank = plugin1.compileBlueprint(gatherTargets, UserInstructionAnalyzer.parse("no bank"));
        assertFalse(bpNoBank.stateMachine.hasBanking);
        assertTrue(bpNoBank.stateMachine.stopWhenInventoryFull,
                "'no bank' on gather-only recording must set stopWhenInventoryFull");

        // 1b. "don't use the bank" / "never go to the bank" / "no banking at all" also disable banking and stop when full
        for (String phrase : List.of("don't use the bank", "never go to the bank", "no banking at all"))
        {
            DroScriptMakerConfig phraseCfg = defaultMockConfig(phrase, true);
            DroScriptMakerPlugin p = pluginWithMockConfig(phraseCfg, Mockito.mock(ConfigManager.class));
            ScriptBlueprint bp = p.compileBlueprint(gatherTargets, UserInstructionAnalyzer.parse(phrase));
            assertFalse(bp.stateMachine.hasBanking, "Phrase must disable banking: " + phrase);
            assertTrue(bp.stateMachine.stopWhenInventoryFull, "Phrase must set stopWhenInventoryFull: " + phrase);
        }

        // 1c. Unchecked "Auto-bank when full" setting on gather-only recording sets stopWhenInventoryFull
        DroScriptMakerConfig autoBankOffCfg = defaultMockConfig("", false);
        DroScriptMakerPlugin plugin2 = pluginWithMockConfig(autoBankOffCfg, Mockito.mock(ConfigManager.class));
        ScriptBlueprint bpAutoBankOff = plugin2.compileBlueprint(gatherTargets, UserInstructionAnalyzer.parse(""));
        assertFalse(bpAutoBankOff.stateMachine.hasBanking);
        assertTrue(bpAutoBankOff.stateMachine.stopWhenInventoryFull,
                "autoBankWhenFull=false on gather-only recording must set stopWhenInventoryFull");

        // 2. Chop-then-fletch recording (has requiredInputItems = ["Oak logs"]) keeps running without stopWhenInventoryFull!
        Path fletchDir = tempDir.resolve("chop-then-fletch");
        Files.createDirectories(fletchDir);
        int invWidget = (149 << 16);
        Files.writeString(fletchDir.resolve("events.jsonl"), String.join("\n", List.of(
                "{\"type\":\"session_start\",\"tick\":1}",
                objJson(5, "Chop down", "Oak tree", 10820, 3190, 3240),
                "{\"type\":\"menu_click\",\"tick\":12,\"option\":\"Use\",\"target\":\"Knife\",\"action\":\"WIDGET_TARGET\",\"param1\":" + invWidget + ",\"itemId\":946}",
                "{\"type\":\"menu_click\",\"tick\":13,\"option\":\"Use\",\"target\":\"Knife -> Oak logs\",\"action\":\"WIDGET_TARGET_ON_WIDGET\",\"param1\":" + invWidget + ",\"itemId\":1521}",
                "{\"type\":\"session_stop\",\"tick\":25}"
        )) + "\n", StandardCharsets.UTF_8);
        Files.writeString(fletchDir.resolve("session.jsonl"),
                "{\"type\":\"tick\",\"tick\":11,\"sessionMs\":6600,\"player\":{\"world\":{\"x\":3190,\"y\":3240,\"plane\":0},\"animation\":-1},"
                + "\"inventory\":[{\"slot\":0,\"id\":946,\"quantity\":1,\"name\":\"Knife\"},{\"slot\":1,\"id\":1521,\"quantity\":10,\"name\":\"Oak logs\"}],\"scene\":{\"instance\":false}}\n",
                StandardCharsets.UTF_8);

        List<DroScriptMakerPlugin.PathWithRole> fletchTargets = List.of(
                new DroScriptMakerPlugin.PathWithRole(fletchDir, RecordingRole.AUTO));

        ScriptBlueprint bpFletchNoBank = plugin1.compileBlueprint(fletchTargets, UserInstructionAnalyzer.parse("no bank"));
        assertFalse(bpFletchNoBank.stateMachine.hasBanking);
        assertTrue(bpFletchNoBank.stateMachine.requiredInputItems.contains("Oak logs"));
        assertFalse(bpFletchNoBank.stateMachine.stopWhenInventoryFull,
                "Chop-then-fletch (non-empty requiredInputItems) must keep running instead of stopping when full");

        ScriptBlueprint bpFletchAutoOff = plugin2.compileBlueprint(fletchTargets, UserInstructionAnalyzer.parse(""));
        assertFalse(bpFletchAutoOff.stateMachine.stopWhenInventoryFull,
                "autoBankWhenFull=false on chop-then-fletch must keep running");

        // 3. "no bank, drop oak logs" on gather-only recording keeps dropItemNames = ["Oak logs"] + stopWhenInventoryFull
        DroScriptMakerConfig noBankDropCfg = defaultMockConfig("no bank, drop oak logs", true);
        DroScriptMakerPlugin plugin3 = pluginWithMockConfig(noBankDropCfg, Mockito.mock(ConfigManager.class));
        ScriptBlueprint bpNoBankDrop = plugin3.compileBlueprint(gatherTargets, UserInstructionAnalyzer.parse("no bank, drop oak logs"));
        assertFalse(bpNoBankDrop.stateMachine.hasBanking);
        assertTrue(bpNoBankDrop.stateMachine.dropItemNames.contains("Oak logs"));
        assertTrue(bpNoBankDrop.stateMachine.stopWhenInventoryFull);
    }

    private static DroScriptMakerConfig defaultMockConfig(String instructions, boolean autoBankWhenFull)
    {
        DroScriptMakerConfig cfg = Mockito.mock(DroScriptMakerConfig.class);
        Mockito.when(cfg.defaultAuthor()).thenReturn("droplugins");
        Mockito.when(cfg.autoDetectLoops()).thenReturn(true);
        Mockito.when(cfg.filterMistakeMarkers()).thenReturn(true);
        Mockito.when(cfg.useInventorySetup()).thenReturn(false);
        Mockito.when(cfg.inventorySetup()).thenReturn(null);
        Mockito.when(cfg.useNearestBank()).thenReturn(true);
        Mockito.when(cfg.bankLocation()).thenReturn(BankLocation.GRAND_EXCHANGE);
        Mockito.when(cfg.useEfficientWalker()).thenReturn(true);
        Mockito.when(cfg.humanLikeBehavior()).thenReturn(true);
        Mockito.when(cfg.eatAtHpPercent()).thenReturn(55);
        Mockito.when(cfg.minLootGeValue()).thenReturn(0);
        Mockito.when(cfg.autoBankWhenFull()).thenReturn(autoBankWhenFull);
        Mockito.when(cfg.loopLimit()).thenReturn(0);
        Mockito.when(cfg.userInstructions()).thenReturn(instructions);
        Mockito.when(cfg.selectedRecording()).thenReturn("");
        Mockito.when(cfg.scriptName()).thenReturn("");
        Mockito.when(cfg.lootItemNames()).thenReturn("");
        Mockito.when(cfg.foodName()).thenReturn("Lobster");
        return cfg;
    }

    private static DroScriptMakerPlugin pluginWithMockConfig(DroScriptMakerConfig cfg, ConfigManager cm) throws Exception
    {
        DroScriptMakerPlugin plugin = new DroScriptMakerPlugin();
        setField(plugin, "config", cfg);
        setField(plugin, "configManager", cm);
        return plugin;
    }

    private static String objJson(int tick, String opt, String name, int id, int x, int y)
    {
        return "{\"type\":\"menu_click\",\"tick\":" + tick + ",\"option\":\"" + opt + "\",\"target\":\"" + name
                + "\",\"action\":\"GAME_OBJECT_FIRST_OPTION\",\"identifier\":" + id
                + ",\"resolvedTarget\":{\"id\":" + id + ",\"world\":{\"x\":" + x + ",\"y\":" + y
                + ",\"plane\":0},\"objects\":[{\"id\":" + id + ",\"name\":\"" + name + "\"}]}}";
    }

    private static void setField(Object target, String name, Object value) throws Exception
    {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static RecordedEvent npcAttack(int tick, String name, int id, int x, int y)
    {
        RecordedEvent e = new RecordedEvent();
        e.type = "menu_click";
        e.tick = tick;
        e.action = "NPC_SECOND_OPTION";
        e.option = "Attack";
        e.target = name + " (level-2)";
        e.cleanTarget = name + " (level-2)";
        e.resolvedNpcId = id;
        e.resolvedNpcName = name;
        e.targetWorldX = x;
        e.targetWorldY = y;
        e.targetWorldPlane = 0;
        return e;
    }

    private static RecordedEvent groundTake(int tick, String rawTarget, int id, int x, int y)
    {
        RecordedEvent e = new RecordedEvent();
        e.type = "menu_click";
        e.tick = tick;
        e.action = "GROUND_ITEM_THIRD_OPTION";
        e.option = "Take";
        e.target = rawTarget;
        e.cleanTarget = rawTarget;
        e.identifier = id;
        e.targetWorldX = x;
        e.targetWorldY = y;
        e.targetWorldPlane = 0;
        return e;
    }

    private static RecordedEvent widgetClick(int tick, int group, int child, String option)
    {
        RecordedEvent e = new RecordedEvent();
        e.type = "menu_click";
        e.tick = tick;
        e.action = "CC_OP";
        e.option = option;
        e.target = "";
        e.cleanTarget = "";
        e.param1 = (group << 16) | child;
        return e;
    }

    private static RecordedEvent itemTarget(int tick, String name, int id)
    {
        RecordedEvent e = new RecordedEvent();
        e.type = "menu_click";
        e.tick = tick;
        e.action = "WIDGET_TARGET";
        e.option = "Use";
        e.target = name;
        e.cleanTarget = name;
        e.itemId = id;
        e.param1 = (149 << 16);
        return e;
    }

    private static RecordedEvent itemOnObject(int tick, String itemName, String objName, int objId, int x, int y)
    {
        RecordedEvent e = new RecordedEvent();
        e.type = "menu_click";
        e.tick = tick;
        e.action = "WIDGET_TARGET_ON_GAME_OBJECT";
        e.option = "Use";
        e.target = itemName + " -> " + objName;
        e.cleanTarget = itemName + " -> " + objName;
        e.resolvedId = objId;
        e.resolvedObjectName = objName;
        e.targetWorldX = x;
        e.targetWorldY = y;
        e.targetWorldPlane = 0;
        return e;
    }

    private static ConfigChanged buttonEvent(String key, String oldValue, String newValue)
    {
        ConfigChanged event = new ConfigChanged();
        event.setGroup(DroScriptMakerConfig.GROUP);
        event.setKey(key);
        event.setOldValue(oldValue);
        event.setNewValue(newValue);
        return event;
    }
}
