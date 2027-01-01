package net.runelite.client.plugins.microbot.droscriptmaker.template;

import java.lang.reflect.Proxy;
import java.util.List;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.RecordingAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.io.RecordedEvent;
import net.runelite.client.plugins.microbot.droscriptmaker.model.AnalysisResult;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptArchetype;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.*;

class GeneratedScriptSafetyTest
{
    @Test
    void compileTimeDropSafetyExcludesFoodPotionsToolsInputsAndBankWithdrawals()
    {
        ParsedRecording rec = new ParsedRecording();
        rec.sessionName = "shark-drop-accident";
        rec.startingInventoryIds.add(946);
        rec.itemNameCatalog.put(946, "Knife");

        int invWidget = (149 << 16);
        int bankMain = (12 << 16) | 13;

        // Combat kill + accidental 1x Shark drop + Potion drop + Knife drop + Burnt chicken drop + Bank withdraw Oak plank
        rec.events.add(npcAttack(10, "Cow", 2790, 3258, 3270));
        rec.events.add(invClick(15, "Drop", "Shark", 385, invWidget));
        rec.events.add(invClick(17, "Drop", "Prayer potion(4)", 2434, invWidget));
        rec.events.add(invClick(19, "Drop", "Knife", 946, invWidget));
        rec.events.add(invClick(21, "Drop", "Oak plank", 8778, invWidget));
        rec.events.add(invClick(23, "Drop", "Burnt chicken", 2144, invWidget));
        rec.events.add(objBank(40, "Bank booth", 25808, 3208, 3220));
        rec.events.add(bankWithdraw(44, "Oak plank", 8778, bankMain));

        AnalysisResult res = RecordingAnalyzer.analyze(rec, true, true, "droplugins", OverlayStyle.DRO_BRASS);
        ScriptBlueprint bp = res.blueprint;

        assertFalse(bp.stateMachine.dropItemNames.contains("Shark"), "One recorded Shark drop must never drop all Sharks");
        assertFalse(bp.stateMachine.dropItemNames.contains("Prayer potion(4)"), "Potions must be excluded from dropItemNames");
        assertFalse(bp.stateMachine.dropItemNames.contains("Knife"), "Tools must be excluded from dropItemNames");
        assertFalse(bp.stateMachine.dropItemNames.contains("Oak plank"), "Bank withdrawals must be excluded from dropItemNames");
        assertTrue(bp.stateMachine.dropItemNames.contains("Burnt chicken"), "Actual junk drops should still be kept");
    }

    @Test
    void singleRecordedSharkDropDoesNotTurnNonBankedRecordingIntoGatherDrop()
    {
        ParsedRecording rec = new ParsedRecording();
        rec.sessionName = "single-shark-drop";
        int invWidget = (149 << 16);

        RecordedEvent chop = new RecordedEvent();
        chop.type = "menu_click";
        chop.tick = 10;
        chop.action = "GAME_OBJECT_FIRST_OPTION";
        chop.option = "Chop down";
        chop.target = "Oak tree";
        chop.cleanTarget = "Oak tree";
        chop.resolvedId = 10820;
        chop.resolvedObjectName = "Oak tree";
        chop.targetWorldX = 3190;
        chop.targetWorldY = 3240;
        rec.events.add(chop);
        rec.events.add(invClick(18, "Drop", "Shark", 385, invWidget));

        AnalysisResult res = RecordingAnalyzer.analyze(rec, true, true, "droplugins", OverlayStyle.DRO_BRASS);
        assertNotEquals(ScriptArchetype.GATHER_DROP, res.blueprint.stateMachine.archetype);
        assertTrue(res.blueprint.stateMachine.dropItemNames.isEmpty());
    }

    @Test
    void runtimeDropProtectionExcludesFoodPotionsToolsInputsBankWithdrawalsAndLiveItemMetadata()
    {
        GeneratedBlueprintModels.Blueprint bp = new GeneratedBlueprintModels.Blueprint();
        bp.stateMachine.archetype = "COMBAT_LOOT_BANK";
        bp.stateMachine.dropItemNames.addAll(List.of(
                "Shark", "Super restore(4)", "Knife", "Uncut sapphire", "Oak plank", "Burnt chicken"));
        bp.stateMachine.keepToolItems.add("Knife");
        bp.stateMachine.requiredInputItems.add("Uncut sapphire");
        bp.stateMachine.bankWithdrawnItems.add("Oak plank");

        GeneratedConfigTemplate cfg = configStub("", 0, true, "Custom stew", true, "Prayer potion", true);
        GeneratedScriptTemplate script = new GeneratedScriptTemplate();
        script.initStateForTest(bp, cfg);

        List<String> effective = script.effectiveDropItemNames();
        assertEquals(List.of("Burnt chicken"), effective);

        // Live Rs2ItemModel checks isFood() and Eat/Drink actions even for non-catalog item names
        Rs2ItemModel exoticFood = Mockito.mock(Rs2ItemModel.class);
        Mockito.when(exoticFood.getName()).thenReturn("Mystery delicacy");
        Mockito.when(exoticFood.isFood()).thenReturn(true);
        assertTrue(script.isProtectedInventoryItem(exoticFood));

        Rs2ItemModel exoticDrink = Mockito.mock(Rs2ItemModel.class);
        Mockito.when(exoticDrink.getName()).thenReturn("Strange elixir");
        Mockito.when(exoticDrink.getInventoryActions()).thenReturn(new String[]{"Drink", "Drop"});
        assertTrue(script.isProtectedInventoryItem(exoticDrink));

        Rs2ItemModel burnt = Mockito.mock(Rs2ItemModel.class);
        Mockito.when(burnt.getName()).thenReturn("Burnt chicken");
        Mockito.when(burnt.isFood()).thenReturn(false);
        Mockito.when(burnt.getInventoryActions()).thenReturn(new String[]{"Drop"});
        assertFalse(script.isProtectedInventoryItem(burnt));
    }

    @Test
    void powerDropOnlyDropsGatheredAndNamedItemsNeverFoodOrSupplies()
    {
        GeneratedBlueprintModels.Blueprint bp = new GeneratedBlueprintModels.Blueprint();
        bp.stateMachine.archetype = "GATHER_DROP";
        bp.stateMachine.gatheredItemNames.add("Oak logs");
        bp.stateMachine.dropItemNames.add("Bones");
        bp.stateMachine.keepToolItems.add("Rune axe");
        bp.stateMachine.bankWithdrawnItems.add("Oak plank");
        GeneratedBlueprintModels.Step chop = new GeneratedBlueprintModels.Step();
        chop.type = "INTERACT_OBJECT";
        chop.action = "Chop down";
        chop.targetName = "Oak tree";
        bp.steps.add(chop);

        GeneratedConfigTemplate cfg = configStub("", 0, true, "Lobster", true, "Prayer potion", true);
        GeneratedScriptTemplate script = new GeneratedScriptTemplate();
        script.initStateForTest(bp, cfg);
        script.recordRuntimeGatheredItem("Willow logs");

        assertTrue(script.isEligiblePowerDropItem(mockItem("Oak logs", false, "Drop")));
        assertTrue(script.isEligiblePowerDropItem(mockItem("Willow logs", false, "Drop")));
        assertTrue(script.isEligiblePowerDropItem(mockItem("Bones", false, "Bury", "Drop")));

        // Protected supplies and non-gathered/non-named items must NOT be dropped
        assertFalse(script.isEligiblePowerDropItem(mockItem("Lobster", true, "Eat", "Drop")));
        assertFalse(script.isEligiblePowerDropItem(mockItem("Shark", true, "Eat", "Drop")));
        assertFalse(script.isEligiblePowerDropItem(mockItem("Prayer potion(4)", false, "Drink", "Drop")));
        assertFalse(script.isEligiblePowerDropItem(mockItem("Rune axe", false, "Wield", "Drop")));
        assertFalse(script.isEligiblePowerDropItem(mockItem("Oak plank", false, "Drop")));
        assertFalse(script.isEligiblePowerDropItem(mockItem("Cowhide", false, "Drop")),
                "Arbitrary non-gathered, non-named items must not be dropped");
    }

    @Test
    void groundLootSkipsDropListIncludingGpMatchesAndKeepsBonesWhenBurying()
    {
        GeneratedBlueprintModels.Blueprint bp = new GeneratedBlueprintModels.Blueprint();
        bp.stateMachine.archetype = "COMBAT_LOOT_BANK";
        bp.stateMachine.dropItemNames.add("Bones");
        bp.stateMachine.dropItemNames.add("Dragon bones");
        bp.stateMachine.excludeLootItemNames.add("Raw beef");

        GeneratedConfigTemplate cfg = configStub("Bones, Cowhide", 500, false, "", false, "", true);
        GeneratedScriptTemplate script = new GeneratedScriptTemplate();
        script.initStateForTest(bp, cfg);

        List<String> excluded = script.excludedLootItemNames();
        // Both named match ("Bones") and GP match ("Dragon bones" worth 2500gp >= 500gp) must be skipped!
        assertFalse(GeneratedStepExecutor.shouldLootGroundItem("Bones", 100, List.of("bones", "cowhide"), 500, excluded));
        assertFalse(GeneratedStepExecutor.shouldLootGroundItem("Dragon bones", 2500, List.of("bones", "cowhide"), 500, excluded));
        assertFalse(GeneratedStepExecutor.shouldLootGroundItem("Raw beef", 1000, List.of("raw beef"), 500, excluded));
        assertTrue(GeneratedStepExecutor.shouldLootGroundItem("Cowhide", 200, List.of("bones", "cowhide"), 500, excluded));
        assertTrue(GeneratedStepExecutor.shouldLootGroundItem("Green dragonhide", 1500, List.of("bones", "cowhide"), 500, excluded));

        // When burying bones, bones are KEPT (not dropped and not skipped by looting)
        GeneratedBlueprintModels.Step bury = new GeneratedBlueprintModels.Step();
        bury.type = "INVENTORY_INTERACT";
        bury.action = "Bury";
        bury.targetName = "Bones";
        bp.steps.add(bury);
        script.initStateForTest(bp, cfg);

        assertTrue(script.isBuryingBones());
        assertFalse(script.effectiveDropItemNames().contains("Bones"));
        assertFalse(script.effectiveDropItemNames().contains("Dragon bones"));
        assertTrue(GeneratedStepExecutor.shouldLootGroundItem(
                "Bones", 100, List.of("bones", "cowhide"), 500, script.excludedLootItemNames()));
    }

    @Test
    void missingKnifeStopsInsteadOfBankingSilentlyWhileMissingRequiredInputBanks()
    {
        GeneratedBlueprintModels.Blueprint bp = new GeneratedBlueprintModels.Blueprint();
        bp.stateMachine.archetype = "PROCESS_BANK";
        bp.stateMachine.hasBanking = true;
        bp.stateMachine.requiredInputItems.add("Oak logs");
        bp.stateMachine.keepToolItems.add("Knife");

        GeneratedConfigTemplate cfg = configStub("", 0, false, "", false, "", true);
        GeneratedScriptTemplate script = new GeneratedScriptTemplate();
        script.initStateForTest(bp, cfg);
        GeneratedStepExecutor exec = new GeneratedStepExecutor(script, cfg, null, null);

        // Missing Knife (NOT in requiredInputItems) -> STOP_MISSING_SUPPLIES with old stop message!
        GeneratedStepExecutor.StepResult missingKnife = exec.handleMissingCombineItems("Knife", false, "Oak logs", true);
        assertEquals(GeneratedStepExecutor.Outcome.STOP_MISSING_SUPPLIES, missingKnife.outcome);
        assertTrue(missingKnife.message.contains("Knife"));

        // Missing BOTH Knife and Oak logs -> still stops for missing Knife!
        GeneratedStepExecutor.StepResult missingBoth = exec.handleMissingCombineItems("Knife", false, "Oak logs", false);
        assertEquals(GeneratedStepExecutor.Outcome.STOP_MISSING_SUPPLIES, missingBoth.outcome);
        assertTrue(missingBoth.message.contains("Knife"));

        // Missing Oak logs (IN requiredInputItems) -> TRIGGER_WHEN_FULL (banks!)
        GeneratedStepExecutor.StepResult missingLogs = exec.handleMissingCombineItems("Knife", true, "Oak logs", false);
        assertEquals(GeneratedStepExecutor.Outcome.TRIGGER_WHEN_FULL, missingLogs.outcome);

        // Same rule for doUseItemOnObject (:1062)
        GeneratedStepExecutor.StepResult missingToolObj = exec.handleMissingUseItem("Knife", 946);
        assertEquals(GeneratedStepExecutor.Outcome.STOP_MISSING_SUPPLIES, missingToolObj.outcome);
        assertTrue(missingToolObj.message.contains("Knife"));

        GeneratedStepExecutor.StepResult missingInputObj = exec.handleMissingUseItem("Oak logs", 1521);
        assertEquals(GeneratedStepExecutor.Outcome.TRIGGER_WHEN_FULL, missingInputObj.outcome);
    }

    @Test
    void gatherBankWithoutBankingStopsWhenFull()
    {
        GeneratedBlueprintModels.Blueprint bp = new GeneratedBlueprintModels.Blueprint();
        bp.stateMachine.archetype = "GATHER_BANK";
        bp.stateMachine.hasBanking = false;
        bp.stateMachine.stopWhenInventoryFull = true;

        GeneratedConfigTemplate cfg = configStub("", 0, false, "", false, "", true);
        GeneratedScriptTemplate script = new GeneratedScriptTemplate();
        script.initStateForTest(bp, cfg);

        assertTrue(script.shouldStopWhenInventoryFull());

        bp.stateMachine.hasBanking = true;
        script.initStateForTest(bp, cfg);
        assertFalse(script.shouldStopWhenInventoryFull());

        bp.stateMachine.archetype = "GATHER_DROP";
        bp.stateMachine.hasBanking = false;
        bp.stateMachine.stopWhenInventoryFull = false;
        script.initStateForTest(bp, cfg);
        assertFalse(script.shouldStopWhenInventoryFull());
    }

    @Test
    void noBankDropOakLogsYieldsToDropStateWhenFullAndStopsOnlyWhenNothingCanGo()
    {
        GeneratedBlueprintModels.Blueprint bp = new GeneratedBlueprintModels.Blueprint();
        bp.stateMachine.archetype = "SEQUENTIAL_ROUTE";
        bp.stateMachine.hasBanking = false;
        bp.stateMachine.stopWhenInventoryFull = true;
        bp.stateMachine.dropItemNames.add("Oak logs");

        GeneratedConfigTemplate cfg = configStub("", 0, false, "", false, "", true);
        GeneratedScriptTemplate script = new GeneratedScriptTemplate();
        script.initStateForTest(bp, cfg);
        GeneratedStepExecutor exec = new GeneratedStepExecutor(script, cfg, null, null);

        assertEquals(List.of("Oak logs"), script.effectiveDropItemNames());

        // Inventory holds Oak logs -> return SUCCESS (ok) so next tick enters DROP_INVENTORY and drops them
        GeneratedStepExecutor.StepResult hasDrops = exec.handleFullInventoryWithoutPowerDrop(true, true);
        assertEquals(GeneratedStepExecutor.Outcome.SUCCESS, hasDrops.outcome);

        // Inventory holds nothing from effectiveDropItemNames() -> stop with message
        GeneratedStepExecutor.StepResult noDrops = exec.handleFullInventoryWithoutPowerDrop(true, false);
        assertEquals(GeneratedStepExecutor.Outcome.STOP_SAFETY, noDrops.outcome);
        assertTrue(noDrops.message.toLowerCase().contains("inventory full"));
    }

    private static Rs2ItemModel mockItem(String name, boolean isFood, String... actions)
    {
        Rs2ItemModel m = Mockito.mock(Rs2ItemModel.class);
        Mockito.when(m.getName()).thenReturn(name);
        Mockito.when(m.isFood()).thenReturn(isFood);
        Mockito.when(m.getInventoryActions()).thenReturn(actions);
        return m;
    }

    private static GeneratedConfigTemplate configStub(
            String lootItems,
            int minGp,
            boolean enableEat,
            String foodName,
            boolean enablePrayer,
            String prayerName,
            boolean stopOnMissing)
    {
        return (GeneratedConfigTemplate) Proxy.newProxyInstance(
                GeneratedConfigTemplate.class.getClassLoader(),
                new Class<?>[]{GeneratedConfigTemplate.class},
                (proxy, method, args) ->
                {
                    switch (method.getName())
                    {
                        case "lootItemNames": return lootItems;
                        case "minLootGeValue": return minGp;
                        case "enableAutoEat": return enableEat;
                        case "foodName": return foodName;
                        case "enableAutoPrayer": return enablePrayer;
                        case "prayerPotionName": return prayerName;
                        case "stopOnMissingSupplies": return stopOnMissing;
                        case "eatAtHpPercent": return 55;
                        case "drinkPrayerAtPercent": return 30;
                        case "useInventorySetup": return false;
                        case "useNearestBank": return true;
                        case "useEfficientWalker": return true;
                        case "humanLikeBehavior": return false;
                        case "loopLimit": return 0;
                        default: return null;
                    }
                });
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
        return e;
    }

    private static RecordedEvent invClick(int tick, String option, String itemName, int itemId, int param1)
    {
        RecordedEvent e = new RecordedEvent();
        e.type = "menu_click";
        e.tick = tick;
        e.action = "CC_OP";
        e.option = option;
        e.target = itemName;
        e.cleanTarget = itemName;
        e.itemId = itemId;
        e.param1 = param1;
        return e;
    }

    private static RecordedEvent objBank(int tick, String name, int id, int x, int y)
    {
        RecordedEvent e = new RecordedEvent();
        e.type = "menu_click";
        e.tick = tick;
        e.action = "GAME_OBJECT_FIRST_OPTION";
        e.option = "Bank";
        e.target = name;
        e.cleanTarget = name;
        e.resolvedId = id;
        e.resolvedObjectName = name;
        e.targetWorldX = x;
        e.targetWorldY = y;
        return e;
    }

    private static RecordedEvent bankWithdraw(int tick, String itemName, int itemId, int param1)
    {
        RecordedEvent e = new RecordedEvent();
        e.type = "menu_click";
        e.tick = tick;
        e.action = "CC_OP";
        e.option = "Withdraw-All";
        e.target = itemName;
        e.cleanTarget = itemName;
        e.itemId = itemId;
        e.param1 = param1;
        return e;
    }
}
