package net.runelite.client.plugins.microbot.varrockcleaner;

import net.runelite.api.ChatMessageType;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class VarrockCleanerScriptTest {

    private static final String REFUSAL = "You will need a full archaeology kit to clean your finds. Leather gloves and boots, rock pick, trowel and specimen brush. You can find them on the tool rack.";

    @Test
    public void detectsKitRefusalFromTheGame() {
        assertTrue(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, REFUSAL));
        assertTrue(VarrockCleanerScript.isKitRefusal(ChatMessageType.MESBOX, REFUSAL));
    }

    @Test
    public void ignoresOtherMessages() {
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, "You clean the find with your brush."));
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.PUBLICCHAT, REFUSAL));
        assertFalse(VarrockCleanerScript.isKitRefusal(ChatMessageType.GAMEMESSAGE, null));
    }

    @Test
    public void listsOnlyTheMissingTools() {
        List<String> carried = Arrays.asList("Trowel", "Specimen brush");
        assertEquals(Collections.singletonList("Rock pick"), VarrockCleanerScript.missingItems(VarrockCleanerScript.CARRIED_KIT, carried::contains));
        assertTrue(VarrockCleanerScript.missingItems(VarrockCleanerScript.WORN_KIT, Arrays.asList("Leather gloves", "Leather boots")::contains).isEmpty());
    }

    @Test
    public void missingToolsReasonNamesTheToolsAndTheRack() {
        assertEquals("Museum Cleaner stopped: take Rock pick from the Tools rack, then start again.",
                VarrockCleanerScript.missingToolsReason(Collections.singletonList("Rock pick")));
    }
}
