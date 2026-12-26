package net.runelite.client.plugins.microbot.droscriptmaker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.RecordingAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingReader;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.model.AnalysisResult;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.RecordingRole;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptArchetype;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptBlueprint;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.droscriptmaker.model.WaitCondition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class StateMachineAndStackingTest
{
    @TempDir
    Path tempDir;

    @Test
    void singleFullGreenDragonsTripCompilesIntoRealSixStateMachineWithoutDroppingWalkOrBank() throws IOException
    {
        Path dir = tempDir.resolve("green-dragons-full-trip");
        Files.createDirectories(dir);

        int invWidget = (149 << 16);
        int eqWidget = (387 << 16) | 24;
        int bankMain = (12 << 16) | 13;
        int bankDepAll = (12 << 16) | 42;
        int bankClose = (12 << 16) | 2;

        List<String> events = List.of(
                "{\"type\":\"session_start\",\"tick\":1,\"sessionMs\":0}",
                // Walk from Ferox Enclave to Green Dragons (real recorder WALK has no world on resolvedTarget!)
                "{\"type\":\"menu_click\",\"tick\":5,\"option\":\"Walk here\",\"target\":\"\",\"action\":\"WALK\",\"resolvedTarget\":{\"worldViewId\":0}}",
                "{\"type\":\"menu_click\",\"tick\":12,\"option\":\"Walk here\",\"target\":\"\",\"action\":\"WALK\",\"resolvedTarget\":{\"worldViewId\":0}}",
                // Drink Extended antifire + kill & loot 4 dragons + eat Lobster mid-fight
                "{\"type\":\"menu_click\",\"tick\":16,\"option\":\"Drink\",\"target\":\"Extended antifire(4)\",\"action\":\"CC_OP\",\"param1\":" + invWidget + ",\"itemId\":11951,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":11951}}",
                npcClick(20, "Attack", "Green dragon (level-79)", 260, 2981, 3614),
                groundClick(30, "Take", "Dragon bones", 536, 2982, 3614),
                groundClick(32, "Take", "Green dragonhide", 1753, 2982, 3614),
                "{\"type\":\"menu_click\",\"tick\":35,\"option\":\"Eat\",\"target\":\"Lobster\",\"action\":\"CC_OP\",\"param1\":" + invWidget + ",\"itemId\":379,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":379}}",
                npcClick(38, "Attack", "Green dragon (level-79)", 260, 2981, 3614),
                groundClick(48, "Take", "Dragon bones", 536, 2980, 3615),
                npcClick(52, "Attack", "Green dragon (level-79)", 260, 2981, 3614),
                groundClick(62, "Take", "Dragon bones", 536, 2981, 3614),
                groundClick(64, "Take", "Green dragonhide", 1753, 2981, 3614),
                npcClick(68, "Attack", "Green dragon (level-79)", 260, 2981, 3614),
                groundClick(78, "Take", "Dragon bones", 536, 2981, 3614),
                // Teleport back to Ferox Enclave via worn Ring of dueling
                "{\"type\":\"menu_click\",\"tick\":84,\"option\":\"Ferox Enclave\",\"target\":\"Ring of dueling(8)\",\"action\":\"CC_OP\",\"param1\":" + eqWidget + ",\"itemId\":2552,\"resolvedTarget\":{\"widgetId\":" + eqWidget + ",\"itemId\":2552}}",
                // Open Ferox Enclave bank -> Deposit all -> Withdraw 12 Lobster -> Close
                objClick(92, "Bank", "Bank chest", 26711, 3130, 3631),
                "{\"type\":\"menu_click\",\"tick\":95,\"option\":\"Deposit inventory\",\"target\":\"\",\"action\":\"CC_OP\",\"param1\":" + bankDepAll + ",\"resolvedTarget\":{\"widgetId\":" + bankDepAll + "}}",
                "{\"type\":\"menu_click\",\"tick\":98,\"option\":\"Withdraw-X\",\"target\":\"Lobster\",\"action\":\"CC_OP\",\"param1\":" + bankMain + ",\"itemId\":379,\"resolvedTarget\":{\"widgetId\":" + bankMain + ",\"itemId\":379}}",
                "{\"type\":\"menu_click\",\"tick\":102,\"option\":\"Close\",\"target\":\"\",\"action\":\"CC_OP\",\"param1\":" + bankClose + ",\"resolvedTarget\":{\"widgetId\":" + bankClose + "}}",
                "{\"type\":\"stat_changed\",\"tick\":30,\"skill\":\"ATTACK\",\"xp\":50000,\"level\":65}",
                "{\"type\":\"stat_changed\",\"tick\":80,\"skill\":\"ATTACK\",\"xp\":51500,\"level\":65}",
                "{\"type\":\"session_stop\",\"tick\":105,\"sessionMs\":63000,\"droppedLines\":0,\"essentialRecordsLost\":0}"
        );

        List<String> ticks = List.of(
                tickJson(1, 3130, 3631, 0, "[{\"slot\":0,\"id\":379,\"quantity\":12,\"name\":\"Lobster\"}]"),
                tickJson(11, 3050, 3622, 0, "[{\"slot\":0,\"id\":379,\"quantity\":12,\"name\":\"Lobster\"}]"),
                tickJson(15, 2981, 3614, 0, "[{\"slot\":0,\"id\":379,\"quantity\":12,\"name\":\"Lobster\"}]"),
                tickJson(83, 2981, 3614, 0, "[{\"slot\":0,\"id\":536,\"quantity\":14,\"name\":\"Dragon bones\"}]"),
                tickJson(88, 3130, 3631, 0, "[{\"slot\":0,\"id\":536,\"quantity\":14,\"name\":\"Dragon bones\"}]"),
                tickJson(97, 3130, 3631, 0, "[]"),
                tickJson(100, 3130, 3631, 0, "[{\"slot\":0,\"id\":379,\"quantity\":12,\"name\":\"Lobster\"}]")
        );

        Files.writeString(dir.resolve("events.jsonl"), String.join("\n", events) + "\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("session.jsonl"), String.join("\n", ticks) + "\n", StandardCharsets.UTF_8);

        ParsedRecording parsed = DroRecordingReader.read(dir);
        AnalysisResult res = RecordingAnalyzer.analyze(parsed, true, true, "droplugins", OverlayStyle.DRO_BRASS);
        ScriptBlueprint bp = res.blueprint;

        assertEquals(ScriptArchetype.COMBAT_LOOT_BANK, bp.stateMachine.archetype);
        assertEquals("Green Dragon Killer", bp.pluginName);
        assertTrue(bp.stateMachine.hasBanking, "Bank trip must NEVER be dropped by inner combat loop!");
        assertTrue(bp.stateMachine.hasLooting, "Loot must be promoted to live LOOT state!");
        assertEquals(1, bp.stateMachine.strippedReactiveEatClicks, "Reactive Eat Lobster must be stripped from work steps");
        assertEquals(1, bp.stateMachine.strippedReactivePotionClicks, "Reactive Drink Antifire must be stripped from work steps");
        assertTrue(bp.defaults.enableAutoEat);
        assertEquals("Lobster", bp.defaults.foodName);
        assertTrue(bp.defaults.enableAutoPotions);
        assertTrue(bp.defaults.lootItemNames.contains("Dragon bones"));
        assertTrue(bp.defaults.lootItemNames.contains("Green dragonhide"));

        // Core WORK state collapsed 4 interleaved attacks into 1 clean Attack Green dragon step!
        assertEquals(1, bp.steps.size());
        assertEquals(StepActionType.INTERACT_NPC, bp.steps.get(0).type);
        assertEquals("Green dragon", bp.steps.get(0).targetName);

        // Travel to work, Return teleport, and Bank steps all preserved cleanly!
        assertFalse(bp.stateMachine.travelToWorkSteps.isEmpty(), "Walk to dragons must be reconstructed from ticks!");
        assertEquals(2981, bp.stateMachine.workAnchorX);
        assertEquals(1, bp.stateMachine.returnToBankSteps.size());
        assertEquals(StepActionType.EQUIPMENT_INTERACT, bp.stateMachine.returnToBankSteps.get(0).type);
        assertTrue(bp.stateMachine.bankSteps.stream().anyMatch(s -> s.type == StepActionType.BANK_WITHDRAW && s.quantity == 12));
        assertEquals("FEROX_ENCLAVE", bp.detectedBankLocation);
    }

    @Test
    void compilesQuestStageProgressionWithKeyboardDialoguesPrayerHoistAndMultiUseItems() throws IOException
    {
        Path dir = tempDir.resolve("sample-quest-progression");
        Files.createDirectories(dir);

        int invWidget = (149 << 16);
        int prayerWidget = (541 << 16) | 21;

        List<String> events = List.of(
                "{\"type\":\"session_start\",\"tick\":1,\"sessionMs\":0}",
                "{\"type\":\"game_message\",\"tick\":2,\"message\":\"You've started a new quest: @q_mes@Sample Quest</col>\"}",
                // Keyboard-driven dialogue (NO menu_click on group 219 — recovered from 219 -> 217!)
                npcClick(5, "Talk-to", "Quest Giver", 800, 3200, 3200),
                "{\"type\":\"dialogue_changed\",\"tick\":6,\"widgets\":[{\"id\":" + (219 << 16) + ",\"index\":0,\"text\":\"Select an option\"},{\"id\":" + (219 << 16) + ",\"index\":1,\"text\":\"[1] Yes, I will help!\"},{\"id\":" + (219 << 16) + ",\"index\":2,\"text\":\"No thanks.\"}]}",
                "{\"type\":\"dialogue_changed\",\"tick\":8,\"widgets\":[{\"id\":" + (217 << 16) + ",\"index\":-1,\"text\":\"Yes, I will help!\"}]}",
                // Pour 2x Bucket of water on Mud patch, then Use Spade on SAME Mud patch (must NOT be merged!)
                "{\"type\":\"menu_click\",\"tick\":15,\"option\":\"Use\",\"target\":\"Bucket of water\",\"action\":\"WIDGET_TARGET\",\"param1\":" + invWidget + ",\"itemId\":1929}",
                "{\"type\":\"menu_click\",\"tick\":16,\"option\":\"Use\",\"target\":\"Mud patch\",\"action\":\"WIDGET_TARGET_ON_GAME_OBJECT\",\"identifier\":2532,\"resolvedTarget\":{\"id\":2532,\"world\":{\"x\":2566,\"y\":3332,\"plane\":0},\"objects\":[{\"id\":2532,\"name\":\"Mud patch\"}]}}",
                "{\"type\":\"menu_click\",\"tick\":20,\"option\":\"Use\",\"target\":\"Bucket of water\",\"action\":\"WIDGET_TARGET\",\"param1\":" + invWidget + ",\"itemId\":1929}",
                "{\"type\":\"menu_click\",\"tick\":21,\"option\":\"Use\",\"target\":\"Mud patch\",\"action\":\"WIDGET_TARGET_ON_GAME_OBJECT\",\"identifier\":2532,\"resolvedTarget\":{\"id\":2532,\"world\":{\"x\":2566,\"y\":3332,\"plane\":0},\"objects\":[{\"id\":2532,\"name\":\"Mud patch\"}]}}",
                "{\"type\":\"menu_click\",\"tick\":25,\"option\":\"Use\",\"target\":\"Spade\",\"action\":\"WIDGET_TARGET\",\"param1\":" + invWidget + ",\"itemId\":952}",
                "{\"type\":\"menu_click\",\"tick\":26,\"option\":\"Use\",\"target\":\"Mud patch\",\"action\":\"WIDGET_TARGET_ON_GAME_OBJECT\",\"identifier\":2532,\"resolvedTarget\":{\"id\":2532,\"world\":{\"x\":2566,\"y\":3332,\"plane\":0},\"objects\":[{\"id\":2532,\"name\":\"Mud patch\"}]}}",
                // Boss attack followed immediately by turning ON Protect from Melee -> prayer must hoist BEFORE Attack!
                npcClick(35, "Attack", "Quest Boss", 900, 2600, 9670),
                "{\"type\":\"menu_click\",\"tick\":37,\"option\":\"Activate\",\"target\":\"Protect from Melee\",\"action\":\"CC_OP\",\"param1\":" + prayerWidget + ",\"resolvedTarget\":{\"widgetId\":" + prayerWidget + "}}",
                "{\"type\":\"menu_click\",\"tick\":50,\"option\":\"Deactivate\",\"target\":\"Protect from Melee\",\"action\":\"CC_OP\",\"param1\":" + prayerWidget + ",\"resolvedTarget\":{\"widgetId\":" + prayerWidget + "}}",
                "{\"type\":\"session_stop\",\"tick\":55,\"sessionMs\":33000,\"droppedLines\":0,\"essentialRecordsLost\":0}"
        );

        List<String> ticks = List.of(
                tickJson(14, 2566, 3332, 0, "[{\"slot\":0,\"id\":1929,\"quantity\":2,\"name\":\"Bucket of water\"},{\"slot\":1,\"id\":952,\"quantity\":1,\"name\":\"Spade\"}]"),
                tickJson(23, 2566, 3332, 0, "[{\"slot\":0,\"id\":1925,\"quantity\":2,\"name\":\"Bucket\"},{\"slot\":1,\"id\":952,\"quantity\":1,\"name\":\"Spade\"}]"),
                tickJson(28, 2517, 9750, 0, "[{\"slot\":0,\"id\":1925,\"quantity\":2,\"name\":\"Bucket\"},{\"slot\":1,\"id\":952,\"quantity\":1,\"name\":\"Spade\"}]")
        );

        Files.writeString(dir.resolve("events.jsonl"), String.join("\n", events) + "\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("session.jsonl"), String.join("\n", ticks) + "\n", StandardCharsets.UTF_8);

        ParsedRecording parsed = DroRecordingReader.read(dir);
        AnalysisResult res = RecordingAnalyzer.analyze(parsed, true, true, "droplugins", OverlayStyle.DRO_BRASS);
        ScriptBlueprint bp = res.blueprint;

        assertEquals("Sample Quest", bp.pluginName);
        assertEquals(ScriptArchetype.STAGE_PROGRESSION, bp.stateMachine.archetype);
        assertTrue(bp.stateMachine.stopOnCompletion);

        // 1. Keyboard dialogue option recovered with "[1] " prefix stripped!
        ScriptStep talk = bp.steps.get(0);
        assertTrue(talk.drainsDialogue);
        assertEquals(List.of("Yes, I will help!"), talk.dialogueOptions);

        // 2. Bucket of water collapsed to REPEAT_UNTIL_ITEM_DEPLETED (x2) WITHOUT empty-Bucket skip bug,
        //    AND Spade on Mud patch preserved right after it!
        ScriptStep pour = bp.steps.get(1);
        assertEquals(StepActionType.USE_ITEM_ON_OBJECT, pour.type);
        assertEquals("Bucket of water", pour.secondaryItemName);
        assertEquals(WaitCondition.REPEAT_UNTIL_ITEM_DEPLETED, pour.waitCondition);
        assertEquals("", pour.expectedGainedItem, "Empty Bucket byproduct must NOT be set as skip guard!");

        ScriptStep dig = bp.steps.get(2);
        assertEquals(StepActionType.USE_ITEM_ON_OBJECT, dig.type);
        assertEquals("Spade", dig.secondaryItemName);
        assertEquals("Mud patch", dig.targetName);

        // 3. Protect from Melee hoisted BEFORE Attack Quest Boss, and disabled AFTER!
        assertEquals(StepActionType.TOGGLE_PRAYER, bp.steps.get(3).type);
        assertTrue(bp.steps.get(3).toggleOn);
        assertEquals(StepActionType.INTERACT_NPC, bp.steps.get(4).type);
        assertEquals("Attack", bp.steps.get(4).action);
        assertEquals(StepActionType.TOGGLE_PRAYER, bp.steps.get(5).type);
        assertFalse(bp.steps.get(5).toggleOn);
    }

    @Test
    void stacksAndOrdersThreeSeparateRecordingsIntoUnifiedStateMachine() throws IOException
    {
        Path recTravel = tempDir.resolve("1-travel");
        Path recWork = tempDir.resolve("2-work");
        Path recBank = tempDir.resolve("3-bank");
        Files.createDirectories(recTravel);
        Files.createDirectories(recWork);
        Files.createDirectories(recBank);

        // Clip 1: Travel to Yews
        Files.writeString(recTravel.resolve("events.jsonl"),
                "{\"type\":\"session_start\",\"tick\":1}\n"
                + "{\"type\":\"menu_click\",\"tick\":5,\"option\":\"Walk here\",\"target\":\"\",\"action\":\"WALK\",\"resolvedTarget\":{\"world\":{\"x\":2714,\"y\":3462,\"plane\":0}}}\n"
                + "{\"type\":\"session_stop\",\"tick\":15}\n", StandardCharsets.UTF_8);
        // Clip 2: Chop Yew tree
        Files.writeString(recWork.resolve("events.jsonl"),
                "{\"type\":\"session_start\",\"tick\":1}\n"
                + objClick(5, "Chop down", "Yew tree", 10822, 2714, 3462) + "\n"
                + "{\"type\":\"stat_changed\",\"tick\":10,\"skill\":\"WOODCUTTING\",\"xp\":10000,\"level\":60}\n"
                + "{\"type\":\"stat_changed\",\"tick\":20,\"skill\":\"WOODCUTTING\",\"xp\":10350,\"level\":60}\n"
                + "{\"type\":\"session_stop\",\"tick\":25}\n", StandardCharsets.UTF_8);
        // Clip 3: Return & Bank at Seers
        int bankDepAll = (12 << 16) | 42;
        Files.writeString(recBank.resolve("events.jsonl"),
                "{\"type\":\"session_start\",\"tick\":1}\n"
                + objClick(10, "Bank", "Bank booth", 25808, 2724, 3493) + "\n"
                + "{\"type\":\"menu_click\",\"tick\":14,\"option\":\"Deposit inventory\",\"target\":\"\",\"action\":\"CC_OP\",\"param1\":" + bankDepAll + ",\"resolvedTarget\":{\"widgetId\":" + bankDepAll + "}}\n"
                + "{\"type\":\"session_stop\",\"tick\":20}\n", StandardCharsets.UTF_8);

        List<RecordingAnalyzer.StackedInput> stack = List.of(
                new RecordingAnalyzer.StackedInput(DroRecordingReader.read(recTravel), RecordingRole.TRAVEL_TO_SPOT),
                new RecordingAnalyzer.StackedInput(DroRecordingReader.read(recWork), RecordingRole.ACTIVITY_LOOP),
                new RecordingAnalyzer.StackedInput(DroRecordingReader.read(recBank), RecordingRole.BANK_AND_RETURN)
        );

        AnalysisResult res = RecordingAnalyzer.analyzeStacked(stack, true, true, "droplugins", OverlayStyle.DRO_BRASS);
        ScriptBlueprint bp = res.blueprint;

        assertEquals(ScriptArchetype.GATHER_BANK, bp.stateMachine.archetype);
        assertEquals(1, bp.stateMachine.travelToWorkSteps.size());
        assertEquals(1, bp.steps.size());
        assertEquals("Yew tree", bp.steps.get(0).targetName);
        assertTrue(bp.stateMachine.hasBanking);
        assertEquals(2, bp.stateMachine.bankSteps.size());
        assertEquals("CAMELOT", bp.detectedBankLocation);
        assertEquals(List.of("WOODCUTTING"), res.detectedSkills);
    }

    private static String npcClick(int tick, String opt, String name, int id, int x, int y)
    {
        return "{\"type\":\"menu_click\",\"tick\":" + tick + ",\"sessionMs\":" + (tick * 600)
                + ",\"option\":\"" + opt + "\",\"target\":\"" + name + "\",\"action\":\"NPC_FIRST_OPTION\",\"identifier\":" + id
                + ",\"resolvedTarget\":{\"npc\":{\"id\":" + id + ",\"name\":\"" + name.replaceAll("\\s*\\(level-\\d+\\)", "")
                + "\",\"world\":{\"x\":" + x + ",\"y\":" + y + ",\"plane\":0}}}}";
    }

    private static String objClick(int tick, String opt, String name, int id, int x, int y)
    {
        return "{\"type\":\"menu_click\",\"tick\":" + tick + ",\"sessionMs\":" + (tick * 600)
                + ",\"option\":\"" + opt + "\",\"target\":\"" + name + "\",\"action\":\"GAME_OBJECT_FIRST_OPTION\",\"identifier\":" + id
                + ",\"resolvedTarget\":{\"id\":" + id + ",\"world\":{\"x\":" + x + ",\"y\":" + y
                + ",\"plane\":0},\"objects\":[{\"id\":" + id + ",\"name\":\"" + name + "\"}]}}";
    }

    private static String groundClick(int tick, String opt, String name, int id, int x, int y)
    {
        return "{\"type\":\"menu_click\",\"tick\":" + tick + ",\"sessionMs\":" + (tick * 600)
                + ",\"option\":\"" + opt + "\",\"target\":\"" + name + "\",\"action\":\"GROUND_ITEM_THIRD_OPTION\",\"identifier\":" + id
                + ",\"resolvedTarget\":{\"id\":" + id + ",\"itemName\":\"" + name + "\",\"world\":{\"x\":" + x + ",\"y\":" + y + ",\"plane\":0}}}";
    }

    private static String tickJson(int tick, int x, int y, int plane, String invJson)
    {
        return "{\"type\":\"tick\",\"tick\":" + tick + ",\"sessionMs\":" + (tick * 600)
                + ",\"player\":{\"world\":{\"x\":" + x + ",\"y\":" + y + ",\"plane\":" + plane
                + "},\"animation\":-1},\"inventory\":" + invJson + ",\"scene\":{\"instance\":false}}";
    }
}
