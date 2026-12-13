package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import org.junit.jupiter.api.Test;

/** No player name reaches the JSONL recording; NPC names and NPC dialogue stay readable. */
class RedactionTest {
    private final Pattern names = Events.namePattern(Set.of("zezima", "iron man"));

    @Test
    void aPlayerClickTargetIsNeverWritten() {
        assertEquals("<player>", LiveRecorder.clickTarget("PLAYER_FIRST_OPTION", "Zezima  (level-126)"));
        assertEquals("<player>", LiveRecorder.clickTarget("WIDGET_TARGET_ON_PLAYER", "Zezima"));
        assertEquals("Goblin  (level-2)", LiveRecorder.clickTarget("NPC_SECOND_OPTION", "Goblin  (level-2)"));
        assertEquals("Zezima", Events.playerName("Zezima\u00A0 (level-126)"));
    }

    @Test
    void anInteractingPlayerIsOnlyItsType() {
        Player p = mock(Player.class);
        when(p.getName()).thenReturn("Zezima");
        Object[] who = LiveRecorder.actor(p);
        assertEquals("player", who[0]);
        assertNull(who[1]);
        assertNull(who[2]);

        NPC n = mock(NPC.class);
        when(n.getId()).thenReturn(3029);
        when(n.getName()).thenReturn("Goblin");
        Object[] npc = LiveRecorder.actor(n);
        assertEquals("npc", npc[0]);
        assertEquals(3029, npc[1]);
        assertEquals("Goblin", npc[2]);
        assertNull(LiveRecorder.actor(null)[0]);
    }

    @Test
    void chatLinesLoseNamesEmailsAndIdentityValues() {
        assertEquals("<player> is attacking you!", Events.redact("Bob the Builder is attacking you!", null));
        assertEquals("<player> wishes to trade with you.", Events.redact("Zezima wishes to trade with you.", names));
        assertEquals("Welcome back, <player>.", Events.redact("Welcome back, ZEZIMA.", names));
        assertEquals("<player> joined", Events.redact("Iron\u00A0Man joined", names));
        assertEquals("mail <email> now", Events.redact("mail bob@example.com now", null));
        assertEquals("Login=<redacted>, then go", Events.redact("Login: zezima123, then go", null));
        String line = Events.line("chat", Events.fields("text", "Your username: Zezima"));
        assertFalse(line.contains("Zezima"), line);
    }

    @Test
    void npcDialogueIsKept() {
        String npc = "Hello there, adventurer! Zezimas are rare, the goblins say.";
        assertEquals(npc, Events.redact(npc, names));
        Events.player("Zezima");
        assertEquals(List.of("Yes.", "No, <player>."), LiveRecorder.scrub(List.of("Yes.", "No, Zezima.")));
    }
}
