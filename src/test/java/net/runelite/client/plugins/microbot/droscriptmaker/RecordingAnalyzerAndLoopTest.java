package net.runelite.client.plugins.microbot.droscriptmaker;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.runelite.client.plugins.microbot.droscriptmaker.analysis.RecordingAnalyzer;
import net.runelite.client.plugins.microbot.droscriptmaker.io.DroRecordingReader;
import net.runelite.client.plugins.microbot.droscriptmaker.io.ParsedRecording;
import net.runelite.client.plugins.microbot.droscriptmaker.model.AnalysisResult;
import net.runelite.client.plugins.microbot.droscriptmaker.model.OverlayStyle;
import net.runelite.client.plugins.microbot.droscriptmaker.model.ScriptStep;
import net.runelite.client.plugins.microbot.droscriptmaker.model.StepActionType;
import net.runelite.client.plugins.microbot.droscriptmaker.model.WaitCondition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class RecordingAnalyzerAndLoopTest
{
    @TempDir
    Path tempDir;

    @Test
    void extractsSingleCleanLoopAndInfersRepeatUntilFullFromThreeWoodcuttingLoops() throws IOException
    {
        Path dir = tempDir.resolve("oak-loop");
        Files.createDirectories(dir);

        List<String> events = new ArrayList<>();
        List<String> ticks = new ArrayList<>();
        events.add("{\"type\":\"session_start\",\"tick\":1,\"sessionMs\":0,\"recorderVersion\":\"1.3\"}");

        int t = 10;
        int xp = 5000;
        for (int loop = 0; loop < 3; loop++)
        {
            // Tick before chopping: 1 item (axe)
            ticks.add(tickJson(t - 1, 3160, 3420, -1, 1));
            // 3 consecutive oak clicks while inventory fills to 28
            events.add(objectClick(t, "Chop down", "Oak tree", 10820, 3160, 3420));
            ticks.add(tickJson(t + 1, 3160, 3420, 879, 8));
            events.add(objectClick(t + 4, "Chop down", "Oak tree", 10820, 3161, 3421));
            ticks.add(tickJson(t + 5, 3161, 3421, 879, 18));
            events.add(objectClick(t + 8, "Chop down", "Oak tree", 10820, 3160, 3420));
            ticks.add(tickJson(t + 10, 3160, 3420, -1, 28));
            events.add("{\"type\":\"stat_changed\",\"tick\":" + (t + 10) + ",\"sessionMs\":" + ((t + 10) * 600) + ",\"skill\":\"WOODCUTTING\",\"xp\":" + (xp += 1000) + ",\"level\":40}");

            // Walk to bank (2 consecutive walk clicks -> coalesced to 1!)
            events.add(walkClick(t + 12, 3162, 3455));
            events.add(walkClick(t + 15, 3164, 3487));
            ticks.add(tickJson(t + 16, 3164, 3487, -1, 28));

            // Open bank + Deposit all
            events.add(objectClick(t + 17, "Bank", "Bank booth", 10355, 3164, 3487));
            events.add(widgetClick(t + 19, "Deposit inventory", "", "CC_OP", 12, 42, -1));
            ticks.add(tickJson(t + 20, 3164, 3487, -1, 1));

            // Walk back to trees
            events.add(walkClick(t + 22, 3160, 3455));
            events.add(walkClick(t + 25, 3160, 3420));
            ticks.add(tickJson(t + 26, 3160, 3420, -1, 1));

            t += 35;
        }
        events.add("{\"type\":\"session_stop\",\"tick\":" + t + ",\"sessionMs\":" + (t * 600) + ",\"droppedLines\":0,\"essentialRecordsLost\":0}");

        Files.writeString(dir.resolve("events.jsonl"), String.join("\n", events) + "\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("session.jsonl"), String.join("\n", ticks) + "\n", StandardCharsets.UTF_8);

        ParsedRecording parsed = DroRecordingReader.read(dir);
        AnalysisResult result = RecordingAnalyzer.analyze(parsed, true, true, "droplugins", OverlayStyle.DRO_BRASS);

        assertTrue(result.loopExtracted, "Expected 3 repeated loops to be distilled into 1 clean loop");
        assertEquals(3, result.detectedLoops);
        assertEquals(5, result.singleLoopSteps.size(), "Expected Chop -> Walk Bank -> Open Bank -> Deposit All -> Walk Trees");
        assertEquals(List.of("WOODCUTTING"), result.detectedSkills);

        ScriptStep chopStep = result.blueprint.steps.stream()
                .filter(s -> s.type == StepActionType.INTERACT_OBJECT)
                .findFirst()
                .orElseThrow();
        assertEquals("Oak tree", chopStep.targetName);
        assertEquals("Chop down", chopStep.action);
        assertEquals(WaitCondition.REPEAT_UNTIL_INVENTORY_FULL, chopStep.waitCondition);
    }

    @Test
    void infersWithdrawXDeltaCombineMakeAllAlchFoodAndMistakeTrimming() throws IOException
    {
        Path dir = tempDir.resolve("bankstand-and-misc");
        Files.createDirectories(dir);

        int bankItemsWidget = (12 << 16) | 13;
        int invWidget = (149 << 16) | 0;
        int spellWidget = (218 << 16) | 40;
        int skillMultiWidget = (270 << 16) | 14;
        int dialogOptWidget = (219 << 16) | 1;

        List<String> events = List.of(
                "{\"type\":\"session_start\",\"tick\":1,\"sessionMs\":0}",
                // Noise click that should be ignored
                "{\"type\":\"menu_click\",\"tick\":2,\"option\":\"Examine\",\"target\":\"Oak logs\",\"action\":\"EXAMINE_ITEM\"}",
                // Misclick followed immediately by Ctrl+F8 Mistake marker -> trimmed!
                "{\"type\":\"menu_click\",\"tick\":4,\"option\":\"Drop\",\"target\":\"Coins\",\"action\":\"CC_OP\",\"param1\":" + invWidget + ",\"itemId\":995,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":995}}",
                "{\"type\":\"annotation\",\"tick\":5,\"label\":\"MISTAKE\"}",
                // Withdraw-X (observed inventory delta = 14)
                "{\"type\":\"menu_click\",\"tick\":15,\"option\":\"Withdraw-X\",\"target\":\"<col=ff9040>Oak logs\",\"action\":\"CC_OP\",\"param1\":" + bankItemsWidget + ",\"itemId\":1521,\"resolvedTarget\":{\"widgetId\":" + bankItemsWidget + ",\"itemId\":1521}}",
                // Combine Knife -> Oak logs
                "{\"type\":\"menu_click\",\"tick\":20,\"option\":\"Use\",\"target\":\"Knife\",\"action\":\"WIDGET_TARGET\",\"param1\":" + invWidget + ",\"itemId\":946,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":946}}",
                "{\"type\":\"menu_click\",\"tick\":21,\"option\":\"Use\",\"target\":\"Knife -> Oak logs\",\"action\":\"WIDGET_TARGET_ON_WIDGET\",\"param1\":" + invWidget + ",\"itemId\":1521,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":1521}}",
                // Skill make-all widget 270
                "{\"type\":\"menu_click\",\"tick\":23,\"option\":\"Make\",\"target\":\"Oak longbow (u)\",\"action\":\"CC_OP\",\"param1\":" + skillMultiWidget + ",\"resolvedTarget\":{\"widgetId\":" + skillMultiWidget + "}}",
                // Eat Shark (auto-detects food!)
                "{\"type\":\"menu_click\",\"tick\":30,\"option\":\"Eat\",\"target\":\"Shark\",\"action\":\"CC_OP\",\"param1\":" + invWidget + ",\"itemId\":385,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":385}}",
                // Drink Prayer potion(4) (auto-detects prayer pot!)
                "{\"type\":\"menu_click\",\"tick\":32,\"option\":\"Drink\",\"target\":\"Prayer potion(4)\",\"action\":\"CC_OP\",\"param1\":" + invWidget + ",\"itemId\":2434,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":2434}}",
                // High Level Alchemy -> Yew longbow
                "{\"type\":\"menu_click\",\"tick\":36,\"option\":\"Cast\",\"target\":\"High Level Alchemy\",\"action\":\"WIDGET_TARGET\",\"param1\":" + spellWidget + ",\"resolvedTarget\":{\"widgetId\":" + spellWidget + "}}",
                "{\"type\":\"menu_click\",\"tick\":37,\"option\":\"Cast\",\"target\":\"High Level Alchemy -> Yew longbow\",\"action\":\"WIDGET_TARGET_ON_WIDGET\",\"param1\":" + invWidget + ",\"itemId\":855,\"resolvedTarget\":{\"widgetId\":" + invWidget + ",\"itemId\":855}}",
                // Dialogue option matched by text from dialogue_changed
                "{\"type\":\"dialogue_changed\",\"tick\":40,\"widgets\":[{\"text\":\"Select an Option\"},{\"text\":\"Yes, travel now\"},{\"text\":\"No thanks\"}]}",
                "{\"type\":\"menu_click\",\"tick\":41,\"option\":\"Continue\",\"target\":\"\",\"action\":\"WIDGET_CONTINUE\",\"param0\":1,\"param1\":" + dialogOptWidget + ",\"resolvedTarget\":{\"widgetId\":" + dialogOptWidget + "}}",
                "{\"type\":\"session_stop\",\"tick\":45,\"sessionMs\":27000,\"droppedLines\":0,\"essentialRecordsLost\":0}"
        );

        List<String> ticks = List.of(
                "{\"type\":\"tick\",\"tick\":14,\"player\":{\"world\":{\"x\":3164,\"y\":3487,\"plane\":0}},\"inventory\":[{\"slot\":0,\"id\":946,\"quantity\":1,\"name\":\"Knife\"}]}",
                "{\"type\":\"tick\",\"tick\":17,\"player\":{\"world\":{\"x\":3164,\"y\":3487,\"plane\":0}},\"inventory\":[{\"slot\":0,\"id\":946,\"quantity\":1,\"name\":\"Knife\"},{\"slot\":1,\"id\":1521,\"quantity\":14,\"name\":\"Oak logs\"}]}"
        );

        Files.writeString(dir.resolve("events.jsonl"), String.join("\n", events) + "\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("session.jsonl"), String.join("\n", ticks) + "\n", StandardCharsets.UTF_8);

        ParsedRecording parsed = DroRecordingReader.read(dir);
        AnalysisResult result = RecordingAnalyzer.analyze(parsed, false, true, "droplugins", OverlayStyle.DRO_SLATE);

        assertEquals(1, result.filteredNoiseClicks);
        assertEquals(1, result.filteredMistakeClicks);
        assertTrue(result.blueprint.defaults.enableAutoEat);
        assertEquals("Shark", result.blueprint.defaults.foodName);
        assertTrue(result.blueprint.defaults.enableAutoPrayer);
        assertEquals("Prayer potion(4)", result.blueprint.defaults.prayerPotionName);

        ScriptStep withdraw = result.blueprint.stateMachine.bankSteps.stream()
                .filter(s -> s.type == StepActionType.BANK_WITHDRAW)
                .findFirst().orElseThrow();
        assertEquals(14, withdraw.quantity, "Withdraw-X should infer exact quantity 14 from inventory delta");

        ScriptStep combine = result.blueprint.steps.stream()
                .filter(s -> s.type == StepActionType.COMBINE_ITEMS)
                .findFirst().orElseThrow();
        assertEquals("Knife", combine.targetName);
        assertEquals("Oak logs", combine.secondaryItemName);

        ScriptStep makeAll = result.blueprint.steps.stream()
                .filter(s -> s.type == StepActionType.MAKE_ALL_DIALOG)
                .findFirst().orElseThrow();
        assertEquals(WaitCondition.WAIT_WHILE_ANIMATING, makeAll.waitCondition);

        ScriptStep alch = result.blueprint.steps.stream()
                .filter(s -> s.type == StepActionType.ALCH_ITEM)
                .findFirst().orElseThrow();
        assertEquals("Yew longbow", alch.targetName);
        assertEquals("HIGH_LEVEL_ALCHEMY", alch.spellName);

        // Dialogue option is folded directly onto the triggering step or kept standalone!
        boolean hasDialogText = result.blueprint.steps.stream().anyMatch(s ->
                "Yes, travel now".equals(s.dialogueText)
                || (s.dialogueOptions != null && s.dialogueOptions.contains("Yes, travel now")));
        assertTrue(hasDialogText, "Expected dialogue option 'Yes, travel now' to be preserved");
    }

    private static String objectClick(int tick, String option, String name, int id, int x, int y)
    {
        return "{\"type\":\"menu_click\",\"tick\":" + tick + ",\"sessionMs\":" + (tick * 600)
                + ",\"option\":\"" + option + "\",\"target\":\"" + name
                + "\",\"action\":\"GAME_OBJECT_FIRST_OPTION\",\"identifier\":" + id
                + ",\"resolvedTarget\":{\"id\":" + id + ",\"world\":{\"x\":" + x + ",\"y\":" + y
                + ",\"plane\":0},\"objects\":[{\"id\":" + id + ",\"name\":\"" + name + "\"}]}}";
    }

    private static String walkClick(int tick, int x, int y)
    {
        return "{\"type\":\"menu_click\",\"tick\":" + tick + ",\"sessionMs\":" + (tick * 600)
                + ",\"option\":\"Walk here\",\"target\":\"\",\"action\":\"WALK\""
                + ",\"resolvedTarget\":{\"world\":{\"x\":" + x + ",\"y\":" + y + ",\"plane\":0}}}";
    }

    private static String widgetClick(int tick, String option, String target, String action, int group, int child, int itemId)
    {
        int widgetId = (group << 16) | child;
        return "{\"type\":\"menu_click\",\"tick\":" + tick + ",\"sessionMs\":" + (tick * 600)
                + ",\"option\":\"" + option + "\",\"target\":\"" + target + "\",\"action\":\"" + action
                + "\",\"param1\":" + widgetId + ",\"itemId\":" + itemId
                + ",\"resolvedTarget\":{\"widgetId\":" + widgetId + ",\"itemId\":" + itemId + "}}";
    }

    private static String tickJson(int tick, int x, int y, int anim, int invSlots)
    {
        StringBuilder inv = new StringBuilder("[");
        for (int i = 0; i < invSlots; i++)
        {
            if (i > 0) inv.append(',');
            int id = (i == 0) ? 1351 : 1521;
            String name = (i == 0) ? "Bronze axe" : "Oak logs";
            inv.append("{\"slot\":").append(i).append(",\"id\":").append(id).append(",\"quantity\":1,\"name\":\"").append(name).append("\"}");
        }
        inv.append(']');
        return "{\"type\":\"tick\",\"tick\":" + tick + ",\"sessionMs\":" + (tick * 600)
                + ",\"player\":{\"world\":{\"x\":" + x + ",\"y\":" + y + ",\"plane\":0},\"animation\":" + anim
                + "},\"inventory\":" + inv + ",\"scene\":{\"instance\":false}}";
    }
}
