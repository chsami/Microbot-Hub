package net.runelite.client.plugins.microbot.accountstarter.run;

import com.google.gson.JsonObject;
import com.google.gson.Gson;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveRecorderTest {
    @Test
    void lineHasTimeTickKindAndEscapedFields() {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("text", "He said \"hi\"\nthen left\\");
        f.put("n", 5);
        String line = LiveRecorder.line(1234L, 7, "chat", f);
        assertFalse(line.contains("\n"), "one object per line");
        JsonObject o = new Gson().fromJson(line, JsonObject.class);
        assertEquals(1234L, o.get("t").getAsLong());
        assertEquals(7, o.get("tick").getAsInt());
        assertEquals("chat", o.get("kind").getAsString());
        assertEquals("He said \"hi\"\nthen left\\", o.get("text").getAsString());
        assertEquals(5, o.get("n").getAsInt());
    }

    @Test
    void containerDiffListsOnlyChanges() {
        Map<Integer, Integer> before = Map.of(1, 5, 2, 1, 3, 10);
        Map<Integer, Integer> after = Map.of(1, 5, 2, 4, 4, 1);
        Map<Integer, Integer> d = LiveRecorder.diff(before, after);
        assertEquals(Map.of(2, 3, 3, -10, 4, 1), d);
        assertTrue(LiveRecorder.diff(before, before).isEmpty());
    }

    @Test
    void dialogueIsReportedOncePerChange() {
        LiveRecorder.DialogueWatch w = new LiveRecorder.DialogueWatch();
        assertFalse(w.changed(null, Collections.emptyList(), ""), "no dialogue");
        assertTrue(w.changed(null, Collections.emptyList(), "Hello there"));
        assertFalse(w.changed(null, Collections.emptyList(), "Hello there"), "same text again");
        assertTrue(w.changed("Pick one", Arrays.asList("a", "b"), ""));
        assertFalse(w.changed("Pick one", Arrays.asList("a", "b"), ""));
        assertFalse(w.changed(null, Collections.emptyList(), ""), "closed");
        assertTrue(w.changed("Pick one", Arrays.asList("a", "b"), ""), "reopened counts again");
    }

    @Test
    void trackedVarbitsAreThePathRangesAndQuestVarbits() {
        assertTrue(LiveRecorder.tracked(9324));
        assertTrue(LiveRecorder.tracked(9341));
        assertFalse(LiveRecorder.tracked(9342));
        assertTrue(LiveRecorder.tracked(10158));
        assertTrue(LiveRecorder.tracked(10233));
        assertFalse(LiveRecorder.tracked(10234));
        assertTrue(LiveRecorder.tracked(10475));
        assertTrue(LiveRecorder.tracked(10519));
        assertFalse(LiveRecorder.tracked(10520));
        assertTrue(LiveRecorder.tracked(16779));
        assertTrue(LiveRecorder.tracked(16789));
        assertFalse(LiveRecorder.tracked(16780));
        assertFalse(LiveRecorder.tracked(1));
    }

    @Test
    void warriorAttackFiveVarbitsAreTracked() {
        assertTrue(LiveRecorder.tracked(2634));
        assertTrue(LiveRecorder.tracked(6253));
    }

    @Test
    void dialogueWatchResetForgetsTheLastDialogue() {
        LiveRecorder.DialogueWatch w = new LiveRecorder.DialogueWatch();
        assertTrue(w.changed(null, Collections.emptyList(), "Hello"));
        w.reset();
        assertTrue(w.changed(null, Collections.emptyList(), "Hello"));
    }

    @Test
    void fileNameCarriesMillisSoSameSecondSessionsDiffer() {
        assertFalse(LiveRecorder.fileName(1_000_000L).equals(LiveRecorder.fileName(1_000_001L)));
        assertTrue(LiveRecorder.fileName(1_000_000L).endsWith(".jsonl"));
    }

    @org.junit.jupiter.api.Test
    void onlyGameChatIsRecordedNotPlayers() {
        org.junit.jupiter.api.Assertions.assertTrue(LiveRecorder.gameChat(net.runelite.api.ChatMessageType.GAMEMESSAGE));
        org.junit.jupiter.api.Assertions.assertTrue(LiveRecorder.gameChat(net.runelite.api.ChatMessageType.DIALOG));
        org.junit.jupiter.api.Assertions.assertFalse(LiveRecorder.gameChat(net.runelite.api.ChatMessageType.PUBLICCHAT));
        org.junit.jupiter.api.Assertions.assertFalse(LiveRecorder.gameChat(net.runelite.api.ChatMessageType.PRIVATECHAT));
        org.junit.jupiter.api.Assertions.assertFalse(LiveRecorder.gameChat(net.runelite.api.ChatMessageType.CLAN_CHAT));
    }
}
